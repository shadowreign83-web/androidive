package com.androidive

import com.androidive.overlay.InteractionMode
import com.androidive.overlay.NormalizedPoint
import com.androidive.overlay.NormalizedRect
import com.androidive.overlay.OverlayController
import com.androidive.overlay.ScreenAnnotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayControllerTest {
    @Test
    fun clampsCursorCoordinatesToNormalizedBounds() {
        val controller = OverlayController()
        controller.moveCursorTo(NormalizedPoint(1.8f, -0.5f), label = "Submit")
        val cursor = controller.snapshot.value.cursor
        assertTrue(cursor.visible)
        assertEquals(1.0f, cursor.position.x, 0.0001f)
        assertEquals(0.0f, cursor.position.y, 0.0001f)
        assertEquals("Submit", cursor.label)
    }

    @Test
    fun tapIndicatorExpiresAfterDuration() {
        val controller = OverlayController()
        controller.showTapIndicator(NormalizedPoint(0.5f, 0.5f), "Tap", nowMs = 1_000L)
        assertNotNull(controller.snapshot.value.activeTap)
        controller.clearExpiredTap(nowMs = 1_200L)
        assertNotNull(controller.snapshot.value.activeTap)
        controller.clearExpiredTap(nowMs = 2_000L)
        assertNull(controller.snapshot.value.activeTap)
    }

    @Test
    fun rejectsInvalidHighlightRectBounds() {
        val controller = OverlayController()
        controller.highlightElement("bad", NormalizedRect(0.8f, 0.5f, 0.2f, 0.9f), "Invalid")
        assertTrue(controller.snapshot.value.highlights.isEmpty())
    }

    @Test
    fun manualTakeoverClearsInFlightIndicatorsAndSetsFlag() {
        val controller = OverlayController()
        controller.setMode(InteractionMode.CONTROL)
        controller.showDragTrail(NormalizedPoint(0.2f, 0.8f), NormalizedPoint(0.2f, 0.2f), "Scroll up", 1_000L)
        controller.addAnnotation(
            ScreenAnnotation.CircleHighlight("c1", NormalizedPoint(0.5f, 0.5f), 0.1f, "Look here", 1_000L)
        )
        controller.triggerManualTakeover("User touched screen")
        val snap = controller.snapshot.value
        assertTrue(snap.takeoverTriggered)
        assertFalse(snap.cursor.isMoving)
        assertNull(snap.activeDrag)
        assertNull(snap.activeTap)
        assertEquals("User touched screen", snap.lastTakeoverReason)
    }
}
