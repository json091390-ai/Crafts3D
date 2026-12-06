package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A compact visual timeline owned by one State.
 * Keyframe editing and playback are intentionally out of scope for this UI part.
 */
class KeyframeTimeline(
    context: Context,
    val state: String,
    initialWidthPx: Int
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = "Keyframe Timeline for State $state"
        setPadding(dp(8), dp(6), dp(8), dp(6))
        background = GradientDrawable().apply {
            setColor(Color.argb(95, 25, 38, 58))
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), Color.argb(55, 155, 185, 220))
        }

        addView(TextView(context).apply {
            text = state
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(175, 195, 220))
            gravity = Gravity.CENTER
            contentDescription = "Timeline State $state"
        }, LayoutParams(dp(24), LayoutParams.MATCH_PARENT))

        addView(TextView(context).apply {
            text = "—  1     24     48     72     96  —"
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(Color.rgb(135, 165, 200))
            gravity = Gravity.CENTER
            maxLines = 1
        }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    fun setTimelineWidthPx(widthPx: Int) {
        val params = layoutParams ?: LayoutParams(widthPx, LayoutParams.MATCH_PARENT)
        params.width = widthPx
        layoutParams = params
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
