package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity

/**
 * Animation System dock: 35dp centered tools row plus 50dp playback/state row.
 * Total dock height is 85dp.
 */
class AnimationPanel(context: Context) : VBoxContainer(context) {
    init {
        gravity = Gravity.TOP
        clipChildren = false
        clipToPadding = false

        val playAndTime = PlayAndTime(context)
        val toolsRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            addView(
                AnimationTools(
                    context,
                    onStartClick = { playAndTime.timelinePanel.promptFrameEdit(true) },
                    onEndClick = { playAndTime.timelinePanel.promptFrameEdit(false) }
                ),
                LayoutParams(LayoutParams.MATCH_PARENT, dp(35))
            )
        }
        addView(toolsRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(35)))

        val playAndTimeRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(
                playAndTime,
                LayoutParams(LayoutParams.MATCH_PARENT, dp(50))
            )
        }
        addView(playAndTimeRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(50)))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
