package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.ContextCompat

/** Transparent animation control with a centered 20dp vector graphic. */
internal class AnimationActionButton(
    context: Context,
    @androidx.annotation.DrawableRes iconRes: Int,
    description: String,
    targetSizeDp: Int = 35,
    onClick: (() -> Unit)? = null
) : FrameLayout(context) {
    private lateinit var iconView: AppCompatImageView
    private val actionDescription = description

    init {
        contentDescription = description
        isClickable = onClick != null
        isFocusable = onClick != null
        setBackgroundColor(Color.TRANSPARENT)
        if (onClick != null) setOnClickListener { onClick.invoke() }
        iconView = AppCompatImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, iconRes))
            imageTintList = android.content.res.ColorStateList.valueOf(Color.rgb(215, 224, 238))
            contentDescription = null
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            layoutParams = LayoutParams(dp(20), dp(20), Gravity.CENTER)
        }
        addView(iconView)
        layoutParams = LinearLayout.LayoutParams(dp(targetSizeDp), dp(targetSizeDp))
    }

    fun setActive(active: Boolean) {
        iconView.imageTintList = android.content.res.ColorStateList.valueOf(
            if (active) Color.rgb(255, 190, 92) else Color.rgb(215, 224, 238)
        )
        background = if (active) GradientDrawable().apply {
            setColor(Color.argb(48, 255, 190, 92))
            cornerRadius = dp(6).toFloat()
        } else null
        contentDescription = if (active) "$actionDescription enabled" else "$actionDescription disabled"
        invalidate()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}