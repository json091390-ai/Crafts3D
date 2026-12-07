package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import com.crafts3d.ph.R

/** Compact left-side controls row with 44dp vector icon targets. */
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
        actions.forEach { (iconRes, description) ->
            addView(AnimationActionButton(context, iconRes, description, 44))
        }
    }
}
