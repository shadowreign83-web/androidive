package com.androidive.realtime.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class AudioEngineState(
    val isCapturing: Boolean = false,
    val isPlaying: Boolean = false,
    val echoCancelerEnabled: Boolean = false,
    val noiseSuppressorEnabled: Boolean = false,
    val droppedOutputChunks: Long = 0L,
    val lastCaptureLatencyMs: Long = 0L,
    val lastPlaybackLatencyMs: Long = 0L,
    val errorMessage: String? = null
)

/**
 * Hardware-backed AudioRecord capture controller using VOICE_COMMUNICATION source
 * so Android can enable AcousticEchoCanceler and NoiseSuppressor when available.
 */
@Singleton
class AndroidAudioCaptureController @Inject constructor(
    private val vad: VoiceActivityDetector
) : AudioCaptureController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private val _state = MutableStateFlow(AudioEngineState())
    val state: StateFlow<AudioEngineState> = _state.asStateFlow()

    @SuppressLint("MissingPermission")
    override fun startCapture(sampleRateHz: Int, onChunk: (ByteArray) -> Unit) {
        if (captureJob?.isActive == true) return

        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRateHz, channelConfig, encoding)
        if (minBuf <= 0) {
            _state.value = AudioEngineState(errorMessage = "AudioRecord buffer unavailable for $sampleRateHz Hz.")
            return
        }

        val bufferSize = (minBuf * 2).coerceAtLeast(3200)
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRateHz,
                channelConfig,
                encoding,
                bufferSize
            )
        } catch (t: Throwable) {
            _state.value = AudioEngineState(errorMessage = "AudioRecord init failed: ${t.message}")
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            _state.value = AudioEngineState(errorMessage = "AudioRecord failed to initialize (check RECORD_AUDIO permission).")
            return
        }

        val sessionId = record.audioSessionId
        val aecEnabled = if (AcousticEchoCanceler.isAvailable()) {
            runCatching {
                AcousticEchoCanceler.create(sessionId)?.also { it.enabled = true }
            }.getOrNull()?.also { echoCanceler = it }?.enabled == true
        } else false

        val nsEnabled = if (NoiseSuppressor.isAvailable()) {
            runCatching {
                NoiseSuppressor.create(sessionId)?.also { it.enabled = true }
            }.getOrNull()?.also { noiseSuppressor = it }?.enabled == true
        } else false

        audioRecord = record
        record.startRecording()
        _state.value = AudioEngineState(
            isCapturing = true,
            echoCancelerEnabled = aecEnabled,
            noiseSuppressorEnabled = nsEnabled
        )

        val frameBytes = ByteArray((sampleRateHz / 25) * 2) // 40ms PCM16 frame
        captureJob = scope.launch {
            try {
                while (isActive && record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val startNs = System.nanoTime()
                    val read = record.read(frameBytes, 0, frameBytes.size)
                    if (read > 0) {
                        val chunk = frameBytes.copyOf(read)
                        vad.analyzePcm16(chunk)
                        onChunk(chunk)
                        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                        _state.value = _state.value.copy(lastCaptureLatencyMs = elapsedMs)
                    }
                }
            } catch (_: CancellationException) {
                // Clean cancellation
            } finally {
                releaseRecordInternal()
            }
        }
    }

    override fun stopCapture() {
        captureJob?.cancel()
        captureJob = null
        releaseRecordInternal()
        vad.reset()
        _state.value = _state.value.copy(isCapturing = false)
    }

    private fun releaseRecordInternal() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
    }
}

/**
 * Bounded-buffer AudioTrack streaming player supporting instant flush on user barge-in.
 */
@Singleton
class AndroidAudioPlaybackController @Inject constructor() : AudioPlaybackController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var audioTrack: AudioTrack? = null
    private var playJob: Job? = null
    private var currentSampleRate = 24_000
    private var droppedChunks = 0L

    private val outputChannel = Channel<ByteArray>(
        capacity = 24,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
        onUndeliveredElement = {
            droppedChunks++
            _droppedOutputChunks.value = droppedChunks
        }
    )

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _lastPlaybackLatencyMs = MutableStateFlow<Long?>(null)
    val lastPlaybackLatencyMs: StateFlow<Long?> = _lastPlaybackLatencyMs.asStateFlow()

    private val _droppedOutputChunks = MutableStateFlow(0L)
    val droppedOutputChunks: StateFlow<Long> = _droppedOutputChunks.asStateFlow()

    override fun enqueuePcm16(bytes: ByteArray, sampleRateHz: Int) {
        ensureTrack(sampleRateHz)
        outputChannel.trySend(bytes)
    }

    private fun ensureTrack(sampleRateHz: Int) {
        if (audioTrack != null && currentSampleRate == sampleRateHz && playJob?.isActive == true) return
        flushAndStop()
        currentSampleRate = sampleRateHz
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack = track
        track.play()
        _isPlaying.value = true

        playJob = scope.launch {
            try {
                for (chunk in outputChannel) {
                    if (!isActive) break
                    val startNs = System.nanoTime()
                    track.write(chunk, 0, chunk.size)
                    val writeMs = (System.nanoTime() - startNs) / 1_000_000L
                    _lastPlaybackLatencyMs.value = writeMs.coerceAtLeast(0L)
                }
            } catch (_: CancellationException) {
                // Clean cancellation
            } finally {
                _isPlaying.value = false
            }
        }
    }

    override fun flushAndStop() {
        playJob?.cancel()
        playJob = null
        while (outputChannel.tryReceive().isSuccess) {
            // Drain stale buffered audio immediately for barge-in responsiveness.
        }
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null
        _isPlaying.value = false
    }

    fun getDroppedChunks(): Long = droppedChunks
}

/**
 * Coordinates capture, playback, VAD-triggered barge-in, and lifecycle teardown.
 * Pure Kotlin state transitions so JVM unit tests can exercise it with fakes.
 */
class AudioSessionCoordinator(
    private val capture: AudioCaptureController,
    private val playback: AudioPlaybackController,
    private val onBargeIn: () -> Unit = {}
) {
    var isActive: Boolean = false
        private set
    var isAgentSpeaking: Boolean = false
        private set
    var interruptCount: Int = 0
        private set

    fun start(sampleRateHz: Int = 16_000, onCaptureChunk: (ByteArray) -> Unit): Boolean {
        if (isActive) return false
        isActive = true
        capture.startCapture(sampleRateHz, onCaptureChunk)
        return true
    }

    fun onAgentAudioReceived(pcm16Bytes: ByteArray, sampleRateHz: Int = 24_000) {
        if (!isActive) return
        isAgentSpeaking = true
        playback.enqueuePcm16(pcm16Bytes, sampleRateHz)
    }

    fun onVoiceActivityDetected() {
        if (isActive && isAgentSpeaking) {
            interruptPlayback()
            onBargeIn()
        }
    }

    fun interruptPlayback() {
        playback.flushAndStop()
        isAgentSpeaking = false
        interruptCount++
    }

    fun stop() {
        if (!isActive) return
        capture.stopCapture()
        playback.flushAndStop()
        isAgentSpeaking = false
        isActive = false
    }
}
