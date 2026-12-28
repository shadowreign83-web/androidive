package com.androidive.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Click-through native Canvas view rendering the Androidive floating AI cursor,
 * tap ripples, drag trajectory arrows, element highlight boxes, and annotations.
 * Must always be hosted in a WindowManager layout with FLAG_NOT_TOUCHABLE so user
 * input passes straight through to underlying apps.
 */
class AgentOverlayView(context: Context) : View(context) {

    private var state: OverlaySnapshot = OverlaySnapshot()
    private val density = context.resources.displayMetrics.density

    private val accentColor = Color.parseColor("#0F766E")
    private val highlightFillColor = Color.argb(36, 15, 118, 110)
    private val annotationColor = Color.parseColor("#D97706")

    private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    private val cursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    private val dragPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(12f * density, 8f * density), 0f)
    }
    private val highlightStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val highlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = highlightFillColor
        style = Paint.Style.FILL
    }
    private val annotationStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = annotationColor
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        style = Paint.Style.FILL
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * density
    }

    private val reusablePath = Path()
    private val reusableRect = RectF()

    fun render(snapshot: OverlaySnapshot) {
        this.state = snapshot
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!state.isOverlayActive) return

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Element highlight bounding boxes
        state.highlights.forEach { hl ->
            reusableRect.set(
                hl.bounds.left * w,
                hl.bounds.top * h,
                hl.bounds.right * w,
                hl.bounds.bottom * h
            )
            val radius = 8f * density
            canvas.drawRoundRect(reusableRect, radius, radius, highlightFillPaint)
            canvas.drawRoundRect(reusableRect, radius, radius, highlightStrokePaint)
            drawLabelTag(canvas, hl.label, reusableRect.left, reusableRect.top - 8f * density)
        }

        // 2. Visual annotations (Guide / Teach mode)
        state.annotations.forEach { annotation ->
            when (annotation) {
                is ScreenAnnotation.CircleHighlight -> {
                    val cx = annotation.center.x * w
                    val cy = annotation.center.y * h
                    val r = annotation.radiusNormalized * minOf(w, h)
                    canvas.drawCircle(cx, cy, r, annotationStrokePaint)
                    annotation.label?.let { drawLabelTag(canvas, it, cx - r, cy - r - 8f * density) }
                }
                is ScreenAnnotation.ArrowCallout -> {
                    val x1 = annotation.from.x * w
                    val y1 = annotation.from.y * h
                    val x2 = annotation.to.x * w
                    val y2 = annotation.to.y * h
                    canvas.drawLine(x1, y1, x2, y2, annotationStrokePaint)
                    drawArrowHead(canvas, x1, y1, x2, y2, annotationStrokePaint)
                    annotation.label?.let { drawLabelTag(canvas, it, x1, y1 - 8f * density) }
                }
                is ScreenAnnotation.TextNote -> {
                    drawLabelTag(canvas, annotation.text, annotation.anchor.x * w, annotation.anchor.y * h)
                }
                is ScreenAnnotation.FreehandPath -> {
                    if (annotation.points.size >= 2) {
                        reusablePath.reset()
                        reusablePath.moveTo(annotation.points[0].x * w, annotation.points[0].y * h)
                        for (i in 1 until annotation.points.size) {
                            reusablePath.lineTo(annotation.points[i].x * w, annotation.points[i].y * h)
                        }
                        canvas.drawPath(reusablePath, annotationStrokePaint)
                    }
                }
            }
        }

        // 3. Drag trajectory trail
        state.activeDrag?.let { drag ->
            val sx = drag.start.x * w
            val sy = drag.start.y * h
            val ex = drag.end.x * w
            val ey = drag.end.y * h
            canvas.drawLine(sx, sy, ex, ey, dragPaint)
            canvas.drawCircle(sx, sy, 6f * density, cursorFillPaint)
            drawArrowHead(canvas, sx, sy, ex, ey, highlightStrokePaint)
            drag.label?.let { drawLabelTag(canvas, it, sx, sy - 12f * density) }
        }

        // 4. Tap ripple indicator
        state.activeTap?.let { tap ->
            val tx = tap.point.x * w
            val ty = tap.point.y * h
            val elapsed = (System.currentTimeMillis() - tap.createdAtMs).coerceIn(0L, tap.durationMs)
            val fraction = elapsed.toFloat() / tap.durationMs.toFloat()
            val radius = (10f + 28f * fraction) * density
            ripplePaint.alpha = ((1f - fraction) * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(tx, ty, radius, ripplePaint)
            if (fraction < 1f) {
                postInvalidateOnAnimation()
            }
        }

        // 5. Floating AI cursor
        if (state.cursor.visible) {
            val cx = state.cursor.position.x * w
            val cy = state.cursor.position.y * h
            val size = if (state.cursor.isPressing) 20f * density else 24f * density
            reusablePath.reset()
            reusablePath.moveTo(cx, cy)
            reusablePath.lineTo(cx, cy + size)
            reusablePath.lineTo(cx + size * 0.28f, cy + size * 0.72f)
            reusablePath.lineTo(cx + size * 0.68f, cy + size * 0.72f)
            reusablePath.close()
            canvas.drawPath(reusablePath, cursorFillPaint)
            canvas.drawPath(reusablePath, cursorStrokePaint)
            state.cursor.label?.let { label ->
                drawLabelTag(canvas, label, cx + size * 0.55f, cy + size * 0.92f)
            }
        }
    }

    private fun drawArrowHead(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, paint: Paint) {
        val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val len = 12f * density
        val spread = Math.toRadians(28.0)
        canvas.drawLine(
            x2, y2,
            (x2 - len * cos(angle - spread)).toFloat(),
            (y2 - len * sin(angle - spread)).toFloat(),
            paint
        )
        canvas.drawLine(
            x2, y2,
            (x2 - len * cos(angle + spread)).toFloat(),
            (y2 - len * sin(angle + spread)).toFloat(),
            paint
        )
    }

    private fun drawLabelTag(canvas: Canvas, text: String, x: Float, y: Float) {
        val padH = 8f * density
        val padV = 4f * density
        val textWidth = labelTextPaint.measureText(text)
        val clampedX = x.coerceIn(8f * density, (width - textWidth - padH * 2 - 8f * density).coerceAtLeast(8f * density))
        val top = (y - 18f * density).coerceAtLeast(8f * density)
        reusableRect.set(clampedX, top, clampedX + textWidth + padH * 2, top + 20f * density + padV)
        canvas.drawRoundRect(reusableRect, 6f * density, 6f * density, labelBgPaint)
        canvas.drawText(text, clampedX + padH, top + 15f * density + padV * 0.25f, labelTextPaint)
    }
}
