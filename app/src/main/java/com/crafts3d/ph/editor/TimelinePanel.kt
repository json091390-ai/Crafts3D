package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.abs

/**
 * State badges and the fixed-size + State control.
 * Tap a badge to toggle the ruler; hold and drag it to scroll the open ruler.
 */
class TimelinePanel(
    context: Context,
    private val onTimelineToggle: (View, View) -> Unit,
    private val onTimelineDrag: (Float) -> Unit
) : LinearLayout(context) {

    private var stateCount = 0
    private val stateContainer = LinearLayout(context)
    private lateinit var addStateButton: AppCompatTextView
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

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
        addView(stateContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

        // This flexible gap gives the full-height ruler room while keeping + State fixed.
        addView(View(context), LayoutParams(0, 1, 1f))

        addStateButton = AppCompatTextView(context).apply {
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
            setOnClickListener { addStateBadge() }
        }
        addView(addStateButton)
    }

    private fun addStateBadge() {
        val label = stateLabel(stateCount)
        stateCount += 1
        val badge = AppCompatTextView(context).apply {
            text = label
            contentDescription = "State $label. Tap to toggle keyframe timeline; hold and drag to scroll."
            textSize = 14f
            setTextColor(Color.rgb(215, 224, 238))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = circleOutlineBackground()
            layoutParams = LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(8) }
            setOnClickListener { onTimelineToggle(this, addStateButton) }
        }
        installPressDrag(badge)
        stateContainer.addView(badge)
    }

    private fun installPressDrag(badge: View) {
        var downX = 0f
        var lastX = 0f
        var dragging = false
        badge.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    lastX = event.rawX
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val x = event.rawX
                    if (!dragging && abs(x - downX) > touchSlop) dragging = true
                    if (dragging) {
                        onTimelineDrag(x - lastX)
                        lastX = x
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) badge.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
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
