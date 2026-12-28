package com.androidive.agent.actions

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.androidive.core.common.AppResult
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

enum class RiskLevel {
    LOW,
    SENSITIVE,
    IRREVERSIBLE
}

@Serializable
sealed interface AgentAction {
    val actionId: String
    val rationale: String
    val riskLevel: RiskLevel

    @Serializable
    data class DescribeScreen(
        override val actionId: String,
        override val rationale: String,
        override val riskLevel: RiskLevel = RiskLevel.LOW
    ) : AgentAction

    @Serializable
    data class MockTap(
        override val actionId: String,
        val normalizedX: Float,
        val normalizedY: Float,
        val targetLabel: String,
        override val rationale: String,
        override val riskLevel: RiskLevel = RiskLevel.SENSITIVE
    ) : AgentAction

    @Serializable
    data class MockInputText(
        override val actionId: String,
        val fieldLabel: String,
        val textPreview: String,
        override val rationale: String,
        override val riskLevel: RiskLevel = RiskLevel.SENSITIVE
    ) : AgentAction

    @Serializable
    data class SensitiveOperation(
        override val actionId: String,
        val operationSummary: String,
        override val rationale: String,
        override val riskLevel: RiskLevel = RiskLevel.IRREVERSIBLE
    ) : AgentAction

    @Serializable
    data class DragGesture(
        override val actionId: String,
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val targetLabel: String,
        override val rationale: String,
        override val riskLevel: RiskLevel = RiskLevel.SENSITIVE
    ) : AgentAction

    @Serializable
    data class HighlightElement(
        override val actionId: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val label: String,
        override val rationale: String,
        override val riskLevel: RiskLevel = RiskLevel.LOW
    ) : AgentAction

    @Serializable
    data class DrawAnnotation(
        override val actionId: String,
        val shape: String,
        val x: Float,
        val y: Float,
        val label: String,
        override val rationale: String,
        override val riskLevel: RiskLevel = RiskLevel.LOW
    ) : AgentAction
}

data class ValidationOutcome(
    val allowed: Boolean,
    val requiresUserConfirmation: Boolean,
    val reason: String
)

data class ActionAuditRecord(
    val actionId: String,
    val actionType: String,
    val riskLevel: RiskLevel,
    val confirmedByUser: Boolean,
    val succeeded: Boolean,
    val detail: String,
    val timestampMs: Long
)

data class ScreenNodeSummary(
    val label: String,
    val className: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val clickable: Boolean
)

@Singleton
class ActionValidator @Inject constructor() {
    fun validate(action: AgentAction, accessibilityEnabled: Boolean): ValidationOutcome {
        return when (action) {
            is AgentAction.DescribeScreen -> ValidationOutcome(
                allowed = true,
                requiresUserConfirmation = false,
                reason = "Read-only observation allowed."
            )
            is AgentAction.HighlightElement -> {
                val valid = action.left in 0f..1f && action.top in 0f..1f &&
                    action.right in 0f..1f && action.bottom in 0f..1f &&
                    action.right > action.left && action.bottom > action.top
                ValidationOutcome(
                    allowed = valid,
                    requiresUserConfirmation = false,
                    reason = if (valid) "Visual highlight allowed in Guide and Control modes." else "Invalid highlight rectangle bounds."
                )
            }
            is AgentAction.DrawAnnotation -> ValidationOutcome(
                allowed = action.x in 0f..1f && action.y in 0f..1f,
                requiresUserConfirmation = false,
                reason = "Annotation overlay allowed without modifying underlying app state."
            )
            is AgentAction.MockTap -> {
                if (action.normalizedX !in 0f..1f || action.normalizedY !in 0f..1f) {
                    ValidationOutcome(false, false, "Coordinates out of normalized bounds [0, 1].")
                } else {
                    ValidationOutcome(
                        allowed = true,
                        requiresUserConfirmation = true,
                        reason = if (accessibilityEnabled) {
                            "Tap gesture requires confirmation before dispatching."
                        } else {
                            "Accessibility service disabled; mock execution only after confirmation."
                        }
                    )
                }
            }
            is AgentAction.DragGesture -> {
                val ok = action.startX in 0f..1f && action.startY in 0f..1f &&
                    action.endX in 0f..1f && action.endY in 0f..1f
                ValidationOutcome(
                    allowed = ok,
                    requiresUserConfirmation = true,
                    reason = if (ok) "Drag gesture requires explicit confirmation." else "Drag coordinates out of [0, 1] bounds."
                )
            }
            is AgentAction.MockInputText -> {
                if (action.textPreview.isBlank()) {
                    ValidationOutcome(false, false, "Text input cannot be empty.")
                } else {
                    ValidationOutcome(
                        allowed = true,
                        requiresUserConfirmation = true,
                        reason = "Text entry requires explicit confirmation before execution."
                    )
                }
            }
            is AgentAction.SensitiveOperation -> ValidationOutcome(
                allowed = true,
                requiresUserConfirmation = true,
                reason = "Irreversible or sensitive operation always requires explicit user approval."
            )
        }
    }
}

