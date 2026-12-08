package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Draggable horizontal playback-progress line layered over a State's frame ruler.
 * Pink diamonds are drawn over their matching frame numbers and can be tapped
 * to select the keyframe for the AnimationTools Delete action.
 */
class TimelineProgressIndicator(
    context: Context,
    private val frameSpacing: Float,
    private val onFrameChanged: (Int) -> Unit,
    private val onKeyframeSelected: (Int) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var startFrame = 0
    private var endFrame = 0
    private var currentFrame = 0
    private var keyframes: Set<Int> = emptySet()
    private var selectedKeyframe: Int? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 116, 139, 169)
        strokeWidth = dp(2).toFloat()
        strokeCap = Paint.Cap.ROUND
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(67, 164, 255)
        strokeWidth = dp(3).toFloat()
        strokeCap = Paint.Cap.ROUND
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(232, 242, 255)
        style = Paint.Style.FILL
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 255, 65, 145)
        style = Paint.Style.FILL
    }
    private val selectedMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = dp(1).toFloat()
    }

    private var downX = 0f
    private var downY = 0f
    private var pressedMarker: Int? = null
    private var dragging = false

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Horizontal timeline progress indicator. Drag left or right to change the current frame."
    }

    fun updateTimeline(
        startFrame: Int,
        endFrame: Int,
        currentFrame: Int,
        keyframes: Set<Int>,
        selectedKeyframe: Int?
    ) {
        this.startFrame = startFrame
        this.endFrame = endFrame.coerceAtLeast(startFrame)
        this.currentFrame = currentFrame.coerceIn(this.startFrame, this.endFrame)
        this.keyframes = keyframes.toSet()
        this.selectedKeyframe = selectedKeyframe
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || endFrame < startFrame) return

        val firstX = frameSpacing / 2f
        val lastX = frameX(endFrame).coerceAtMost((width - firstX).coerceAtLeast(firstX))
        val trackY = height * 0.48f
        val progressX = frameX(currentFrame).coerceIn(firstX, lastX)

        canvas.drawLine(firstX, trackY, lastX, trackY, trackPaint)
        canvas.drawLine(firstX, trackY, progressX, trackY, progressPaint)
        canvas.drawCircle(progressX, trackY, dp(4).toFloat(), thumbPaint)

        // Draw each diamond after the ruler labels so it visibly sits on top
        // of the exact matching frame number, like a pink sticker overlay.
        val markerY = markerCenterY()
        keyframes.forEach { frame ->
            if (frame !in startFrame..endFrame) return@forEach
            val x = frameX(frame)
            if (x < 0f || x > width) return@forEach
            val half = dp(5).toFloat()
            canvas.save()
            canvas.rotate(45f, x, markerY)
            canvas.drawRect(x - half, markerY - half, x + half, markerY + half, markerPaint)
            if (frame == selectedKeyframe) {
                canvas.drawRect(x - half, markerY - half, x + half, markerY + half, selectedMarkerPaint)
            }
            canvas.restore()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val marker = markerAt(event.x, event.y)
                val nearProgress = abs(event.y - height * 0.48f) <= dp(12)
                if (marker == null && !nearProgress) return false
                downX = event.x
                downY = event.y
                pressedMarker = marker
                dragging = false
                isPressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) {
                    dragging = true
                    pressedMarker = null
                    onFrameChanged(frameAt(event.x))
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val marker = pressedMarker
                if (dragging) {
                    onFrameChanged(frameAt(event.x))
                } else if (marker != null) {
                    onFrameChanged(marker)
                    onKeyframeSelected(marker)
                } else {
                    onFrameChanged(frameAt(event.x))
                }
                isPressed = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                pressedMarker = null
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun markerAt(x: Float, y: Float): Int? {
        if (abs(y - markerCenterY()) > dp(10)) return null
        return keyframes
            .filter { it in startFrame..endFrame }
            .minByOrNull { abs(frameX(it) - x) }
            ?.takeIf { abs(frameX(it) - x) <= dp(11) }
    }

    private fun markerCenterY(): Float = height - dp(11).toFloat()

    private fun frameX(frame: Int): Float =
        frameSpacing / 2f + (frame - startFrame).coerceAtLeast(0) * frameSpacing

    private fun frameAt(x: Float): Int {
        val raw = ((x - frameSpacing / 2f) / frameSpacing).roundToInt()
        return (startFrame + raw).coerceIn(startFrame, endFrame)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
