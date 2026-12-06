package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Horizontal state strip. Each tap on + State appends the next alphabetic
 * label; selecting a label asks the single shared KeyframeTimeline to display it.
 */
class TimelinePanel(
    context: Context,
    private val onStateSelected: (String) -> Unit
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val statesRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val stateNames = mutableListOf<String>()
    private var selectedState: String? = null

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

    fun selectState(state: String) {
        if (state !in stateNames) return
        selectedState = state
        refreshStateStyles()
        onStateSelected(state)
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
                    setOnClickListener { selectState(name) }
                    tag = name
                }
                statesRow.addView(stateView, LayoutParams(dp(36), dp(34)).apply {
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

    private fun refreshStateStyles() {
        for (index in 0 until statesRow.childCount) {
            val child = statesRow.getChildAt(index) as? TextView ?: continue
            val active = child.tag == selectedState
            child.background = pillBackground(
                if (active) Color.argb(190, 45, 125, 220) else Color.argb(65, 100, 130, 170)
            )
            child.setTextColor(if (active) Color.WHITE else Color.rgb(205, 220, 240))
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