@Singleton
class MockActionExecutor @Inject constructor(
    private val validator: ActionValidator
) {
    fun execute(
        action: AgentAction,
        userConfirmed: Boolean,
        accessibilityEnabled: Boolean = false
    ): AppResult<ActionAuditRecord> {
        val outcome = validator.validate(action, accessibilityEnabled)
        if (!outcome.allowed) {
            return AppResult.Error(outcome.reason)
        }
        if (outcome.requiresUserConfirmation && !userConfirmed) {
            return AppResult.Error("Action blocked: explicit user confirmation is required.")
        }
        return AppResult.Success(
            ActionAuditRecord(
                actionId = action.actionId,
                actionType = action::class.simpleName ?: "UnknownAction",
                riskLevel = action.riskLevel,
                confirmedByUser = userConfirmed,
                succeeded = true,
                detail = "Validated execution completed: ${action.rationale}",
                timestampMs = System.currentTimeMillis()
            )
        )
    }
}

/**
 * Optional AccessibilityService enabling Skydive-style Android interaction:
 * - Extracts non-sensitive UI element bounds (always skips password fields).
 * - Dispatches validated tap and drag gestures via [dispatchGesture].
 * - Detects external user clicks/scrolls during agent execution to trigger immediate takeover.
 */
class AndroidiveAccessibilityService : AccessibilityService() {

    private var lastAgentDispatchMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val isUserInteraction = event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val timeSinceDispatch = System.currentTimeMillis() - lastAgentDispatchMs
        if (isUserInteraction && isAgentExecuting && timeSinceDispatch > 650L) {
            // Android cannot globally intercept raw touches without breaking platform security,
            // so AccessibilityEvents outside our dispatch window serve as the takeover signal.
            onExternalUserTakeover?.invoke("User interacted with ${event.packageName ?: "screen"}")
        }
    }

    override fun onInterrupt() {
        onExternalUserTakeover?.invoke("Accessibility service interrupted by system")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun performTap(xPx: Float, yPx: Float, onResult: (Boolean) -> Unit = {}) {
        val path = android.graphics.Path().apply { moveTo(xPx, yPx) }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        lastAgentDispatchMs = System.currentTimeMillis()
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) {
                onResult(true)
            }
            override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) {
                onResult(false)
            }
        }, null)
    }

    fun performDrag(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 380L,
        onResult: (Boolean) -> Unit = {}
    ) {
        val path = android.graphics.Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(120L, 1200L)))
            .build()
        lastAgentDispatchMs = System.currentTimeMillis()
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) {
                onResult(true)
            }
            override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) {
                onResult(false)
            }
        }, null)
    }

    fun inspectVisibleNodes(screenWidth: Int, screenHeight: Int, maxNodes: Int = 60): List<ScreenNodeSummary> {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return emptyList()
        if (screenWidth <= 0 || screenHeight <= 0) return emptyList()
        val results = mutableListOf<ScreenNodeSummary>()
        val rect = android.graphics.Rect()
        val stack = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        stack.add(root)
        while (stack.isNotEmpty() && results.size < maxNodes) {
            val node = stack.removeFirst()
            runCatching {
                // Never expose password field contents or bounds to AI providers.
                if (!node.isPassword && node.isVisibleToUser) {
                    node.getBoundsInScreen(rect)
                    val label = (node.contentDescription ?: node.text)?.toString()?.trim().orEmpty()
                    if (label.isNotEmpty() || node.isClickable) {
                        results.add(
                            ScreenNodeSummary(
                                label = label.take(64),
                                className = node.className?.toString()?.substringAfterLast('.') ?: "View",
                                left = (rect.left.toFloat() / screenWidth).coerceIn(0f, 1f),
                                top = (rect.top.toFloat() / screenHeight).coerceIn(0f, 1f),
                                right = (rect.right.toFloat() / screenWidth).coerceIn(0f, 1f),
                                bottom = (rect.bottom.toFloat() / screenHeight).coerceIn(0f, 1f),
                                clickable = node.isClickable
                            )
                        )
                    }
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { stack.add(it) }
                }
            }
        }
        return results
    }

    companion object {
        @Volatile var instance: AndroidiveAccessibilityService? = null
        @Volatile var isAgentExecuting: Boolean = false
        var onExternalUserTakeover: ((String) -> Unit)? = null
    }
}
