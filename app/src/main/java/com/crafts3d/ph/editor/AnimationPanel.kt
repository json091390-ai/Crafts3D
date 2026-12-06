package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Part 1 of the Animation System: visual UI only.
 * The state strip and the single shared keyframe timeline are independent
 * components; no playback, keyframe editing, animation data, or render logic.
 */
class AnimationPanel(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    val timelinePanel: TimelinePanel
    val keyframeTimeline: KeyframeTimeline

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = "Animation Panel"
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply {
            setColor(Color.argb(244, 15, 22, 34))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.argb(75, 150, 180, 215))
        }
        elevation = dp(10).toFloat()

        val heading = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "ANIMATION"
                setTextColor(Color.rgb(225, 234, 246))
                textSize = 10f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            addView(TextView(context).apply {
                text = "STATES"
                setTextColor(Color.rgb(125, 145, 170))
                textSize = 8f
            })
        }
        addView(heading, LayoutParams(dp(66), LayoutParams.MATCH_PARENT))

        addView(View(context).apply {
            setBackgroundColor(Color.argb(90, 125, 150, 180))
        }, LayoutParams(dp(1), LayoutParams.MATCH_PARENT).apply {
            marginEnd = dp(8)
        })

        keyframeTimeline = KeyframeTimeline(context).apply {
            visibility = View.GONE
        }
        timelinePanel = TimelinePanel(context) { state ->
            keyframeTimeline.showState(state)
        }
        addView(timelinePanel, LayoutParams(0, dp(70), 1f).apply {
            marginEnd = dp(8)
        })
        addView(keyframeTimeline, LayoutParams(dp(250), dp(70)))
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
