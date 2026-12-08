package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Playback controls on the left and state/keyframe timeline area on the right. */
class PlayAndTime(
    context: Context,
    onTimelineToggle: (View, View) -> Unit,
    onTimelineDrag: (Float) -> Unit
) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        addView(PlaybackControls(context), LayoutParams(dp(44) * 6, LayoutParams.MATCH_PARENT))
        addView(
            TimelinePanel(context, onTimelineToggle, onTimelineDrag),
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
