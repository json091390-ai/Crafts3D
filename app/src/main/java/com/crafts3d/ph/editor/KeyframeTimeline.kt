package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import kotlin.math.floor

/**
 * Per-State 60dp frame ruler. Its width is controlled by the owning State
 * letter's hold-and-drag gesture in TimelinePanel.
 */
class KeyframeTimeline(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val frameSpacing = 28f * density
    private var startFrame = 0
    private var endFrame = 0
    private var scrollOffset = 0f
    private var resizedWidth: Int? = null
    private val ruler = FrameRuler(context)

    init {
        orientation = HORIZONTAL
        setPadding(dp(4), dp(3), dp(4), dp(3))
        background = GradientDrawable().apply {
            setColor(Color.argb(178, 10, 16, 27))
            cornerRadius = dp(5).toFloat()
            setStroke(dp(1), Color.argb(100, 112, 139, 172))
        }
        clipChildren = true
        clipToPadding = true
        contentDescription = "Keyframe frame ruler. Resize by holding and dragging its State letter."

        addView(ruler, LayoutParams(dp(28), LayoutParams.MATCH_PARENT))
        updateExpansion()
    }

    fun getStartFrame(): Int = startFrame

    fun getEndFrame(): Int = endFrame

    fun setStartFrame(value: Int) {
        startFrame = value.coerceAtLeast(0)
        if (endFrame < startFrame) endFrame = startFrame
        scrollOffset = 0f
        resizedWidth = null
        updateExpansion()
    }

    fun setEndFrame(value: Int) {
        endFrame = value.coerceAtLeast(startFrame)
        scrollOffset = scrollOffset.coerceIn(
            0f,
            (endFrame - startFrame).coerceAtLeast(0) * frameSpacing
        )
        resizedWidth = null
        updateExpansion()
    }

    fun refreshRange() = updateExpansion()

    /** Called only by the corresponding State letter's hold-and-drag gesture. */
    fun resizeByFromState(deltaPx: Int) {
        if (deltaPx == 0) return
        val current = resizedWidth ?: width.takeIf { it > 0 } ?: naturalWidth()
        resizedWidth = (current + deltaPx).coerceAtLeast(dp(48))
        updateExpansion()
    }

    private fun naturalWidth(): Int {
        val frameCount = (endFrame - startFrame + 1).coerceAtLeast(1)
        return (frameCount * frameSpacing).toInt().coerceAtLeast(dp(28)) + dp(8)
    }

    private fun updateExpansion() {
        val totalWidth = (resizedWidth ?: naturalWidth()).coerceAtLeast(dp(48))
        val rulerWidth = (totalWidth - dp(8)).coerceAtLeast(dp(20))
        ruler.layoutParams = ruler.layoutParams?.apply { width = rulerWidth }
            ?: LayoutParams(rulerWidth, LayoutParams.MATCH_PARENT)
        layoutParams = layoutParams?.apply {
            width = totalWidth
            height = dp(60)
        } ?: LayoutParams(totalWidth, dp(60))
        scrollOffset = scrollOffset.coerceIn(
            0f,
            (endFrame - startFrame).coerceAtLeast(0) * frameSpacing
        )
        ruler.invalidate()
        requestLayout()
    }

    private inner class FrameRuler(context: Context) : View(context) {
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(132, 158, 190)
            strokeWidth = 1.2f * density
        }
        private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(225, 233, 245)
            textSize = 11f * density
            textAlign = Paint.Align.CENTER
        }
        private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(100, 112, 139, 172)
            strokeWidth = density
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val tickTop = dp(5).toFloat()
            val labelY = height - dp(7).toFloat()
            canvas.drawLine(0f, tickTop, width.toFloat(), tickTop, guidePaint)
            val first = startFrame + floor(scrollOffset / frameSpacing).toInt()
            val fractional = scrollOffset % frameSpacing
            var x = frameSpacing / 2f - fractional
            var frame = first
            while (x <= width && frame <= endFrame) {
                if (x >= 0f) {
                    canvas.drawLine(x, tickTop, x, dp(17).toFloat(), tickPaint)
                    canvas.drawText(frame.toString(), x, labelY, numberPaint)
                }
                x += frameSpacing
                frame += 1
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
