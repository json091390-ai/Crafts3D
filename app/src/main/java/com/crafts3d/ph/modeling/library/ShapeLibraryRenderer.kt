package com.crafts3d.ph.modeling.library

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

class ShapeLibraryRenderer(private val context: Context) {
    fun createItemView(item: ShapeLibraryItem, onClick: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(6), dp(8), dp(6))
            background = rounded(Color.rgb(31, 44, 62), 9)
            isClickable = true
            isFocusable = true
            contentDescription = "${item.title}: ${item.description}"
            setOnClickListener { onClick() }
        }
        val symbol = TextView(context).apply {
            text = item.symbol
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(110, 183, 255))
        }
        row.addView(symbol, LinearLayout.LayoutParams(dp(34), dp(34)))
        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        labels.addView(TextView(context).apply {
            text = item.title
            textSize = 13f
            setTextColor(Color.WHITE)
        })
        labels.addView(TextView(context).apply {
            text = item.description
            textSize = 10f
            setTextColor(Color.rgb(174, 188, 207))
        })
        row.addView(labels, LinearLayout.LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), Color.argb(45, 205, 220, 240))
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
}
