package com.androidive.realtime.session

import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providerapi.ProviderConfig
import com.androidive.ai.providerapi.ProviderEvent
import com.androidive.core.common.AppResult
import com.androidive.core.common.DispatcherProvider
import com.androidive.diagnostics.PerformanceMonitor
import com.androidive.diagnostics.StructuredLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

enum class SessionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    LISTENING,
    PROCESSING,
    RESPONDING,
    EXECUTING,
    INTERRUPTED,
    ERROR
}

data class ReconnectPolicy(
    val maxAttempts: Int = 3,
    val baseDelayMs: Long = 1_000L,
    val maxDelayMs: Long = 8_000L
) {
    fun delayForAttempt(attempt: Int): Long {
        val factor = 1L shl (attempt.coerceAtLeast(0).coerceAtMost(4))
        return (baseDelayMs * factor).coerceAtMost(maxDelayMs)
    }
}

data class SessionSnapshot(
    val state: SessionState = SessionState.DISCONNECTED,
    val sessionId: String? = null,
    val providerId: String? = null,
    val modelId: String? = null,
    val isPaused: Boolean = false,
    val reconnectAttempt: Int = 0,
    val errorMessage: String? = null,
    val startedAtMs: Long? = null
)

@Singleton
class LiveSessionManager @Inject constructor(
    private val dispatchers: DispatcherProvider,
    private val logger: StructuredLogger,
    private val performanceMonitor: PerformanceMonitor
) {
    /** Secondary constructor preserving JVM unit test call sites without Hilt. */
    constructor(
        dispatchers: DispatcherProvider,
        logger: StructuredLogger
    ) : this(dispatchers, logger, PerformanceMonitor())
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val mutex = Mutex()
    private val reconnectPolicy = ReconnectPolicy()

    private val _snapshot = MutableStateFlow(SessionSnapshot())
    val snapshot: StateFlow<SessionSnapshot> = _snapshot.asStateFlow()

    private var activeProvider: AIProvider? = null
    private var activeConfig: ProviderConfig? = null
    private var eventJob: Job? = null
    private var reconnectJob: Job? = null

    suspend fun startSession(
        sessionId: String,
        provider: AIProvider,
        config: ProviderConfig
    ): AppResult<Unit> = mutex.withLock {
        // Prevent duplicate active sessions.
        val current = _snapshot.value.state
        if (current != SessionState.DISCONNECTED && current != SessionState.ERROR) {
            return AppResult.Error("A live session is already active (state=$current). Stop it before starting a new one.")
        }

        _snapshot.value = SessionSnapshot(
            state = SessionState.CONNECTING,
            sessionId = sessionId,
            providerId = provider.providerId,
            modelId = config.modelId,
            startedAtMs = System.currentTimeMillis()
        )
        performanceMonitor.recordSessionState(
            stateName = SessionState.CONNECTING.name,
            reconnectAttempts = 0,
            providerId = provider.providerId,
            modelId = config.modelId
        )
        logger.recordSessionStart()
        logger.info("LiveSessionManager", "Starting session $sessionId with ${provider.providerId}/${config.modelId}")

        val initResult = provider.initialize(config)
        if (initResult is AppResult.Error) {
            _snapshot.update { it.copy(state = SessionState.ERROR, errorMessage = initResult.message) }
            logger.error("LiveSessionManager", "Provider init failed: ${initResult.message}")
            return initResult
        }

        activeProvider = provider
        activeConfig = config

        eventJob?.cancel()
        eventJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            provider.events.collect { event -> handleProviderEvent(event) }
        }

        val connectResult = provider.connect()
        if (connectResult is AppResult.Error) {
            cleanupLocked()
            _snapshot.update { it.copy(state = SessionState.ERROR, errorMessage = connectResult.message) }
            logger.error("LiveSessionManager", "Provider connect failed: ${connectResult.message}")
            return connectResult
        }

        return AppResult.Success(Unit)
    }

    private fun handleProviderEvent(event: ProviderEvent) {
        when (event) {
            ProviderEvent.Connected -> {
                _snapshot.update {
                    it.copy(
                        state = SessionState.CONNECTED,
                        reconnectAttempt = 0,
                        errorMessage = null
                    )
                }
            }
            is ProviderEvent.Disconnected -> {
                val wasError = event.reason != null
                _snapshot.update {
                    it.copy(
                        state = if (wasError) SessionState.ERROR else SessionState.DISCONNECTED,
                        errorMessage = event.reason
                    )
                }
            }
            is ProviderEvent.TextDelta, is ProviderEvent.AudioChunk -> {
                _snapshot.update { it.copy(state = SessionState.RESPONDING) }
            }
            is ProviderEvent.ToolCall -> {
                _snapshot.update { it.copy(state = SessionState.EXECUTING) }
            }
            ProviderEvent.TurnComplete -> {
                _snapshot.update {
                    val next = if (it.isPaused) SessionState.CONNECTED else SessionState.LISTENING
                    it.copy(state = next)
                }
            }
            ProviderEvent.Interrupted -> {
                _snapshot.update { it.copy(state = SessionState.INTERRUPTED) }
            }
            is ProviderEvent.Error -> {
                logger.error("LiveSessionManager", "Stream error (recoverable=${event.recoverable}): ${event.message}")
                if (event.recoverable) {
                    scheduleReconnect(event.message)
                } else {
                    _snapshot.update { it.copy(state = SessionState.ERROR, errorMessage = event.message) }
                }
            }
            is ProviderEvent.TranscriptUpdate -> Unit
        }
    }

    private fun scheduleReconnect(reason: String) {
        val currentAttempt = _snapshot.value.reconnectAttempt
        if (currentAttempt >= reconnectPolicy.maxAttempts) {
            _snapshot.update {
                it.copy(
                    state = SessionState.ERROR,
                    errorMessage = "Max reconnect attempts reached: $reason"
                )
            }
            return
        }
        val nextAttempt = currentAttempt + 1
        val delayMs = reconnectPolicy.delayForAttempt(currentAttempt)
        _snapshot.update {
            it.copy(
                state = SessionState.CONNECTING,
                reconnectAttempt = nextAttempt,
                errorMessage = "Reconnecting ($nextAttempt/${reconnectPolicy.maxAttempts})..."
            )
        }
        logger.recordReconnect()
        performanceMonitor.recordSessionState(
            stateName = SessionState.CONNECTING.name,
            reconnectAttempts = nextAttempt
        )
        performanceMonitor.recordRecoveryEvent("Reconnect attempt $nextAttempt/${reconnectPolicy.maxAttempts}")
        reconnectJob?.cancel()
        val targetProvider = activeProvider
        reconnectJob = scope.launch {
            try {
                delay(delayMs)
                mutex.withLock {
                    if (
                        _snapshot.value.state == SessionState.CONNECTING &&
                        activeProvider != null &&
                        activeProvider === targetProvider
                    ) {
                        activeProvider?.connect()
                    }
                }
            } catch (_: CancellationException) {
                // Clean cancellation
            }
        }
    }

    fun transitionTo(state: SessionState) {
        _snapshot.update { it.copy(state = state) }
    }

    fun togglePause() {
        _snapshot.update {
            val paused = !it.isPaused
            it.copy(
                isPaused = paused,
                state = if (paused && it.state == SessionState.LISTENING) SessionState.CONNECTED else it.state
            )
        }
    }

    /**
     * Handles app backgrounding safely without dropping an active MediaProjection session,
     * pausing speculative reconnect loops if the provider is not yet connected.
     */
    fun onAppBackgrounded() {
        if (_snapshot.value.state == SessionState.CONNECTING) {
            reconnectJob?.cancel()
            reconnectJob = null
            logger.info("LiveSessionManager", "App backgrounded during connect; paused reconnect loop.")
        }
    }

    /**
     * Attempts safe single-shot recovery when returning to foreground after an interrupted or error state.
     */
    suspend fun recoverSession(): AppResult<Unit> = mutex.withLock {
        val current = _snapshot.value.state
        val provider = activeProvider ?: return AppResult.Error("No active provider to recover.")
        if (current != SessionState.ERROR && current != SessionState.INTERRUPTED) {
            return AppResult.Success(Unit)
        }
        _snapshot.update {
            it.copy(state = SessionState.CONNECTING, reconnectAttempt = 0, errorMessage = null)
        }
        performanceMonitor.recordRecoveryEvent("Manual single-shot session recovery initiated")
        return provider.connect()
    }

    suspend fun interrupt() {
        reconnectJob?.cancel()
        reconnectJob = null
        activeProvider?.interrupt()
        _snapshot.update { it.copy(state = SessionState.INTERRUPTED) }
        logger.recordInterrupt()
        logger.info("LiveSessionManager", "Session interrupted by user")
    }

    suspend fun stopSession() = mutex.withLock {
        logger.info("LiveSessionManager", "Stopping session ${_snapshot.value.sessionId}")
        cleanupLocked()
        _snapshot.value = SessionSnapshot(state = SessionState.DISCONNECTED)
    }

    private suspend fun cleanupLocked() {
        reconnectJob?.cancel()
        reconnectJob = null
        eventJob?.cancel()
        eventJob = null
        runCatching { activeProvider?.disconnect() }
        activeProvider = null
        activeConfig = null
    }
}
