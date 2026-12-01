package com.crafts3d.ph.scene.tree

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

class SceneTreeRenderer(private val context: Context) {
    fun panelBackground() = GradientDrawable().apply {
        setColor(Color.argb(242, 13, 20, 33))
        cornerRadius = dp(12).toFloat()
        setStroke(dp(1), Color.argb(38, 120, 165, 215))
    }
    fun rowBackground(selected: Boolean) = GradientDrawable().apply {
        setColor(if (selected) Color.argb(210, 20, 95, 145) else Color.argb(22, 95, 125, 165))
        cornerRadius = dp(6).toFloat()
    }
    fun actionBackground() = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
            setColor(Color.argb(220, 20, 120, 175)); cornerRadius = dp(7).toFloat()
            setStroke(dp(1), Color.rgb(70, 210, 255))
        })
        addState(intArrayOf(), GradientDrawable().apply {
            setColor(Color.argb(0, 0, 0, 0)); cornerRadius = dp(7).toFloat()
        })
    }
    fun dragTargetBackground(valid: Boolean) = GradientDrawable().apply {
        setColor(if (valid) Color.argb(235, 28, 112, 72) else Color.argb(235, 150, 48, 48))
        cornerRadius = dp(6).toFloat()
        setStroke(dp(1), if (valid) Color.rgb(85, 220, 145) else Color.rgb(255, 120, 120))
    }
    fun text(label: String, size: Float = 11f, color: Int = Color.WHITE): TextView =
        TextView(context).apply {
            text = label
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
        }
    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
}
