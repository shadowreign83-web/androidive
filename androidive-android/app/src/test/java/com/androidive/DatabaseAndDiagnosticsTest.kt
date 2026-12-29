package com.androidive

import androidx.room.Database
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providerapi.ModelCapabilities
import com.androidive.ai.providerapi.ProviderConfig
import com.androidive.ai.providerapi.ProviderEvent
import com.androidive.ai.providerapi.ToolCallResponse
import com.androidive.ai.providerapi.VideoInputMode
import com.androidive.core.common.AppResult
import com.androidive.core.common.DispatcherProvider
import com.androidive.core.database.AndroidiveDatabase
import com.androidive.core.database.AndroidiveDatabaseMigrations
import com.androidive.diagnostics.PerformanceMonitor
import com.androidive.diagnostics.StructuredLogger
import com.androidive.realtime.session.LiveSessionManager
import com.androidive.realtime.session.SessionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private class DiagTestProvider : AIProvider {
    override val providerId = "diag-test"
    override val capabilities = ModelCapabilities(
        modelId = "diag-v1",
        displayName = "Diag Double",
        supportsText = true,
        supportsAudioInput = true,
        supportsAudioOutput = true,
        supportsImageInput = true,
        videoInputMode = VideoInputMode.SAMPLED_IMAGES,
        supportsToolCalling = false,
        supportsStreamingEvents = true,
        supportsInterruption = true,
        supportsShortLivedTokens = false,
        maxRecommendedFps = 1.0f,
        notes = "Phase 3B diagnostics test double"
    )
    private val _events = MutableSharedFlow<ProviderEvent>(extraBufferCapacity = 16)
    override val events: Flow<ProviderEvent> = _events

    override suspend fun initialize(config: ProviderConfig) = AppResult.Success(Unit)
    override suspend fun testConnectivity(config: ProviderConfig) = AppResult.Success("OK")
    override suspend fun connect(): AppResult<Unit> {
        _events.tryEmit(ProviderEvent.Connected)
        return AppResult.Success(Unit)
    }
    override suspend fun disconnect() {
        _events.tryEmit(ProviderEvent.Disconnected(null))
    }
    override suspend fun sendText(text: String) = AppResult.Success(Unit)
    override suspend fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRateHz: Int) = AppResult.Success(Unit)
    override suspend fun sendImageFrame(jpegBytes: ByteArray, width: Int, height: Int) = AppResult.Success(Unit)
    override suspend fun sendToolResult(response: ToolCallResponse) = AppResult.Success(Unit)
    override suspend fun interrupt() = AppResult.Success(Unit)

    fun emitRecoverableError(msg: String) {
        _events.tryEmit(ProviderEvent.Error(msg, recoverable = true))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DatabaseAndDiagnosticsTest {

    @Test
    fun roomDatabaseEnablesSchemaExportAndUsesValidMigrationChain() {
        // Room annotation is not guaranteed to be visible through JVM reflection.
        assertEquals("androidive.db", AndroidiveDatabase.DB_NAME)
        assertEquals(1, AndroidiveDatabase.CURRENT_VERSION)
        assertNotNull(AndroidiveDatabase::class.java.getDeclaredMethod("taskRecordDao"))
        assertNotNull(AndroidiveDatabase::class.java.getDeclaredMethod("auditEventDao"))
        assertTrue(AndroidiveDatabaseMigrations.validateChain())

        // Reject invalid future chains (gap or non-forward migration).
        val noop = { _: SupportSQLiteDatabase -> }
        val m1to3 = object : Migration(1, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = noop(db)
        }
        val backward = object : Migration(2, 1) {
            override fun migrate(db: SupportSQLiteDatabase) = noop(db)
        }
        assertFalse(AndroidiveDatabaseMigrations.validateChain(emptyArray(), targetVersion = 2))
        assertFalse(AndroidiveDatabaseMigrations.validateChain(arrayOf(m1to3), targetVersion = 2))
        assertFalse(AndroidiveDatabaseMigrations.validateChain(arrayOf(backward), targetVersion = 2))
    }

    @Test
    fun unmeasuredDiagnosticsMetricsRemainExplicitlyUnavailable() {
        val monitor = PerformanceMonitor()
        val snap = monitor.snapshot.value

        assertEquals("DISCONNECTED", snap.sessionState)
        assertFalse(snap.providerConnected)
        assertNull(snap.providerId)
        assertNull(snap.lastAudioCaptureLatencyMs)
        assertNull(snap.lastAudioPlaybackLatencyMs)
        assertNull(snap.audioDroppedOutputChunks)
        assertNull(snap.lastFrameCaptureLatencyMs)
        assertNull(snap.lastFrameEncodeLatencyMs)
        assertNull(snap.droppedFrames)
        assertNull(snap.skippedUnchangedFrames)
        assertNull(snap.lastProviderResponseLatencyMs)
        assertNull(snap.avgProviderLatencyMs)
        assertNull(snap.cpuTimeMs)
        assertNull(snap.batteryPercent)
        assertFalse(snap.resourcesSampled)
    }

    @Test
    fun diagnosticsCollectsModeAudioCaptureAndResetsCleanly() = runTest {
        val monitor = PerformanceMonitor()
        val emissions = mutableListOf<String>()
        val job = launch {
            monitor.snapshot.take(4).toList().forEach { emissions.add(it.activeMode) }
        }
        runCurrent()

        monitor.recordModeAndOverlay("CONTROL", autonomousControlLocked = true, overlayActive = true, takeoverTriggered = true)
        runCurrent()
        monitor.recordAudioCaptureState(true, echoCancelerEnabled = true, noiseSuppressorEnabled = false, lastCaptureLatencyMs = 19L, errorMessage = null)
        runCurrent()
        monitor.recordAudioPlayback(latencyMs = 12L, droppedChunks = 1L, isPlaying = true)
        runCurrent()
        monitor.recordCaptureState(isActive = true, isPaused = false, dropped = 2L, skippedUnchanged = 5L, lastEncodeLatencyMs = 31L, revocationReason = null)
        runCurrent()
        job.join()

        val snap = monitor.snapshot.value
        assertEquals("CONTROL", snap.activeMode)
        assertTrue(snap.autonomousControlLocked)
        assertTrue(snap.overlayActive)
        assertTrue(snap.takeoverTriggered)
        assertEquals(19L, snap.lastAudioCaptureLatencyMs)
        assertEquals(12L, snap.lastAudioPlaybackLatencyMs)
        assertEquals(1L, snap.audioDroppedOutputChunks)
        assertEquals(31L, snap.lastFrameEncodeLatencyMs)
        assertEquals(2L, snap.droppedFrames)
        assertEquals(5L, snap.skippedUnchangedFrames)

        monitor.resetSessionMetrics()
        assertEquals("GUIDE", monitor.snapshot.value.activeMode)
        assertNull(monitor.snapshot.value.lastAudioPlaybackLatencyMs)
    }

    @Test
    fun liveSessionManagerPropagatesStatusAndRecoveryToPerformanceMonitor() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }
        val monitor = PerformanceMonitor()
        val manager = LiveSessionManager(dispatchers, StructuredLogger(), monitor)
        val provider = DiagTestProvider()

        manager.startSession("diag_s1", provider, ProviderConfig("diag-test", "diag-v1", "local-token"))
        runCurrent()

        assertEquals(SessionState.CONNECTING.name, monitor.snapshot.value.sessionState)
        assertEquals("diag-test", monitor.snapshot.value.providerId)
        assertEquals("diag-v1", monitor.snapshot.value.modelId)

        advanceUntilIdle()
        provider.emitRecoverableError("Transient reset")
        runCurrent()

        assertEquals(1, monitor.snapshot.value.reconnectAttempts)
        assertNotNull(monitor.snapshot.value.lastRecoveryEvent)

        manager.stopSession()
    }

    @Test
    fun englishAndArabicStringResourcesShareIdenticalKeys() {
        val enFile = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml")
        ).firstOrNull { it.exists() }
        val arFile = listOf(
            File("src/main/res/values-ar/strings.xml"),
            File("app/src/main/res/values-ar/strings.xml")
        ).firstOrNull { it.exists() }

        assertNotNull("English strings.xml must exist", enFile)
        assertNotNull("Arabic values-ar/strings.xml must exist", arFile)

        val keyRegex = Regex("<string\\s+name=\"([^\"]+)\"")
        val enKeys = keyRegex.findAll(enFile!!.readText()).map { it.groupValues[1] }.toSet()
        val arKeys = keyRegex.findAll(arFile!!.readText()).map { it.groupValues[1] }.toSet()

        assertTrue(enKeys.contains("live"))
        assertTrue(enKeys.contains("diagnostics"))
        assertTrue(enKeys.contains("diag_unavailable"))
        assertEquals("EN and AR string resource keys must match exactly", enKeys, arKeys)
    }
}
