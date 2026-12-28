package com.androidive

import com.androidive.agent.actions.ActionValidator
import com.androidive.agent.actions.AgentAction
import com.androidive.agent.actions.MockActionExecutor
import com.androidive.core.common.AppResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionValidatorTest {
    private val validator = ActionValidator()
    private val executor = MockActionExecutor(validator)

    @Test
    fun describeScreenRequiresNoConfirmation() {
        val result = validator.validate(
            AgentAction.DescribeScreen("obs_1", "Inspect current view"),
            accessibilityEnabled = false
        )
        assertTrue(result.allowed)
        assertFalse(result.requiresUserConfirmation)
    }

    @Test
    fun outOfBoundsTapIsRejected() {
        val result = validator.validate(
            AgentAction.MockTap("tap_1", 1.5f, 0.2f, "Submit", "Invalid coordinate"),
            accessibilityEnabled = true
        )
        assertFalse(result.allowed)
    }

    @Test
    fun sensitiveActionBlocksWithoutExplicitConfirmation() {
        val result = executor.execute(
            AgentAction.SensitiveOperation("op_1", "Delete message", "Irreversible operation"),
            userConfirmed = false
        )
        assertTrue(result is AppResult.Error)
    }

    @Test
    fun sensitiveActionSucceedsWhenUserConfirmed() {
        val result = executor.execute(
            AgentAction.SensitiveOperation("op_2", "Send reply", "User confirmed action"),
            userConfirmed = true
        )
        assertTrue(result is AppResult.Success)
    }
}
