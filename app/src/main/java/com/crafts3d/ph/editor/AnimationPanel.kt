package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import android.view.View

/**
 * Animation System dock.
 * The keyframe ruler is hosted by FullscreenEditor so it can span the editor height.
 */
class AnimationPanel(
    context: Context,
    onTimelineToggle: (View, View) -> Unit,
    onTimelineDrag: (Float) -> Unit
) : VBoxContainer(context) {
    init {
        gravity = Gravity.TOP

        val toolsRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            addView(AnimationTools(context), LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
        }
        addView(toolsRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))

        val playAndTimeRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL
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
