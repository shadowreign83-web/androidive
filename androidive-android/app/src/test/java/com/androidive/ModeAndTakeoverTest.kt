package com.androidive

import com.androidive.agent.actions.AgentAction
import com.androidive.agent.runtime.ModeGateDecision
import com.androidive.agent.runtime.ModePolicyGate
import com.androidive.overlay.InteractionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeAndTakeoverTest {
    @Test
    fun guideModeBlocksUiMutationsWithoutExplicitApproval() {
        val gate = ModePolicyGate()
        gate.setMode(InteractionMode.GUIDE)

        val highlight = AgentAction.HighlightElement("h1", 0.1f, 0.2f, 0.5f, 0.4f, "Wi-Fi", "Guide user")
        val tap = AgentAction.MockTap("t1", 0.5f, 0.5f, "Save", "Mutate UI")

        assertTrue(gate.evaluate(highlight) is ModeGateDecision.Allow)
        assertTrue(gate.evaluate(tap) is ModeGateDecision.Denied)
        assertTrue(gate.evaluate(tap, userApproved = true) is ModeGateDecision.Allow)
    }

    @Test
    fun instantTakeoverCancelsPendingActionsAndLocksAutonomousResume() {
        val gate = ModePolicyGate()
        gate.setMode(InteractionMode.CONTROL)
        gate.registerPendingAction("act_1")
        gate.registerPendingAction("act_2")

        val cancelled = gate.triggerInstantTakeover("External touch detected")
        assertEquals(2, cancelled)
        assertTrue(gate.state.value.autonomousControlLocked)
        assertTrue(gate.state.value.pendingActionIds.isEmpty())

        val tap = AgentAction.MockTap("t2", 0.4f, 0.4f, "Next", "Continue")
        assertTrue(gate.evaluate(tap) is ModeGateDecision.Denied)

        // Only explicit authorization unlocks control again.
        gate.authorizeControlResume()
        assertFalse(gate.state.value.autonomousControlLocked)
        assertTrue(gate.evaluate(tap) is ModeGateDecision.Allow)
    }
}
