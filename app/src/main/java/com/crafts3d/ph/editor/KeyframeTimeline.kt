package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import kotlin.math.floor

/**
 * Per-State 60dp frame ruler. The right-edge grip resizes the visible timeline
 * without changing its Start/End frame values.
 */
class KeyframeTimeline(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val frameSpacing = 28f * density
    private var startFrame = 0
    private var endFrame = 0
    private var scrollOffset = 0f
    private var resizedWidth: Int? = null
    private val ruler = FrameRuler(context)
    private val resizeHandle = View(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(3), dp(4), dp(3))
        background = GradientDrawable().apply {
            setColor(Color.argb(178, 10, 16, 27))
            cornerRadius = dp(5).toFloat()
            setStroke(dp(1), Color.argb(100, 112, 139, 172))
        }
        clipChildren = true
        clipToPadding = true
        contentDescription = "Keyframe frame ruler. Drag the right edge to resize."

        addView(ruler, LayoutParams(dp(28), LayoutParams.MATCH_PARENT))
        resizeHandle.background = GradientDrawable().apply {
            setColor(Color.argb(90, 132, 158, 190))
            cornerRadius = dp(3).toFloat()
        }
        resizeHandle.contentDescription = "Resize timeline"
        addView(resizeHandle, LayoutParams(dp(8), dp(24)))
        installResizeGesture()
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

    fun dragBy(deltaX: Float) {
        // Dragging left advances toward End; dragging right moves back toward Start.
        val maxOffset = (endFrame - startFrame).coerceAtLeast(0) * frameSpacing
        scrollOffset = (scrollOffset - deltaX).coerceIn(0f, maxOffset)
        ruler.invalidate()
    }

    private fun installResizeGesture() {
        var lastRawX = 0f
        resizeHandle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = event.rawX
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = (event.rawX - lastRawX).toInt()
                    if (delta != 0) {
                        resizeBy(delta)
                        lastRawX = event.rawX
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private fun resizeBy(deltaPx: Int) {
        val current = resizedWidth ?: width.takeIf { it > 0 } ?: naturalWidth()
        resizedWidth = (current + deltaPx).coerceAtLeast(dp(48))
        updateExpansion()
    }

    private fun naturalWidth(): Int {
        val frameCount = (endFrame - startFrame + 1).coerceAtLeast(1)
        return (frameCount * frameSpacing).toInt().coerceAtLeast(dp(28)) + dp(16)
    }

    private fun updateExpansion() {
        val totalWidth = (resizedWidth ?: naturalWidth()).coerceAtLeast(dp(48))
        val rulerWidth = (totalWidth - dp(24)).coerceAtLeast(dp(20))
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
