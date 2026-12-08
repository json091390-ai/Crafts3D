package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.floor
import kotlin.math.max

/**
 * Full-height horizontal keyframe ruler. Dragging the state badge left advances
 * the visible frame numbers; dragging right moves back through the sequence.
 */
class KeyframeTimeline(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val spacing = 48f * density
    private var scrollOffset = 0f

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(178, 10, 16, 27)
        style = Paint.Style.FILL
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(132, 158, 190)
        strokeWidth = 1.5f * density
    }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(225, 233, 245)
        textSize = 13f * density
        textAlign = Paint.Align.CENTER
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(100, 112, 139, 172)
        strokeWidth = density
    }

    init {
        contentDescription = "Keyframe timeline ruler"
        isClickable = false
        isFocusable = false
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    fun dragBy(deltaX: Float) {
        // Finger moving left advances the ruler to higher frame numbers.
        scrollOffset = max(0f, scrollOffset - deltaX)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)

        val firstIndex = floor(scrollOffset / spacing).toInt()
        val fractional = scrollOffset % spacing
        val startX = -fractional
        val topTickHeight = 28f * density
        val labelY = (height * 0.5f).coerceAtLeast(48f * density)

        canvas.drawLine(0f, topTickHeight, width.toFloat(), topTickHeight, guidePaint)

        var x = startX
        var index = firstIndex
        while (x <= width + spacing) {
            if (x >= -spacing) {
                canvas.drawLine(x, 0f, x, topTickHeight, tickPaint)
                canvas.drawText((index + 1).toString(), x, labelY, numberPaint)
            }
            x += spacing
            index += 1
        }
    }
}
