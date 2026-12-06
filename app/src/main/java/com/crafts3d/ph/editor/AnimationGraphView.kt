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
                val minValue = keyframes.minOf { minOf(it.value.x, it.value.y, it.value.z) }
                val maxValue = keyframes.maxOf { maxOf(it.value.x, it.value.y, it.value.z) }
                val valueRange = (maxValue - minValue).coerceAtLeast(1f)
                val top = dp(14f)
                val bottom = height - dp(18f)
                val nearestDot = keyframes.minByOrNull { key ->
                    val x = left + ((key.frame - minFrame).toFloat() /
                        (maxFrame - minFrame).coerceAtLeast(1)) * (right - left)
                    val ys = listOf(key.value.x, key.value.y, key.value.z).map { value ->
                        bottom - ((value - minValue) / valueRange) * (bottom - top)
                    }
                    ys.minOf { y ->
                        val dx = event.x - x
                        val dy = event.y - y
                        dx * dx + dy * dy
                    }
                }
                val nearestDistance = nearestDot?.let { key ->
                    val x = left + ((key.frame - minFrame).toFloat() /
                        (maxFrame - minFrame).coerceAtLeast(1)) * (right - left)
                    val ys = listOf(key.value.x, key.value.y, key.value.z).map { value ->
                        bottom - ((value - minValue) / valueRange) * (bottom - top)
                    }
                    ys.minOf { y ->
                        val dx = event.x - x
                        val dy = event.y - y
                        dx * dx + dy * dy
                    }
                } ?: Float.MAX_VALUE
                val selected = if (nearestDistance <= dp(28f) * dp(28f)) {
                    nearestDot
                } else {
                    val progress = ((event.x - left) / (right - left)).coerceIn(0f, 1f)
                    val target = (minFrame + (maxFrame - minFrame) * progress).toInt()
                    keyframes.minByOrNull { abs(it.frame - target) }
                }
                selected?.let { onFrameSelected?.invoke(it.frame) }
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
        for (i in 0..4) {
            val y = top + (bottom - top) * i / 4f
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        for (i in 0..6) {
            val x = left + (right - left) * i / 6f
            canvas.drawLine(x, top, x, bottom, gridPaint)
        }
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
        val allValues = keyframes.flatMap { key ->
            listOf(key.value.x, key.value.y, key.value.z)
        }
        val minValue = (allValues.minOrNull() ?: 0f).toDouble()
        val maxValue = (allValues.maxOrNull() ?: 1f).toDouble()
        val range = (maxValue - minValue).coerceAtLeast(1.0)
        selectedFrame?.takeIf { it in keyframes.first().frame..keyframes.last().frame }?.let { frame ->
            val x = left + ((frame - minFrame) / (maxFrame - minFrame)).toFloat() * (right - left)
            canvas.drawLine(x, top, x, bottom, selectionPaint)
        }
        val samples = 100
        components.forEachIndexed { axis, component ->
            val path = Path()
            for (i in 0..samples) {
                val frame = minFrame + (maxFrame - minFrame) * i / samples
                val value = AnimationEvaluator.evaluate(track, frame) ?: continue
                val x = left + ((frame - minFrame) / (maxFrame - minFrame)).toFloat() * (right - left)
                val y = bottom - ((component(value) - minValue) / range).toFloat() * (bottom - top)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, axisPaints[axis])
            keyframes.forEach { key ->
                val x = left + ((key.frame - minFrame) / (maxFrame - minFrame)).toFloat() * (right - left)
                val y = bottom - ((component(key.value) - minValue) / range).toFloat() * (bottom - top)
                canvas.drawCircle(x, y, dp(3f), keyPaints[axis])
                if (key.frame == selectedFrame) {
                    canvas.drawCircle(x, y, dp(6f), selectionPaint)
                }
            }
        }
        val legendY = height - dp(4f)
        canvas.drawText("X", left, legendY, axisPaints[0])
        canvas.drawText("Y", left + dp(18f), legendY, axisPaints[1])
        canvas.drawText("Z", left + dp(36f), legendY, axisPaints[2])
    }

    private fun dp(value: Float): Float = value * density
}
