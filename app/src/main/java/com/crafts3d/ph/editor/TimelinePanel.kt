package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView

/**
 * Left-side state controls for the timeline.
 * Tapping "+ State" adds the next alphabetic state badge (A, B, C, ...).
 * Timeline tracks and keyframes are intentionally not part of this component yet.
 */
class TimelinePanel(context: Context) : LinearLayout(context) {

    private var stateCount = 0
    private val stateContainer = LinearLayout(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        stateContainer.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        addView(
            stateContainer,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        )

        val addStateButton = AppCompatTextView(context).apply {
            text = "+ State"
            contentDescription = "Add state"
            textSize = 14f
            setTextColor(Color.rgb(215, 224, 238))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(10), 0, dp(10), 0)
            background = roundedOutlineBackground()
            minWidth = dp(76)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(44))
            setOnClickListener {
                addStateBadge()
            }
        }
        addView(addStateButton)
    }

    private fun addStateBadge() {
        val label = stateLabel(stateCount)
        stateCount += 1

        val badge = AppCompatTextView(context).apply {
            text = label
            contentDescription = "State $label"
            textSize = 14f
            setTextColor(Color.rgb(215, 224, 238))
            gravity = Gravity.CENTER
            isClickable = false
            isFocusable = false
            background = circleOutlineBackground()
            layoutParams = LayoutParams(dp(32), dp(32)).apply {
                marginEnd = dp(8)
            }
        }
        stateContainer.addView(badge)
    }

    private fun stateLabel(index: Int): String {
        var value = index + 1
        val result = StringBuilder()
        while (value > 0) {
            value -= 1
            result.insert(0, ('A'.code + value % 26).toChar())
            value /= 26
        }
        return result.toString()
    }

    private fun circleOutlineBackground() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.TRANSPARENT)
        setStroke(dp(1), Color.rgb(112, 132, 158))
    }

    private fun roundedOutlineBackground() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(6).toFloat()
        setColor(Color.TRANSPARENT)
        setStroke(dp(1), Color.rgb(82, 101, 126))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
