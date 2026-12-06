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
    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(90, 190, 255)
        strokeWidth = dp(2f)
        style = Paint.Style.STROKE
    }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 205, 95)
        style = Paint.Style.FILL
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
        val values = keyframes.map { it.value.x }
        val minValue = (values.minOrNull() ?: 0f).toDouble()
        val maxValue = (values.maxOrNull() ?: 1f).toDouble()
        val range = (maxValue - minValue).coerceAtLeast(1.0)
        val path = Path()
        val samples = 100
        for (i in 0..samples) {
            val frame = minFrame + (maxFrame - minFrame) * i / samples
            val value = AnimationEvaluator.evaluate(track, frame) ?: continue
            val x = left + ((frame - minFrame) / (maxFrame - minFrame)).toFloat() * (right - left)
            val y = bottom - ((value.x - minValue) / range).toFloat() * (bottom - top)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, curvePaint)
        keyframes.forEach { key ->
            val x = left + ((key.frame - minFrame) / (maxFrame - minFrame)).toFloat() * (right - left)
            val y = bottom - ((key.value.x - minValue) / range).toFloat() * (bottom - top)
            canvas.drawCircle(x, y, dp(3.5f), keyPaint)
        }
    }

    private fun dp(value: Float): Float = value * density
}
