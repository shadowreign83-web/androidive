package com.androidive.overlay

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth driving the click-through floating cursor/annotation
 * overlay and the compact touchable action HUD.
 */
@Singleton
class OverlayController @Inject constructor() {

    private val _snapshot = MutableStateFlow(OverlaySnapshot())
    val snapshot: StateFlow<OverlaySnapshot> = _snapshot.asStateFlow()

    fun setOverlayActive(active: Boolean) {
        _snapshot.update {
            if (!active) {
                OverlaySnapshot(isOverlayActive = false, mode = it.mode)
            } else {
                it.copy(
                    isOverlayActive = true,
                    takeoverTriggered = false,
                    lastTakeoverReason = null
                )
            }
        }
    }

    fun setMode(mode: InteractionMode) {
        _snapshot.update {
            it.copy(
                mode = mode,
                currentActionDescription = if (mode == InteractionMode.GUIDE) {
                    "Guide mode: visual annotations only"
                } else {
                    "Control mode: cursor and approved actions"
                }
            )
        }
    }

    fun moveCursorTo(target: NormalizedPoint, label: String? = null) {
        val clamped = target.clamped()
        _snapshot.update {
            it.copy(
                isOverlayActive = true,
                takeoverTriggered = false,
                cursor = AgentCursorState(
                    visible = true,
                    position = clamped,
                    label = label,
                    isMoving = true,
                    isPressing = false
                ),
                currentActionDescription = label ?: "Moving cursor to (${"%.2f".format(clamped.x)}, ${"%.2f".format(clamped.y)})"
            )
        }
    }

    fun showTapIndicator(point: NormalizedPoint, label: String? = null, nowMs: Long = System.currentTimeMillis()) {
        val clamped = point.clamped()
        _snapshot.update {
            it.copy(
                isOverlayActive = true,
                cursor = it.cursor.copy(
                    visible = true,
                    position = clamped,
                    isMoving = false,
                    isPressing = true,
                    label = label
                ),
                activeTap = TapIndicator(
                    id = "tap_$nowMs",
                    point = clamped,
                    label = label,
                    createdAtMs = nowMs
                ),
                currentActionDescription = label?.let { l -> "Tap: $l" } ?: "Tap indicator displayed"
            )
        }
    }

    fun clearExpiredTap(nowMs: Long = System.currentTimeMillis()) {
        _snapshot.update { state ->
            val tap = state.activeTap ?: return@update state
            if (nowMs - tap.createdAtMs >= tap.durationMs) {
                state.copy(activeTap = null, cursor = state.cursor.copy(isPressing = false))
            } else {
                state
            }
        }
    }

    fun showDragTrail(
        start: NormalizedPoint,
        end: NormalizedPoint,
        label: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val s = start.clamped()
        val e = end.clamped()
        _snapshot.update {
            it.copy(
                isOverlayActive = true,
                cursor = AgentCursorState(
                    visible = true,
                    position = e,
                    label = label,
                    isMoving = true,
                    isPressing = true
                ),
                activeDrag = DragTrail(
                    id = "drag_$nowMs",
                    start = s,
                    end = e,
                    label = label,
                    progress = 0f,
                    createdAtMs = nowMs
                ),
                currentActionDescription = label?.let { l -> "Drag: $l" } ?: "Visualizing drag gesture"
            )
        }
    }

    fun highlightElement(
        id: String,
        bounds: NormalizedRect,
        label: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (!bounds.isValid()) return
        _snapshot.update { state ->
            val updated = (state.highlights.filterNot { it.id == id } +
                ElementHighlight(id, bounds, label, nowMs)).takeLast(12)
            state.copy(
                isOverlayActive = true,
                highlights = updated,
                currentActionDescription = "Highlighting: $label"
            )
        }
    }

    fun addAnnotation(annotation: ScreenAnnotation) {
        _snapshot.update { state ->
            state.copy(
                isOverlayActive = true,
                annotations = (state.annotations.filterNot { it.id == annotation.id } + annotation).takeLast(20),
                currentActionDescription = when (annotation) {
                    is ScreenAnnotation.CircleHighlight -> annotation.label ?: "Circled element"
                    is ScreenAnnotation.ArrowCallout -> annotation.label ?: "Added arrow callout"
                    is ScreenAnnotation.TextNote -> annotation.text
                    is ScreenAnnotation.FreehandPath -> "Added drawing annotation"
                }
            )
        }
    }

    fun clearAnnotations() {
        _snapshot.update {
            it.copy(
                highlights = emptyList(),
                annotations = emptyList(),
                activeTap = null,
                activeDrag = null
            )
        }
    }

    /**
     * Immediately halts visual actions and marks manual takeover.
     * Triggered by the floating HUD Stop/Takeover button, voice barge-in,
     * or external AccessibilityEvent detected during active execution.
     */
    fun triggerManualTakeover(reason: String) {
        _snapshot.update {
            it.copy(
                cursor = it.cursor.copy(isMoving = false, isPressing = false, label = "Paused"),
                activeTap = null,
                activeDrag = null,
                takeoverTriggered = true,
                lastTakeoverReason = reason,
                currentActionDescription = "Control returned to user: $reason"
            )
        }
    }

    fun updateActionDescription(text: String) {
        _snapshot.update { it.copy(currentActionDescription = text) }
    }
}
