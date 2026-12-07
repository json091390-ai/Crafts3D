package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout

/** Compact left-side controls row with visual-only transport placeholders. */
class PlaybackControls(context: Context) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        val actions = listOf(
            Triple("⏮", "Skip Back", "Skip Back"),
            Triple("⏪", "Rewind", "Rewind"),
            Triple("▶", "Play", "Play"),
            Triple("Ⅱ", "Pause", "Pause"),
            Triple("⏩", "Fast Forward", "Fast Forward"),
            Triple("⏭", "Skip Forward", "Skip Forward")
        )
        actions.forEach { (symbol, _, description) ->
            addView(AnimationActionButton(context, symbol, description, 44))
        }
    }
}
