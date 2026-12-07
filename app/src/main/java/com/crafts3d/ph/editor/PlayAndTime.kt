package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout

/** Bottom HBox row: compact playback controls on the left, timeline panel fills the rest. */
class PlayAndTime(context: Context) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        addView(
            PlaybackControls(context),
            LayoutParams(dp(44) * 6, LayoutParams.MATCH_PARENT)
        )
        addView(
            TimelinePanel(context),
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
