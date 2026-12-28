package com.androidive.agent.runtime

import com.androidive.agent.actions.AgentAction
import com.androidive.agent.actions.MockActionExecutor
import com.androidive.core.common.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class AgentStage {
    OBSERVE,
    INTERPRET,
    PLAN,
    REQUEST_ACTION,
    EXECUTE,
    VERIFY
}

data class TimelineEntry(
    val id: String,
    val stage: AgentStage,
    val summary: String,
    val timestampMs: Long
)

interface ObservationEngine {
    suspend fun captureObservation(hasScreenShare: Boolean): String
}

interface TaskPlanner {
    suspend fun planNextAction(observation: String, userGoal: String): AgentAction
}

@Singleton
class Phase1AgentRuntime @Inject constructor(
    private val executor: MockActionExecutor
) {
    private val _timeline = MutableStateFlow<List<TimelineEntry>>(emptyList())
    val timeline: StateFlow<List<TimelineEntry>> = _timeline.asStateFlow()

    fun record(stage: AgentStage, summary: String) {
        val entry = TimelineEntry(
            id = "${stage.name}_${System.currentTimeMillis()}",
            stage = stage,
            summary = summary,
            timestampMs = System.currentTimeMillis()
        )
        _timeline.value = (_timeline.value + entry).takeLast(50)
    }

    fun runMockStep(action: AgentAction, userConfirmed: Boolean): AppResult<String> {
        record(AgentStage.REQUEST_ACTION, "Requested ${action::class.simpleName}: ${action.rationale}")
        return when (val result = executor.execute(action, userConfirmed)) {
            is AppResult.Success -> {
                record(AgentStage.EXECUTE, result.value.detail)
                record(AgentStage.VERIFY, "Phase 1 mock verification passed for ${action.actionId}.")
                AppResult.Success(result.value.detail)
            }
            is AppResult.Error -> {
                record(AgentStage.VERIFY, "Blocked: ${result.message}")
                result
            }
        }
    }

    fun clear() {
        _timeline.value = emptyList()
    }
}
