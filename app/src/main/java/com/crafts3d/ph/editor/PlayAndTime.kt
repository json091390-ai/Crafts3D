package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout

/** Compact playback controls followed immediately by the horizontally scrolling State sequence. */
class PlayAndTime(context: Context) : LinearLayout(context) {
    val timelinePanel = TimelinePanel(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        addView(
            PlaybackControls(context),
            LayoutParams(dp(35) * 6 + dp(5), LayoutParams.MATCH_PARENT)
        )
        addView(
            timelinePanel,
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
