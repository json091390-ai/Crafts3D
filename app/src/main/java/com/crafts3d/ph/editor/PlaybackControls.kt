package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import com.crafts3d.ph.R

/** Six playback actions with 35dp touch targets, 20dp icons and 2dp gaps. */
class PlaybackControls(context: Context) : LinearLayout(context) {
    companion object {
        const val BUTTON_SIZE_DP = 35
        const val BUTTON_GAP_DP = 2
        const val BUTTON_COUNT = 6
        const val TOTAL_WIDTH_DP = BUTTON_COUNT * BUTTON_SIZE_DP + (BUTTON_COUNT - 1) * BUTTON_GAP_DP
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        val actions = listOf(
            R.drawable.ic_anim_skip_back to "Skip Back",
            R.drawable.ic_anim_rewind to "Rewind",
            R.drawable.ic_anim_play to "Play",
            R.drawable.ic_anim_pause to "Pause",
            R.drawable.ic_anim_fast_forward to "Fast Forward",
            R.drawable.ic_anim_skip_forward to "Skip Forward"
        )
        actions.forEachIndexed { index, (iconRes, description) ->
            addView(
                AnimationActionButton(context, iconRes, description, BUTTON_SIZE_DP),
                LayoutParams(dp(BUTTON_SIZE_DP), dp(BUTTON_SIZE_DP)).apply {
                    if (index != actions.lastIndex) marginEnd = dp(BUTTON_GAP_DP)
                }
            )
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
