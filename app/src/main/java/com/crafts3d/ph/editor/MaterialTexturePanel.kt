package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Collapsible navigation workspace for the Material & Texture System.
 *
 * This first UI slice deliberately exposes the planned material categories without
 * pretending that material persistence, texture decoding, UV editing or PBR shaders
 * are already connected. Those systems are implemented in subsequent MTS stages.
 */
class MaterialTexturePanel(context: Context) : LinearLayout(context) {
    private val contentScroll: ScrollView
    private val contentColumn: LinearLayout
    private val collapseLabel: TextView
    private var contentExpanded = true

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = roundedBackground(Color.argb(238, 12, 18, 30), 14)
        elevation = dp(16).toFloat()

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(4), dp(4))
        }
        val title = TextView(context).apply {
            text = "MTS  •  Material & Texture"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            contentDescription = "Material and Texture System"
        }
        header.addView(title, LayoutParams(0, dp(36), 1f))
        collapseLabel = TextView(context).apply {
            text = "⌃"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = "Collapse Material and Texture sections"
            isClickable = true
            isFocusable = true
            setOnClickListener { setContentExpanded(!contentExpanded) }
        }
        header.addView(collapseLabel, LayoutParams(dp(40), dp(36)))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        contentColumn = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(4))
        }
        addSection("Material Library", "Create Material", "Rename Material", "Duplicate Material", "Delete Material")
        addSection("Material Slots", "Add Slot", "Remove Slot", "Reorder Slots", "Assign Active Material")
        addSection("Face Assignment", "Select Mesh Faces", "Assign Material to Selected Faces", "Clear Face Assignment")
        addSection("PBR Properties", "Base Color", "Metallic", "Roughness", "Normal Map", "Ambient Occlusion", "Height", "Emission", "Opacity / Transparency")
        addSection("Texture Manager", "Import Texture", "Base Color Texture", "Metallic-Roughness Texture", "Normal Texture", "AO / Height / Emission Textures")
        addSection("UV Mapping", "UV Preview", "Mapping Mode", "Texture Scale / Tiling", "UV Transform")

        val note = TextView(context).apply {
            text = "MTS workspace UI foundation. Material data, texture import, UV editing and realtime PBR rendering are separate implementation stages."
            setTextColor(Color.rgb(160, 177, 199))
            textSize = 10f
            setPadding(dp(8), dp(10), dp(8), dp(8))
        }
        contentColumn.addView(note, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        contentScroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(contentColumn, android.widget.FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        addView(contentScroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(340)))
    }

    private fun addSection(title: String, vararg entries: String) {
        val section = LinearLayout(context).apply {
            orientation = VERTICAL
            background = roundedBackground(Color.argb(175, 27, 39, 58), 9)
        }
        val header = TextView(context).apply {
            text = "▸  $title"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(10), dp(11), dp(8), dp(11))
            isClickable = true
            isFocusable = true
        }
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            setPadding(dp(12), 0, dp(8), dp(8))
        }
        entries.forEach { entry ->
            val row = TextView(context).apply {
                text = "•  $entry"
                setTextColor(Color.rgb(205, 216, 232))
                textSize = 11f
                setPadding(dp(6), dp(7), dp(4), dp(7))
            }
            body.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        header.setOnClickListener {
            val opening = body.visibility != View.VISIBLE
            body.visibility = if (opening) View.VISIBLE else View.GONE
            header.text = (if (opening) "▾  " else "▸  ") + title
        }
        section.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        section.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        contentColumn.addView(section, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(6)
        })
    }

    private fun setContentExpanded(expanded: Boolean) {
        contentExpanded = expanded
        contentScroll.visibility = if (expanded) View.VISIBLE else View.GONE
        collapseLabel.text = if (expanded) "⌃" else "⌄"
        collapseLabel.contentDescription = if (expanded) "Collapse Material and Texture sections" else "Expand Material and Texture sections"
    }

    private fun roundedBackground(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.argb(95, 133, 157, 190))
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
