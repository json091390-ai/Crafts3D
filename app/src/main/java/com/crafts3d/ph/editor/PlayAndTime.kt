package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout

/** Compact playback controls followed immediately by the horizontally scrolling State sequence. */
class PlayAndTime(context: Context) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        addView(
            PlaybackControls(context),
            LayoutParams(dp(35) * 6, LayoutParams.MATCH_PARENT)
        )
        addView(
            TimelinePanel(context),
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
