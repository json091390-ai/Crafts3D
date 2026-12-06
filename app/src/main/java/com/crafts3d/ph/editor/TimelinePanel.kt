package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Horizontal state strip. Every State owns a compact KeyframeTimeline.
 *
 * A State letter is also the right-edge resize handle for the timeline
 * immediately before it: B resizes A, C resizes B, and so on.
 */
class TimelinePanel(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val statesRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val stateNames = mutableListOf<String>()
    private val timelinesByState = linkedMapOf<String, KeyframeTimeline>()
    private val expandedStates = mutableSetOf<String>()

    private val minTimelineWidth = dp(116)
    private val maxTimelineWidth = dp(480)
    private val defaultTimelineWidth = dp(170)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = "Timeline Panel"
        setPadding(dp(8), dp(4), dp(8), dp(4))
        background = panelBackground()

        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(statesRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addStateButton()
    }

    fun stateCount(): Int = stateNames.size

    fun isStateTimelineVisible(state: String): Boolean =
        timelinesByState[state]?.visibility == View.VISIBLE

    fun timelineForState(state: String): KeyframeTimeline? = timelinesByState[state]

    /** Public for deterministic regression coverage; gesture input calls this same path. */
    fun resizeTimelineBefore(handleState: String, deltaPx: Int): Int {
        val handleIndex = stateNames.indexOf(handleState)
        if (handleIndex <= 0) return timelinesByState[handleState]?.layoutParams?.width ?: 0

        val precedingState = stateNames[handleIndex - 1]
        val timeline = timelinesByState[precedingState] ?: return 0
        val currentWidth = timeline.layoutParams?.width ?: defaultTimelineWidth
        val newWidth = (currentWidth + deltaPx).coerceIn(minTimelineWidth, maxTimelineWidth)
        timeline.setTimelineWidthPx(newWidth)
        return newWidth
    }

    private fun addStateButton() {
        val button = TextView(context).apply {
            text = "+ State"
            textSize = 11f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(220, 232, 248))
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            background = pillBackground(Color.argb(75, 95, 145, 205))
            contentDescription = "Add State"
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val name = alphabeticName(stateNames.size)
                stateNames.add(name)

                val stateItem = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    contentDescription = "State item $name"
                }
                val timeline = KeyframeTimeline(context, name, defaultTimelineWidth).apply {
                    visibility = View.GONE
                }
                timelinesByState[name] = timeline
                stateItem.addView(timeline, LayoutParams(defaultTimelineWidth, LayoutParams.MATCH_PARENT).apply {
                    marginEnd = dp(3)
                })

                val stateView = TextView(context).apply {
                    text = name
                    textSize = 12f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(Color.rgb(220, 232, 248))
                    minWidth = dp(36)
                    setPadding(dp(8), 0, dp(8), 0)
                    contentDescription = "State $name"
                    isClickable = true
                    isFocusable = true
                    tag = name

                    setOnClickListener { toggleState(name) }

                    // The letter is the resize handle for the preceding State's panel.
                    setOnLongClickListener {
                        if (stateNames.indexOf(name) <= 0) {
                            false
                        } else {
                            dragging = true
                            true
                        }
                    }
                    var lastRawX = 0f
                    setOnTouchListener { _, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                lastRawX = event.rawX
                                false
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (dragging) {
                                    val delta = (event.rawX - lastRawX).roundToInt()
                                    if (delta != 0) {
                                        resizeTimelineBefore(name, delta)
                                        lastRawX = event.rawX
                                    }
                                    true
                                } else {
                                    false
                                }
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                val consumed = dragging
                                dragging = false
                                consumed
                            }
                            else -> dragging
                        }
                    }
                }
                stateItem.addView(stateView, LayoutParams(dp(36), dp(34)))
                statesRow.addView(stateItem, LayoutParams(LayoutParams.WRAP_CONTENT, dp(38)).apply {
                    marginEnd = dp(5)
                })
                refreshStateStyles()
                (statesRow.parent as? HorizontalScrollView)?.post {
                    (statesRow.parent as? HorizontalScrollView)?.fullScroll(HorizontalScrollView.FOCUS_RIGHT)
                }
            }
        }
        addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)).apply {
            marginStart = dp(6)
        })
    }

    private var dragging = false

    private fun toggleState(state: String) {
        val timeline = timelinesByState[state] ?: return
        val shouldOpen = timeline.visibility != View.VISIBLE
        timeline.visibility = if (shouldOpen) View.VISIBLE else View.GONE
        if (shouldOpen) expandedStates.add(state) else expandedStates.remove(state)
        refreshStateStyles()
    }

    private fun refreshStateStyles() {
        for (index in 0 until statesRow.childCount) {
            val item = statesRow.getChildAt(index) as? LinearLayout ?: continue
            val stateView = item.getChildAt(item.childCount - 1) as? TextView ?: continue
            val state = stateView.tag as? String ?: continue
            val active = state in expandedStates
            stateView.background = pillBackground(
                if (active) Color.argb(190, 45, 125, 220) else Color.argb(65, 100, 130, 170)
            )
            stateView.setTextColor(if (active) Color.WHITE else Color.rgb(205, 220, 240))
        }
    }

    private fun alphabeticName(index: Int): String {
        var value = index + 1
        val result = StringBuilder()
        while (value > 0) {
            value--
            result.insert(0, ('A'.code + value % 26).toChar())
            value /= 26
        }
        return result.toString()
    }

    private fun panelBackground() = GradientDrawable().apply {
        setColor(Color.argb(115, 35, 48, 68))
        cornerRadius = dp(8).toFloat()
        setStroke(dp(1), Color.argb(55, 155, 185, 220))
    }

    private fun pillBackground(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(6).toFloat()
        setStroke(dp(1), Color.argb(65, 175, 200, 230))
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
