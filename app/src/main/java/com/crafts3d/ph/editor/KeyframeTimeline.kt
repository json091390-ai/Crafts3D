package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One shared visual timeline panel. It changes its displayed State label
 * when a different state is selected; it does not own per-state panel instances.
 * Keyframe editing and playback are intentionally out of scope for this UI part.
 */
class KeyframeTimeline(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val stateLabel = TextView(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = "Keyframe Timeline"
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = GradientDrawable().apply {
            setColor(Color.argb(95, 25, 38, 58))
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), Color.argb(55, 155, 185, 220))
        }
        stateLabel.apply {
            text = "SELECT A STATE"
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(175, 195, 220))
        }
        addView(stateLabel, LayoutParams(dp(94), LayoutParams.WRAP_CONTENT))
        addView(TextView(context).apply {
            text = "—  1     24     48     72     96  —"
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(Color.rgb(135, 165, 200))
            gravity = Gravity.CENTER
        }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    fun showState(state: String) {
        stateLabel.text = "STATE $state"
        contentDescription = "Keyframe Timeline for State $state"
        visibility = VISIBLE
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
