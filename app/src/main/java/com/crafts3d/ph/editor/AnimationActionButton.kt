package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import androidx.appcompat.widget.AppCompatTextView

/** Minimal transparent, visual-only icon target used by the Animation UI foundation. */
internal class AnimationActionButton(
    context: Context,
    symbol: String,
    description: String,
    targetSizeDp: Int = 44
) : AppCompatTextView(context) {
    init {
        text = symbol
        contentDescription = description
        textSize = 18f
        setTextColor(Color.rgb(215, 224, 238))
        gravity = Gravity.CENTER
        isClickable = false
        isFocusable = false
        setBackgroundColor(Color.TRANSPARENT)
        layoutParams = android.widget.LinearLayout.LayoutParams(
            dp(targetSizeDp), dp(targetSizeDp)
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
