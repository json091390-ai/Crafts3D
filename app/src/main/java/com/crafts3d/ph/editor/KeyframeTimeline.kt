package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.floor

/**
 * Per-State 60dp timeline. Start and End are editable; the center ruler
 * displays only that inclusive frame range. End controls timeline expansion.
 */
class KeyframeTimeline(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val frameSpacing = 28f * density
    private var startFrame = 0
    private var endFrame = 0
    private var scrollOffset = 0f
    private val ruler = FrameRuler(context)
    private val startInput = frameInput("Start frame")
    private val endInput = frameInput("End frame")

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(3), dp(4), dp(3))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.argb(178, 10, 16, 27))
            cornerRadius = dp(5).toFloat()
            setStroke(dp(1), Color.argb(100, 112, 139, 172))
        }
        clipChildren = false
        clipToPadding = false
        contentDescription = "Keyframe timeline with editable Start and End frames"

        addView(label("Start"), LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        addView(startInput, LayoutParams(dp(42), dp(30)))
        addView(ruler, LayoutParams(dp(28), LayoutParams.MATCH_PARENT).apply {
            marginStart = dp(3)
            marginEnd = dp(3)
        })
        addView(label("End"), LayoutParams(dp(28), LayoutParams.MATCH_PARENT))
        addView(endInput, LayoutParams(dp(42), dp(30)))

        startInput.setText("0")
        endInput.setText("0")
        startInput.addTextChangedListener(frameWatcher { value ->
            startFrame = value.coerceAtLeast(0)
            if (endFrame < startFrame) {
                endFrame = startFrame
                if (endInput.text.toString() != endFrame.toString()) endInput.setText(endFrame.toString())
            }
            updateExpansion()
        })
        endInput.addTextChangedListener(frameWatcher { value ->
            endFrame = value.coerceAtLeast(startFrame)
            if (endInput.text.toString().isNotEmpty() && endInput.text.toString().toIntOrNull() != endFrame) {
                endInput.setText(endFrame.toString())
                endInput.setSelection(endInput.text.length)
            }
            updateExpansion()
        })
        updateExpansion()
    }

    fun refreshRange() = updateExpansion()

    fun dragBy(deltaX: Float) {
        // Dragging left advances toward End; dragging right moves back toward Start.
        val maxOffset = (endFrame - startFrame).coerceAtLeast(0) * frameSpacing
        scrollOffset = (scrollOffset - deltaX).coerceIn(0f, maxOffset)
        ruler.invalidate()
    }

    private fun updateExpansion() {
        val frameCount = (endFrame - startFrame + 1).coerceAtLeast(1)
        val rulerWidth = (frameCount * frameSpacing).toInt().coerceAtLeast(dp(28))
        ruler.layoutParams = ruler.layoutParams?.apply { width = rulerWidth }
            ?: LayoutParams(rulerWidth, LayoutParams.MATCH_PARENT)
        val totalWidth = dp(36 + 42 + 28 + 42 + 14) + rulerWidth
        layoutParams = layoutParams?.apply { width = totalWidth }
            ?: LayoutParams(totalWidth, dp(60))
        scrollOffset = scrollOffset.coerceIn(0f, (endFrame - startFrame).coerceAtLeast(0) * frameSpacing)
        ruler.invalidate()
        requestLayout()
    }

    private fun frameInput(description: String) = EditText(context).apply {
        contentDescription = description
        inputType = InputType.TYPE_CLASS_NUMBER
        setSingleLine(true)
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(235, 241, 250))
        setPadding(0, 0, 0, 0)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.argb(220, 24, 34, 49))
            cornerRadius = dp(4).toFloat()
            setStroke(dp(1), Color.rgb(82, 101, 126))
        }
    }

    private fun frameWatcher(onValue: (Int) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) {
            s?.toString()?.toIntOrNull()?.let(onValue)
        }
    }

    private fun label(value: String) = TextView(context).apply {
        text = value
        textSize = 10f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(175, 190, 211))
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
            var x = -fractional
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
