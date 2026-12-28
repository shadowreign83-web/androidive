package com.androidive.agent.runtime

import com.androidive.agent.actions.AgentAction
import com.androidive.overlay.InteractionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class ModeEnforcementState(
    val mode: InteractionMode = InteractionMode.GUIDE,
    val autonomousControlLocked: Boolean = false,
    val lockReason: String? = null,
    val pendingActionIds: Set<String> = emptySet(),
    val cancelledActionCount: Int = 0
)

sealed interface ModeGateDecision {
    data object Allow : ModeGateDecision
    data class RequireUserApproval(val reason: String) : ModeGateDecision
    data class Denied(val reason: String) : ModeGateDecision
}

/**
 * Enforces hard separation between GUIDE and CONTROL modes and guarantees that
 * instant user takeover locks out autonomous actions until explicitly re-authorized.
 */
@Singleton
class ModePolicyGate @Inject constructor() {

    private val _state = MutableStateFlow(ModeEnforcementState())
    val state: StateFlow<ModeEnforcementState> = _state.asStateFlow()

    fun setMode(mode: InteractionMode) {
        _state.update { it.copy(mode = mode) }
    }

    fun registerPendingAction(actionId: String) {
        _state.update { it.copy(pendingActionIds = it.pendingActionIds + actionId) }
    }

    fun completePendingAction(actionId: String) {
        _state.update { it.copy(pendingActionIds = it.pendingActionIds - actionId) }
    }

    fun evaluate(action: AgentAction, userApproved: Boolean = false): ModeGateDecision {
        val current = _state.value
        val isUiMutation = action is AgentAction.MockTap ||
            action is AgentAction.DragGesture ||
            action is AgentAction.MockInputText ||
            action is AgentAction.SensitiveOperation

        if (!isUiMutation) {
            return ModeGateDecision.Allow
        }

        if (current.autonomousControlLocked) {
            return ModeGateDecision.Denied(
                "Autonomous control is locked after takeover (${current.lockReason ?: "user override"}). Explicit authorization required."
            )
        }

        if (current.mode == InteractionMode.GUIDE) {
            return if (userApproved) {
                ModeGateDecision.Allow
            } else {
                ModeGateDecision.Denied(
                    "GUIDE mode permits highlights, annotations, and cursor suggestions only. Switch to CONTROL mode or approve explicitly."
                )
            }
        }

        // CONTROL mode still requires explicit approval for sensitive/irreversible operations.
        return if (action is AgentAction.SensitiveOperation && !userApproved) {
            ModeGateDecision.RequireUserApproval(
                "Irreversible or sensitive action requires explicit confirmation even in CONTROL mode."
            )
        } else {
            ModeGateDecision.Allow
        }
    }

    /**
     * Immediately cancels all pending actions and locks autonomous execution.
     */
    fun triggerInstantTakeover(reason: String): Int {
        var cancelled = 0
        _state.update { current ->
            cancelled = current.pendingActionIds.size
            current.copy(
                autonomousControlLocked = true,
                lockReason = reason,
                pendingActionIds = emptySet(),
                cancelledActionCount = current.cancelledActionCount + cancelled
            )
        }
        return cancelled
    }

    /**
     * Only an explicit user action may clear the takeover lock and resume CONTROL mode.
     */
    fun authorizeControlResume() {
        _state.update {
            it.copy(
                autonomousControlLocked = false,
                lockReason = null
            )
        }
    }
}
