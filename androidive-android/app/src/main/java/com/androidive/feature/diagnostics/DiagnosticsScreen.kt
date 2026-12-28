package com.androidive.feature.diagnostics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.androidive.R
import com.androidive.diagnostics.DiagnosticsCoordinator
import com.androidive.diagnostics.LogEntry
import com.androidive.diagnostics.LogLevel
import com.androidive.diagnostics.PerformanceMonitor
import com.androidive.diagnostics.PerformanceSnapshot
import com.androidive.diagnostics.StructuredLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    private val coordinator: DiagnosticsCoordinator,
    performanceMonitor: PerformanceMonitor,
    logger: StructuredLogger
) : ViewModel() {
    val snapshot: StateFlow<PerformanceSnapshot> = performanceMonitor.snapshot
    val logs: StateFlow<List<LogEntry>> = logger.logs

    fun startMonitoring() {
        coordinator.startMonitoring()
    }

    fun refreshNow() {
        coordinator.refreshResourcesNow()
    }

    fun stopMonitoringIfIdle() {
        coordinator.stopMonitoring()
    }
}

@Composable
fun DiagnosticsScreen(
    viewModel: DiagnosticsViewModel = hiltViewModel()
) {
    val snap by viewModel.snapshot.collectAsState()
    val logs by viewModel.logs.collectAsState()
    val unavailable = stringResource(R.string.diag_unavailable)

    DisposableEffect(Unit) {
        viewModel.startMonitoring()
        onDispose {
            // Avoid keeping background polling active when leaving the diagnostics view.
            viewModel.stopMonitoringIfIdle()
        }
    }

    val recentAlerts = logs.filter { it.level != LogLevel.INFO }.takeLast(12).reversed()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.diagnostics),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = stringResource(R.string.diag_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = { viewModel.refreshNow() }) {
                    Text(stringResource(R.string.diag_refresh))
                }
            }
        }

        if (snap.highMemoryWarning || snap.lowBatteryWarning || snap.captureRevocationReason != null || snap.audioError != null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.diag_warnings_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        if (snap.highMemoryWarning) {
                            Text(
                                text = "High JVM heap usage (${snap.usedHeapMb} / ${snap.maxHeapMb} MB).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (snap.lowBatteryWarning) {
                            Text(
                                text = "Low battery (${snap.batteryPercent ?: "?"}%) and not charging.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        snap.captureRevocationReason?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        snap.audioError?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        item {
            DiagnosticCard(title = stringResource(R.string.diag_section_session)) {
                DiagnosticRow("State", snap.sessionState)
                DiagnosticRow("Active mode", snap.activeMode)
                DiagnosticRow("Control lock", if (snap.autonomousControlLocked) "Locked (manual takeover)" else "Unlocked")
                DiagnosticRow("Overlay active", if (snap.overlayActive) "Yes" else "No")
                DiagnosticRow("Reconnect attempts", snap.reconnectAttempts.toString())
                DiagnosticRow("Last recovery", snap.lastRecoveryEvent ?: unavailable)
            }
        }

        item {
            DiagnosticCard(title = stringResource(R.string.diag_section_provider)) {
                DiagnosticRow("Connection", if (snap.providerConnected) "Connected" else "Disconnected")
                DiagnosticRow("Provider", snap.providerId ?: unavailable)
                DiagnosticRow("Model", snap.modelId ?: unavailable)
                DiagnosticRow("Transport", snap.providerTransport ?: unavailable)
                DiagnosticRow(
                    "Session token",
                    snap.tokenExpiresAtEpochMs?.let { exp ->
                        val remainingSec = ((exp - System.currentTimeMillis()) / 1000L)
                        if (remainingSec > 0) "Expires in ${remainingSec}s" else "Expired"
                    } ?: unavailable
                )
                DiagnosticRow("Fallback triggered", if (snap.fallbackTriggered) "Yes" else "No")
                DiagnosticRow("Response latency", snap.lastProviderResponseLatencyMs?.let { "$it ms" } ?: unavailable)
                DiagnosticRow("Average latency", snap.avgProviderLatencyMs?.let { "$it ms" } ?: unavailable)
            }
        }

        item {
            DiagnosticCard(title = stringResource(R.string.diag_section_audio)) {
                DiagnosticRow("Capture active", if (snap.audioCapturing) "Yes" else "No")
                DiagnosticRow("Playback active", if (snap.audioPlaying) "Yes" else "No")
                DiagnosticRow("Echo canceler", snap.echoCancelerEnabled?.let { if (it) "Enabled" else "Off" } ?: unavailable)
                DiagnosticRow("Noise suppressor", snap.noiseSuppressorEnabled?.let { if (it) "Enabled" else "Off" } ?: unavailable)
                DiagnosticRow("Capture latency", snap.lastAudioCaptureLatencyMs?.let { "$it ms" } ?: unavailable)
                DiagnosticRow("Playback latency", snap.lastAudioPlaybackLatencyMs?.let { "$it ms" } ?: unavailable)
                DiagnosticRow("Dropped output chunks", snap.audioDroppedOutputChunks?.toString() ?: unavailable)
            }
        }

        item {
            DiagnosticCard(title = stringResource(R.string.diag_section_capture)) {
                DiagnosticRow("Screen capture", when {
                    snap.captureActive && snap.capturePaused -> "Paused"
                    snap.captureActive -> "Active (sampled)"
                    else -> "Inactive"
                })
                DiagnosticRow("Encode latency", snap.lastFrameEncodeLatencyMs?.let { "$it ms" } ?: unavailable)
                DiagnosticRow("Capture-to-send latency", snap.lastFrameCaptureLatencyMs?.let { "$it ms" } ?: unavailable)
                DiagnosticRow("Dropped frames", snap.droppedFrames?.toString() ?: unavailable)
                DiagnosticRow("Deduplicated frames", snap.skippedUnchangedFrames?.toString() ?: unavailable)
            }
        }

        item {
            DiagnosticCard(title = stringResource(R.string.diag_section_resources)) {
                DiagnosticRow("CPU time", snap.cpuTimeMs?.let { "$it ms" } ?: unavailable)
                DiagnosticRow(
                    "Heap memory",
                    if (snap.resourcesSampled && snap.maxHeapMb > 0L) "${snap.usedHeapMb} / ${snap.maxHeapMb} MB" else unavailable
                )
                DiagnosticRow(
                    "Battery",
                    snap.batteryPercent?.let { pct ->
                        val state = when (snap.isCharging) {
                            true -> "charging"
                            false -> "discharging"
                            null -> "status unknown"
                        }
                        "$pct% ($state)"
                    } ?: unavailable
                )
            }
        }

        item {
            Text(
                text = stringResource(R.string.diag_section_events),
                style = MaterialTheme.typography.titleMedium
            )
            HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
        }

        if (recentAlerts.isEmpty() && snap.lastErrorMessage == null) {
            item {
                Text(
                    text = stringResource(R.string.diag_no_errors),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            snap.lastErrorMessage?.let { err ->
                item {
                    Text(
                        text = "Last error: $err",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            items(recentAlerts, key = { "${it.timestampMs}_${it.tag}_${it.level}" }) { entry ->
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(
                        text = "${entry.level.name} · ${entry.tag}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (entry.level == LogLevel.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Text(
                        text = entry.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun DiagnosticCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            HorizontalDivider()
            content()
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
