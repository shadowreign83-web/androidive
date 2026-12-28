package com.androidive.overlay

/**
 * Skydive-aligned interaction modes:
 * - GUIDE: Draw circles, arrows, highlights, and notes without operating controls.
 * - CONTROL: Move visible cursor, highlight targets, and dispatch approved gestures.
 */
enum class InteractionMode {
    GUIDE,
    CONTROL
}

data class NormalizedPoint(
    val x: Float,
    val y: Float
) {
    fun clamped(): NormalizedPoint = NormalizedPoint(
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f)
    )
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun isValid(): Boolean =
        left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f &&
            right > left && bottom > top
}

data class AgentCursorState(
    val visible: Boolean = false,
    val position: NormalizedPoint = NormalizedPoint(0.5f, 0.5f),
    val label: String? = null,
    val isMoving: Boolean = false,
    val isPressing: Boolean = false
)

data class TapIndicator(
    val id: String,
    val point: NormalizedPoint,
    val label: String?,
    val createdAtMs: Long,
    val durationMs: Long = 700L
)

data class DragTrail(
    val id: String,
    val start: NormalizedPoint,
    val end: NormalizedPoint,
    val label: String?,
    val progress: Float = 0f,
    val createdAtMs: Long,
    val durationMs: Long = 900L
)

data class ElementHighlight(
    val id: String,
    val bounds: NormalizedRect,
    val label: String,
    val createdAtMs: Long
)

sealed interface ScreenAnnotation {
    val id: String
    val createdAtMs: Long

    data class CircleHighlight(
        override val id: String,
        val center: NormalizedPoint,
        val radiusNormalized: Float,
        val label: String?,
        override val createdAtMs: Long
    ) : ScreenAnnotation

    data class ArrowCallout(
        override val id: String,
        val from: NormalizedPoint,
        val to: NormalizedPoint,
        val label: String?,
        override val createdAtMs: Long
    ) : ScreenAnnotation

    data class TextNote(
        override val id: String,
        val anchor: NormalizedPoint,
        val text: String,
        override val createdAtMs: Long
    ) : ScreenAnnotation

    data class FreehandPath(
        override val id: String,
        val points: List<NormalizedPoint>,
        override val createdAtMs: Long
    ) : ScreenAnnotation
}

data class OverlaySnapshot(
    val isOverlayActive: Boolean = false,
    val mode: InteractionMode = InteractionMode.GUIDE,
    val cursor: AgentCursorState = AgentCursorState(),
    val activeTap: TapIndicator? = null,
    val activeDrag: DragTrail? = null,
    val highlights: List<ElementHighlight> = emptyList(),
    val annotations: List<ScreenAnnotation> = emptyList(),
    val currentActionDescription: String = "",
    val takeoverTriggered: Boolean = false,
    val lastTakeoverReason: String? = null
)
