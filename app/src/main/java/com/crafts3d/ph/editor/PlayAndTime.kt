package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout

/** Playback controls wrap their measured width; the State timeline expands into remaining space. */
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
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        )
        addView(
            timelinePanel,
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        )
    }
}
