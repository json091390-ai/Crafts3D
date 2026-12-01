package com.crafts3d.ph.modeling.library

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

class ShapeLibrary(
    context: Context,
    private val onShapeSelected: (ShapeLibraryItem) -> Unit
) : LinearLayout(context) {
    private val itemRenderer = ShapeLibraryRenderer(context)

    init {
        orientation = VERTICAL
        setPadding(dp(9), dp(9), dp(9), dp(9))
        background = rounded(Color.argb(245, 14, 21, 34), 13)
        elevation = dp(8).toFloat()

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = "SHAPE LIBRARY"
            textSize = 12f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
        }, LayoutParams(0, dp(34), 1f))
        header.addView(TextView(context).apply {
            text = "×"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(210, 222, 239))
            contentDescription = "Close Shape Library"
            isClickable = true
            isFocusable = true
            setOnClickListener { visibility = View.GONE }
        }, LayoutParams(dp(34), dp(34)))
        addView(header)

        ShapeLibraryCatalog.items.forEach { item ->
            val row = itemRenderer.createItemView(item) {
                onShapeSelected(item)
                visibility = View.GONE
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(5)
            })
        }
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), Color.argb(65, 205, 220, 240))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
