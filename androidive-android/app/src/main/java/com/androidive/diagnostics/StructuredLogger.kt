package com.androidive.diagnostics

import com.androidive.core.security.SecretRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class LogLevel { INFO, WARN, ERROR }

data class LogEntry(
    val timestampMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String
)

data class LifecycleMetrics(
    val totalSessionsStarted: Int = 0,
    val reconnectCount: Int = 0,
    val interruptedCount: Int = 0,
    val errorCount: Int = 0
)

/**
 * In-memory structured logger that always runs [SecretRedactor] before storing messages.
 */
@Singleton
class StructuredLogger @Inject constructor() {
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _metrics = MutableStateFlow(LifecycleMetrics())
    val metrics: StateFlow<LifecycleMetrics> = _metrics.asStateFlow()

    private var knownSecrets: Set<String> = emptySet()

    fun registerSecretForRedaction(secret: String) {
        if (secret.length >= 6) {
            knownSecrets = knownSecrets + secret
        }
    }

    fun info(tag: String, message: String) = append(LogLevel.INFO, tag, message)
    fun warn(tag: String, message: String) = append(LogLevel.WARN, tag, message)
    fun error(tag: String, message: String) {
        _metrics.value = _metrics.value.copy(errorCount = _metrics.value.errorCount + 1)
        append(LogLevel.ERROR, tag, message)
    }

    fun recordSessionStart() {
        _metrics.value = _metrics.value.copy(totalSessionsStarted = _metrics.value.totalSessionsStarted + 1)
    }

    fun recordReconnect() {
        _metrics.value = _metrics.value.copy(reconnectCount = _metrics.value.reconnectCount + 1)
    }

    fun recordInterrupt() {
        _metrics.value = _metrics.value.copy(interruptedCount = _metrics.value.interruptedCount + 1)
    }

    fun clear() {
        _logs.value = emptyList()
    }

    private fun append(level: LogLevel, tag: String, raw: String) {
        val safeMessage = SecretRedactor.redact(raw, knownSecrets)
        val entry = LogEntry(System.currentTimeMillis(), level, tag, safeMessage)
        _logs.value = (_logs.value + entry).takeLast(150)
    }
}
