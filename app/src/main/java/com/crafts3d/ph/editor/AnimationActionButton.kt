package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.ContextCompat
import com.crafts3d.ph.R

/**
 * Transparent 44dp animation control target with a centered 20dp vector icon.
 * Controls remain visual placeholders until their actions are implemented.
 */
internal class AnimationActionButton(
    context: Context,
    @androidx.annotation.DrawableRes iconRes: Int,
    description: String,
    targetSizeDp: Int = 44
) : FrameLayout(context) {

    init {
        contentDescription = description
        isClickable = false
        isFocusable = false
        setBackgroundColor(Color.TRANSPARENT)

        val icon = AppCompatImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, iconRes))
            imageTintList = android.content.res.ColorStateList.valueOf(
                Color.rgb(215, 224, 238)
            )
            contentDescription = null
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            layoutParams = LayoutParams(dp(20), dp(20), Gravity.CENTER)
        }
        addView(icon)

        layoutParams = LinearLayout.LayoutParams(dp(targetSizeDp), dp(targetSizeDp))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
