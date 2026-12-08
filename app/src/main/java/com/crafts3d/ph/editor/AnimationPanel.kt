package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import android.view.View

/**
 * Animation System dock with a centered tools row and a playback/state row.
 * Total dock height is 80dp.
 */
class AnimationPanel(
    context: Context,
    onTimelineToggle: (View, View) -> Unit,
    onTimelineDrag: (Float) -> Unit
) : VBoxContainer(context) {
    init {
        gravity = Gravity.TOP
        clipChildren = false
        clipToPadding = false

        val toolsRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            addView(AnimationTools(context), LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
        }
        addView(toolsRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))

        val playAndTimeRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(
                PlayAndTime(context, onTimelineToggle, onTimelineDrag),
                LayoutParams(LayoutParams.MATCH_PARENT, dp(44))
            )
        }
        addView(playAndTimeRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
