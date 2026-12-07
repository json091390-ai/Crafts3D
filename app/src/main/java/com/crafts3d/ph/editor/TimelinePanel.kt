package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.widget.LinearLayout

/**
 * Empty transparent right-side PanelContainer.
 * State letters, + State, rulers and tracks are intentionally not implemented yet.
 */
class TimelinePanel(context: Context) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false
    }
}
