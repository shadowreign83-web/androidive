package com.androidive.overlay

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.androidive.agent.actions.AndroidiveAccessibilityService
import com.androidive.agent.runtime.ModePolicyGate
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Manages two distinct Android WindowManager overlays:
 * 1) Full-screen CLICK-THROUGH canvas ([AgentOverlayView]) for cursor, taps, drags, and annotations.
 * 2) Compact TOUCHABLE floating status bar showing the live action description plus Takeover/Stop controls.
 *
 * Strictly checks [Settings.canDrawOverlays] before attaching windows.
 */
@AndroidEntryPoint
class AgentOverlayService : Service() {

    @Inject lateinit var overlayController: OverlayController
    @Inject lateinit var modePolicyGate: ModePolicyGate

    private var windowManager: WindowManager? = null
    private var canvasView: AgentOverlayView? = null
    private var hudContainer: LinearLayout? = null
    private var hudStatusText: TextView? = null
    private var hudModeText: TextView? = null
    private var hudActionButton: Button? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                performImmediateStop()
                return START_NOT_STICKY
            }
            ACTION_TAKEOVER -> {
                performInstantTakeover("Takeover intent received")
                return START_STICKY
            }
            ACTION_RESUME_CONTROL -> {
                modePolicyGate.authorizeControlResume()
                overlayController.updateActionDescription("Control explicitly re-authorized by user")
                return START_STICKY
            }
            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    overlayController.setOverlayActive(false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                attachWindowsIfNeeded()
                overlayController.setOverlayActive(true)
                observeOverlayState()
            }
        }
        return START_NOT_STICKY
    }

    private fun performInstantTakeover(reason: String) {
        val cancelled = modePolicyGate.triggerInstantTakeover(reason)
        AndroidiveAccessibilityService.isAgentExecuting = false
        overlayController.triggerManualTakeover("Takeover active ($cancelled pending cancelled)")
    }

    private fun performImmediateStop() {
        modePolicyGate.triggerInstantTakeover("Session stopped by user")
        AndroidiveAccessibilityService.isAgentExecuting = false
        overlayController.setOverlayActive(false)
        detachWindows()
        stopSelf()
    }

    private fun attachWindowsIfNeeded() {
        val wm = windowManager ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also {
            windowManager = it
        }
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        if (canvasView == null) {
            val view = AgentOverlayView(this)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            runCatching {
                wm.addView(view, params)
                canvasView = view
            }.onFailure {
                overlayController.setOverlayActive(false)
                stopSelf()
                return
            }
        }

        if (hudContainer == null) {
            val density = resources.displayMetrics.density
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val padH = (12 * density).toInt()
                val padV = (8 * density).toInt()
                setPadding(padH, padV, padH, padV)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F20F172A"))
                    cornerRadius = 12f * density
                }
            }

            val modeText = TextView(this).apply {
                setTextColor(Color.parseColor("#5EEAD4"))
                textSize = 11f
                setPadding(0, 0, (10 * density).toInt(), 0)
            }
            val statusText = TextView(this).apply {
                setTextColor(Color.WHITE)
                textSize = 12f
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val actionBtn = Button(this).apply {
                text = "Takeover"
                isAllCaps = false
                textSize = 11f
                setOnClickListener {
                    if (modePolicyGate.state.value.autonomousControlLocked) {
                        modePolicyGate.authorizeControlResume()
                        overlayController.updateActionDescription("Control explicitly re-authorized")
                    } else {
                        performInstantTakeover("User pressed floating Takeover")
                    }
                }
            }
            val stopBtn = Button(this).apply {
                text = "Stop"
                isAllCaps = false
                textSize = 11f
                setOnClickListener {
                    performImmediateStop()
                }
            }

            container.addView(modeText)
            container.addView(statusText)
            container.addView(actionBtn)
            container.addView(stopBtn)

            val hudParams = WindowManager.LayoutParams(
                (resources.displayMetrics.widthPixels - (32 * density).toInt()).coerceAtLeast(300),
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = (28 * density).toInt()
            }
            runCatching {
                wm.addView(container, hudParams)
                hudContainer = container
                hudModeText = modeText
                hudStatusText = statusText
                hudActionButton = actionBtn
            }.onFailure {
                detachWindows()
                stopSelf()
            }
        }
    }

    private fun observeOverlayState() {
        collectJob?.cancel()
        collectJob = scope.launch {
            combine(overlayController.snapshot, modePolicyGate.state) { snap, gate ->
                snap to gate
            }.collect { (snap, gate) ->
                canvasView?.render(snap)
                hudModeText?.text = snap.mode.name
                hudStatusText?.text = snap.currentActionDescription.ifBlank { "Androidive active" }
                hudActionButton?.text = if (gate.autonomousControlLocked) {
                    "Resume"
                } else {
                    "Takeover"
                }
            }
        }
    }

    private fun detachWindows() {
        collectJob?.cancel()
        collectJob = null
        canvasView?.let { runCatching { windowManager?.removeView(it) } }
        hudContainer?.let { runCatching { windowManager?.removeView(it) } }
        canvasView = null
        hudContainer = null
        hudStatusText = null
        hudModeText = null
        hudActionButton = null
    }

    override fun onDestroy() {
        AndroidiveAccessibilityService.isAgentExecuting = false
        detachWindows()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.androidive.overlay.START"
        const val ACTION_TAKEOVER = "com.androidive.overlay.TAKEOVER"
        const val ACTION_RESUME_CONTROL = "com.androidive.overlay.RESUME_CONTROL"
        const val ACTION_STOP = "com.androidive.overlay.STOP"
    }
}
