package com.crafts3d.ph.editor

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.abs

/**
 * Horizontally ordered State items. Each State owns its own optional timeline;
 * State A's badge is the fixed anchor; resizing its timeline changes its item width,\n * naturally shifting later States while preserving each State's frame values.\n * + State always follows the last item instead of being pinned to the far edge.
 */
class TimelinePanel(context: Context) : HorizontalScrollView(context) {
    private var stateCount = 0
    private var activeTimeline: KeyframeTimeline? = null
    private val stateContainer = LinearLayout(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        clipChildren = false
        clipToPadding = false
        setBackgroundColor(Color.TRANSPARENT)

        stateContainer.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        addView(stateContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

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
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)
            ).apply { marginStart = dp(4) }
            setOnClickListener { addStateBadge() }
        }
        stateContainer.addView(addStateButton)
    }

    /** Opens a numeric editor for the active State's Start or End frame. */
    fun promptFrameEdit(editStart: Boolean) {
        val timeline = activeTimeline
        if (timeline == null) {
            Toast.makeText(context, "Add or select a State first.", Toast.LENGTH_SHORT).show()
            return
        }

        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(
                if (editStart) timeline.getStartFrame().toString()
                else timeline.getEndFrame().toString()
            )
            selectAll()
        }
        AlertDialog.Builder(context)
            .setTitle(if (editStart) "Start Frame" else "End Frame")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val value = input.text.toString().toIntOrNull()
                if (value == null) {
                    Toast.makeText(context, "Enter a valid frame number.", Toast.LENGTH_SHORT).show()
                } else if (editStart) {
                    timeline.setStartFrame(value)
                } else {
                    timeline.setEndFrame(value)
                }
            }
            .show()
    }

    private fun addStateBadge() {
        val label = stateLabel(stateCount++)
        val item = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(60)
            ).apply { marginEnd = dp(4) }
        }

        val timeline = KeyframeTimeline(context).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(60)
            ).apply { marginStart = dp(4) }
        }

        val badge = AppCompatTextView(context).apply {
            text = label
            contentDescription = "State $label. Tap to toggle its keyframe timeline; hold and drag to scroll its frames."
            textSize = 14f
            setTextColor(Color.rgb(215, 224, 238))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = circleOutlineBackground()
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener {
                activeTimeline = timeline
                timeline.visibility = if (timeline.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                if (timeline.visibility == View.VISIBLE) {
                    timeline.refreshRange()
                    item.requestLayout()
                    post { smoothScrollTo(item.left.coerceAtLeast(0), 0) }
                } else {
                    item.requestLayout()
                }
            }
        }

        item.addView(badge)
        item.addView(timeline)
        installPressDrag(badge, timeline)
        val addButton = stateContainer.getChildAt(stateContainer.childCount - 1)
        stateContainer.addView(item, stateContainer.indexOfChild(addButton))
        activeTimeline = timeline
        stateContainer.requestLayout()
    }

    private fun installPressDrag(badge: View, timeline: KeyframeTimeline) {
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
                    if (dragging && timeline.visibility == View.VISIBLE) {
                        activeTimeline = timeline
                        timeline.dragBy(x - lastX)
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
