package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout

/**
 * Root VBoxContainer for the Animation System.
 * Fixed 80dp panel: 30dp AnimationTools row + 50dp PlayAndTime row.
 * Every container remains fully transparent and keeps its layout constraints.
 */
class AnimationPanel(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        gravity = Gravity.TOP
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        addView(
            AnimationTools(context),
            LayoutParams(LayoutParams.MATCH_PARENT, dp(30))
        )
        addView(
            PlayAndTime(context),
            LayoutParams(LayoutParams.MATCH_PARENT, dp(50))
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
