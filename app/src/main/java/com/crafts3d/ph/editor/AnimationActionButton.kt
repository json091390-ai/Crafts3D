package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import androidx.appcompat.widget.AppCompatTextView

/** Minimal transparent icon-only action target used by the Animation UI foundation. */
internal class AnimationActionButton(
    context: Context,
    symbol: String,
    description: String,
    targetSizeDp: Int = 44,
    onClick: () -> Unit
) : AppCompatTextView(context) {
    init {
        text = symbol
        contentDescription = description
        textSize = 18f
        setTextColor(Color.rgb(215, 224, 238))
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { onClick() }
        layoutParams = android.widget.LinearLayout.LayoutParams(
            dp(targetSizeDp), dp(targetSizeDp)
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
