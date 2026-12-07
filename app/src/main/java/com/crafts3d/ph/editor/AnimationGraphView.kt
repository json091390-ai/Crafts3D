package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.MotionEvent
import kotlin.math.abs
import com.crafts3d.ph.animation.AnimationChannel
import com.crafts3d.ph.animation.AnimationEvaluator
import com.crafts3d.ph.animation.AnimationKeyframe
import com.crafts3d.ph.animation.AnimationTrack

/** Lightweight native curve preview backed by the shared animation evaluator. */
class AnimationGraphView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(65, 150, 175, 205)
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
    }
    private val axisPaints = listOf(
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(90, 190, 255)
            strokeWidth = dp(2f)
            style = Paint.Style.STROKE
        },
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(110, 220, 150)
            strokeWidth = dp(2f)
            style = Paint.Style.STROKE
        },
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(245, 165, 95)
            strokeWidth = dp(2f)
            style = Paint.Style.STROKE
        }
    )
    private val keyPaints = listOf(
        Color.rgb(90, 190, 255),
        Color.rgb(110, 220, 150),
        Color.rgb(245, 165, 95)
    ).map { color ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(190, 205, 225)
        textSize = dp(9f)
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 220, 125)
        strokeWidth = dp(1.5f)
        style = Paint.Style.STROKE
    }
    private var selectedFrame: Int? = null
    private var keyframes: List<AnimationKeyframe> = emptyList()
    private var channel: AnimationChannel = AnimationChannel.POSITION
    var onFrameSelected: ((Int) -> Unit)? = null

    init {
        isClickable = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP && keyframes.isNotEmpty()) {
            val left = dp(24f)
            val right = width - dp(10f)
            if (right > left && event.x in left..right) {
                val minFrame = keyframes.first().frame
                val maxFrame = keyframes.last().frame
                val progress = ((event.x - left) / (right - left)).coerceIn(0f, 1f)
                val targetFrame = (minFrame + (maxFrame - minFrame) * progress).toInt()
                keyframes.minByOrNull { abs(it.frame - targetFrame) }
                    ?.let { onFrameSelected?.invoke(it.frame) }
            }
            performClick()
            return true
        }
        return event.actionMasked == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun setCurve(keyframes: List<AnimationKeyframe>, channel: AnimationChannel) {
        this.keyframes = keyframes.sortedBy { it.frame }
        this.channel = channel
        if (this.keyframes.none { it.frame == selectedFrame }) selectedFrame = null
        invalidate()
    }

    fun setSelectedFrame(frame: Int?) {
        selectedFrame = frame
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = dp(24f)
        val right = width - dp(10f)
        val top = dp(14f)
        val bottom = height - dp(18f)
        if (right <= left || bottom <= top) return
        canvas.drawText("GRAPH · $channel", left, dp(10f), labelPaint)
        if (keyframes.isEmpty()) {
            canvas.drawText("Add keyframes to preview the animation curve", left, (top + bottom) / 2f, labelPaint)
            return
        }

        val track = AnimationTrack("graph-preview", channel, keyframes)
        val minFrame = keyframes.first().frame.toDouble()
        val maxFrame = keyframes.last().frame.toDouble().coerceAtLeast(minFrame + 1.0)
        val components: List<(com.crafts3d.ph.scene.Vector3) -> Float> = listOf(
            { it.x }, { it.y }, { it.z }
        )
        val axisLabels = listOf("X", "Y", "Z")
        val laneHeight = (bottom - top) / 3f
        val minFrameInt = keyframes.first().frame
        val maxFrameInt = keyframes.last().frame
        // Include both evenly spaced samples and exact keyframe positions. The
        // resulting bounds include easing overshoot, not just authored key values.
        val sampleFrames = ((0..100).map { index ->
            minFrame + (maxFrame - minFrame) * index / 100.0
        } + keyframes.map { it.frame.toDouble() }).distinct().sorted()
        val samples = sampleFrames.mapNotNull { frame ->
            AnimationEvaluator.evaluate(track, frame)?.let { frame to it }
        }

        selectedFrame?.takeIf { it in minFrameInt..maxFrameInt }?.let { frame ->
            val x = left + ((frame - minFrame) / (maxFrame - minFrame)).toFloat() * (right - left)
            canvas.drawLine(x, top, x, bottom, selectionPaint)
        }

        components.forEachIndexed { axis, component ->
            val laneTop = top + laneHeight * axis
            val laneBottom = laneTop + laneHeight
            val laneInset = dp(5f)
            val plotTop = laneTop + laneInset
            val plotBottom = laneBottom - laneInset
            val (minValue, maxValue) = AnimationGraphScale.bounds(samples.map { component(it.second) })

            for (i in 0..2) {
                val y = plotTop + (plotBottom - plotTop) * i / 2f
                canvas.drawLine(left, y, right, y, gridPaint)
            }
            canvas.drawText(axisLabels[axis], dp(3f), laneTop + dp(10f), axisPaints[axis])

            val path = Path()
            samples.forEachIndexed { index, sample ->
                val (frame, value) = sample
                val x = left + ((frame - minFrame) / (maxFrame - minFrame)).toFloat() * (right - left)
                val normalized = AnimationGraphScale.normalize(component(value), minValue, maxValue)
                val y = plotBottom - normalized * (plotBottom - plotTop)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, axisPaints[axis])

            keyframes.forEach { key ->
                val x = left + ((key.frame - minFrame) / (maxFrame - minFrame)).toFloat() * (right - left)
                val normalized = AnimationGraphScale.normalize(component(key.value), minValue, maxValue)
                val y = plotBottom - normalized * (plotBottom - plotTop)
                canvas.drawCircle(x, y, dp(3f), keyPaints[axis])
                if (key.frame == selectedFrame) {
                    canvas.drawCircle(x, y, dp(6f), selectionPaint)
                }
            }
        }
    }

    private fun dp(value: Float): Float = value * density
}
