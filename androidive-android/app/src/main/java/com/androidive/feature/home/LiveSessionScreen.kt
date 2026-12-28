package com.androidive.feature.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.androidive.R
import com.androidive.agent.actions.AgentAction
import com.androidive.overlay.AgentOverlayService
import com.androidive.overlay.InteractionMode

@Composable
fun LiveSessionScreen(
    onBack: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snapshot by viewModel.sessionSnapshot.collectAsState()
    val capture by viewModel.captureState.collectAsState()
    var pendingConfirmation by remember { mutableStateOf<AgentAction.SensitiveOperation?>(null) }
    var selectedMode by remember { mutableStateOf(InteractionMode.GUIDE) }
    var canDrawOverlays by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays = Settings.canDrawOverlays(context)
                hasAudioPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Live Session · ${snapshot.state.name}",
                style = MaterialTheme.typography.titleMedium
            )
            TextButton(onClick = onBack) { Text("Back") }
        }

        // Skydive-aligned Guide vs Control mode selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (selectedMode == InteractionMode.GUIDE) {
                Button(onClick = { selectedMode = InteractionMode.GUIDE }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.mode_guide))
                }
                OutlinedButton(onClick = { selectedMode = InteractionMode.CONTROL }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.mode_control))
                }
            } else {
                OutlinedButton(onClick = { selectedMode = InteractionMode.GUIDE }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.mode_guide))
                }
                Button(onClick = { selectedMode = InteractionMode.CONTROL }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.mode_control))
                }
            }
        }

        // Screen share preview surface
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = if (capture.isActive) {
                        "MediaProjection active (${capture.width}x${capture.height} · ${capture.framesSampled} frames sampled)"
                    } else {
                        "Screen preview inactive. Grant MediaProjection permission to stream sampled frames."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        // Explicit permission-denied explanation & recovery card (no silent bypass)
        if (!canDrawOverlays || !hasAudioPermission) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Required permissions missing",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    val missingSummary = buildList {
                        if (!canDrawOverlays) add("Display over other apps (cursor & Takeover HUD)")
                        if (!hasAudioPermission) add("Microphone (natural voice input & interruption)")
                    }.joinToString(" · ")
                    Text(
                        text = "$missingSummary. Androidive will not bypass platform permissions. Grant them in system settings to enable full interaction.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!canDrawOverlays) {
                            OutlinedButton(onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                runCatching { context.startActivity(intent) }
                            }) {
                                Text("Overlay Settings")
                            }
                        }
                        if (!hasAudioPermission) {
                            OutlinedButton(onClick = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                                runCatching { context.startActivity(intent) }
                            }) {
                                Text("App Permissions")
                            }
                        }
                    }
                }
            }
        }

        // Floating cursor & annotation overlay permission + launch control
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    if (!canDrawOverlays) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    } else {
                        val svcIntent = Intent(context, AgentOverlayService::class.java).apply {
                            action = AgentOverlayService.ACTION_START
                        }
                        context.startService(svcIntent)
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(if (canDrawOverlays) "Start Cursor Overlay" else stringResource(R.string.overlay_permission))
            }
            OutlinedButton(
                onClick = {
                    val stopIntent = Intent(context, AgentOverlayService::class.java).apply {
                        action = AgentOverlayService.ACTION_TAKEOVER
                    }
                    context.startService(stopIntent)
                }
            ) {
                Text(stringResource(R.string.takeover))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { viewModel.sessionManager.togglePause() },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(if (snapshot.isPaused) R.string.resume else R.string.pause))
            }
            OutlinedButton(
                onClick = { viewModel.interruptSession() },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.interrupt))
            }
            Button(
                onClick = {
                    context.startService(
                        Intent(context, AgentOverlayService::class.java).apply {
                            action = AgentOverlayService.ACTION_STOP
                        }
                    )
                    viewModel.stopSession()
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.stop))
            }
        }

        OutlinedButton(onClick = {
            pendingConfirmation = AgentAction.SensitiveOperation(
                actionId = "demo_confirm_1",
                operationSummary = "Simulate sensitive action approval",
                rationale = "Verifies explicit confirmation gate before execution."
            )
        }) {
            Text("Preview Confirmation Gate")
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(emptyList<String>()) { line ->
                Text(text = line, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    pendingConfirmation?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingConfirmation = null },
            title = { Text(stringResource(R.string.confirm_action)) },
            text = { Text("${action.operationSummary}\n\n${action.rationale}") },
            confirmButton = {
                TextButton(onClick = { pendingConfirmation = null }) {
                    Text(stringResource(R.string.confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmation = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
