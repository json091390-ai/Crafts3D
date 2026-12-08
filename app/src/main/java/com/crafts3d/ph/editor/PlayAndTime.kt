package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout

/** Playback controls reserve a fixed left width; the timeline uses only the remaining space. */
class PlayAndTime(
    context: Context,
    onPlaybackAction: (PlaybackAction) -> Unit = {}
) : LinearLayout(context) {
    val timelinePanel = TimelinePanel(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        addView(
            PlaybackControls(context, onPlaybackAction),
            LayoutParams(dp(PlaybackControls.TOTAL_WIDTH_DP), LayoutParams.MATCH_PARENT)
        )
        addView(
            timelinePanel,
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
