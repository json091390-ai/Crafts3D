package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity

/**
 * Animation System dock with centered tools and a compact playback/state row.
 * Total dock height remains 80dp.
 */
class AnimationPanel(context: Context) : VBoxContainer(context) {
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
            addView(PlayAndTime(context), LayoutParams(LayoutParams.MATCH_PARENT, dp(60)).apply { topMargin = -dp(8) })
        }
        addView(playAndTimeRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
