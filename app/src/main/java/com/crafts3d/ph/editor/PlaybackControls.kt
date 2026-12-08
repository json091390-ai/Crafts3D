package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import com.crafts3d.ph.R

/** Six playback actions with 35dp touch targets and compact horizontal spacing. */
class PlaybackControls(context: Context) : LinearLayout(context) {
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
                AnimationActionButton(context, iconRes, description, 35),
                LayoutParams(dp(35), dp(35)).apply {
                    if (index != actions.lastIndex) marginEnd = dp(1)
                }
            )
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
