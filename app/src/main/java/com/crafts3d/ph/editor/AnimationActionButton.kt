package com.crafts3d.ph.editor

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.ContextCompat

/** Compact animation control with a 16dp vector graphic and 32dp touch target. */
internal class AnimationActionButton(
    context: Context,
    @androidx.annotation.DrawableRes iconRes: Int,
    description: String,
    targetSizeDp: Int = 32,
    onClick: (() -> Unit)? = null
) : FrameLayout(context) {
    private lateinit var iconView: AppCompatImageView
    private val actionDescription = description

    init {
        contentDescription = description
        isClickable = onClick != null
        isFocusable = onClick != null
        val stateBackground = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                setColor(Color.rgb(65, 75, 91))
                setStroke(dp(1), Color.rgb(235, 241, 248))
                cornerRadius = dp(7).toFloat()
            })
            addState(intArrayOf(android.R.attr.state_selected), GradientDrawable().apply {
                setColor(Color.rgb(18, 59, 112))
                setStroke(dp(1), Color.rgb(56, 167, 255))
                cornerRadius = dp(7).toFloat()
            })
            addState(intArrayOf(-android.R.attr.state_enabled), GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(7).toFloat()
            })
            addState(intArrayOf(), GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(7).toFloat()
            })
        }
        background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(70, 210, 225, 245)),
            stateBackground,
            null
        )
        if (onClick != null) setOnClickListener { onClick.invoke() }
        iconView = AppCompatImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, iconRes))
            imageTintList = ColorStateList(
                arrayOf(
                    intArrayOf(-android.R.attr.state_enabled),
                    intArrayOf(android.R.attr.state_pressed),
                    intArrayOf(android.R.attr.state_selected),
                    intArrayOf()
                ),
                intArrayOf(
                    Color.rgb(92, 101, 114),
                    Color.WHITE,
                    Color.rgb(72, 174, 255),
                    Color.rgb(215, 224, 238)
                )
            )
            contentDescription = null
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            layoutParams = LayoutParams(dp(16), dp(16), Gravity.CENTER)
        }
        addView(iconView)
        layoutParams = LinearLayout.LayoutParams(dp(targetSizeDp), dp(targetSizeDp))
    }

    fun setActive(active: Boolean) {
        isSelected = active
        contentDescription = if (active) "$actionDescription enabled" else actionDescription
        refreshDrawableState()
        invalidate()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
