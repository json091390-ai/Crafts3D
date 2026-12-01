package com.crafts3d.ph.scene.tree

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

class SceneTreeRenderer(private val context: Context) {
    fun panelBackground() = GradientDrawable().apply {
        setColor(Color.argb(238, 17, 24, 38))
        cornerRadius = dp(10).toFloat()
        setStroke(dp(1), Color.argb(70, 150, 175, 210))
    }
    fun rowBackground(selected: Boolean) = GradientDrawable().apply {
        setColor(if (selected) Color.argb(220, 35, 91, 160) else Color.argb(0, 0, 0, 0))
        cornerRadius = dp(6).toFloat()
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
