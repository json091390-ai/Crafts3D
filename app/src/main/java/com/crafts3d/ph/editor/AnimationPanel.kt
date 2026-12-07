package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity

/**
 * VBox root for the Animation System.
 * Row 1: full-width AnimationTools.
 * Row 2: PlaybackControls + the remaining empty TimelinePanel.
 */
class AnimationPanel(context: Context) : VBoxContainer(context) {
    init {
        gravity = Gravity.TOP

        val toolsRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            addView(
                AnimationTools(context),
                LayoutParams(LayoutParams.MATCH_PARENT, dp(44))
            )
        }
        addView(toolsRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))

        val playAndTimeRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(
                PlayAndTime(context),
                LayoutParams(LayoutParams.MATCH_PARENT, dp(44))
            )
        }
        addView(playAndTimeRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
