package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast

/** Compact left-side PanelContainer for the six animation transport controls. */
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
        actions.forEach { (symbol, label, description) ->
            addView(AnimationActionButton(context, symbol, description, 44) {
                Toast.makeText(context, "$label is not connected yet", Toast.LENGTH_SHORT).show()
            })
        }
    }
}
