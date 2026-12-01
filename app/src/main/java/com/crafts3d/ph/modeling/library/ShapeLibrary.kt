package com.crafts3d.ph.modeling.library

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView

class ShapeLibrary(
    context: Context,
    private val onShapeSelected: (ShapeLibraryItem) -> Unit
) : LinearLayout(context) {
    private val itemRenderer = ShapeLibraryRenderer(context)

    init {
        orientation = VERTICAL
        setPadding(dp(7), dp(6), dp(7), dp(7))
        background = rounded(Color.argb(246, 12, 19, 32), 12)
        elevation = dp(9).toFloat()

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = "SHAPES"
            textSize = 11f
            letterSpacing = 0.09f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
        }, LayoutParams(0, dp(28), 1f))
        header.addView(TextView(context).apply {
            text = "×"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(210, 222, 239))
            contentDescription = "Close Shape Library"
            isClickable = true
            isFocusable = true
            background = rounded(Color.rgb(35, 49, 69), 8)
            setOnClickListener { visibility = View.GONE }
        }, LayoutParams(dp(28), dp(28)))
        addView(header)

        val grid = GridLayout(context).apply {
            columnCount = 3
            rowCount = (ShapeLibraryCatalog.items.size + 2) / 3
            useDefaultMargins = false
        }
        ShapeLibraryCatalog.items.forEach { item ->
            val tile = itemRenderer.createItemView(item) {
                onShapeSelected(item)
                visibility = View.GONE
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = dp(62)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(2), dp(3), dp(2), dp(1))
            }
            grid.addView(tile, lp)
        }
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), Color.argb(55, 135, 165, 205))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
