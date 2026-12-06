package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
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
    private var keyframes: List<AnimationKeyframe> = emptyList()
    private var channel: AnimationChannel = AnimationChannel.POSITION

    fun setCurve(keyframes: List<AnimationKeyframe>, channel: AnimationChannel) {
        this.keyframes = keyframes.sortedBy { it.frame }
        this.channel = channel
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
            }
        }
        val legendY = height - dp(4f)
        canvas.drawText("X", left, legendY, axisPaints[0])
        canvas.drawText("Y", left + dp(18f), legendY, axisPaints[1])
        canvas.drawText("Z", left + dp(36f), legendY, axisPaints[2])
    }

    private fun dp(value: Float): Float = value * density
}
