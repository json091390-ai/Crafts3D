package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity

/**
 * Animation System dock: 30dp tools row plus 60dp playback/state row.
 * Total dock height is 90dp.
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
                    onEndClick = { playAndTime.timelinePanel.promptFrameEdit(false) },
                    onDeleteClick = { playAndTime.timelinePanel.deleteSelectedKeyframe() },
                    onAddKeyframeClick = { playAndTime.timelinePanel.addKeyframeToActiveTimeline() }
                ),
                LayoutParams(LayoutParams.MATCH_PARENT, dp(30))
            )
        }
        addView(toolsRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))

        val playAndTimeRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(
                playAndTime,
                LayoutParams(LayoutParams.MATCH_PARENT, dp(60))
            )
        }
        addView(playAndTimeRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(60)))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
