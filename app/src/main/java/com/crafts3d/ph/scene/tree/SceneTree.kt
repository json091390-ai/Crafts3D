package com.crafts3d.ph.scene.tree

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.LightManager
import com.crafts3d.ph.rigging.ManualRigSession
import com.crafts3d.ph.ui.GlossyIcon
import com.crafts3d.ph.ui.GlossyIconView

class SceneTree(
    context: Context,
    scene: SceneManager,
    private val onSelectionChanged: () -> Unit = {},
    private val onActivateCamera: (String) -> Unit = {},
    private val onSceneChanged: () -> Unit = {},
    lightManager: LightManager? = null,
    manualRigSession: ManualRigSession? = null
) : LinearLayout(context) {
    private val manager = SceneTreeManager(scene, lightManager, manualRigSession)
    private val renderer = SceneTreeRenderer(context)
    private val rows = LinearLayout(context)
    private lateinit var scrollContainer: ScrollView
    private var expanded = true
    init {
        orientation = VERTICAL
        setPadding(renderer.dp(7), renderer.dp(6), renderer.dp(7), renderer.dp(6))
        background = renderer.panelBackground()

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = renderer.text("SCENE TREE", 11f).apply { setTypeface(null, Typeface.BOLD) }
        header.addView(title, LayoutParams(0, renderer.dp(30), 1f))
        fun headerAction(symbol: String, description: String, action: () -> Unit) {
            val glyph = when (description) {
                "Search objects" -> GlossyIcon.SEARCH
                "Add object" -> GlossyIcon.ADD
                else -> GlossyIcon.GROUP
            }
            val control = GlossyIconView(context, glyph, description).apply {
                setOnClickListener { action() }
            }
            header.addView(control, LayoutParams(renderer.dp(32), renderer.dp(32)))
        }
        headerAction("⌕", "Search objects") {
            val search = EditText(context).apply {
                hint = "Search objects"
                textSize = 12f
                setSingleLine(true)
                setTextColor(android.graphics.Color.WHITE)
                setHintTextColor(android.graphics.Color.LTGRAY)
                background = renderer.rowBackground(false)
            }
            android.app.AlertDialog.Builder(context)
                .setTitle("Search Scene Tree")
                .setView(search)
                .setNegativeButton("Close", null)
                .setPositiveButton("Apply") { _, _ ->
                    manager.setSearchQuery(search.text.toString())
                    refresh()
                }.show()
        }
        headerAction("+", "Add object") { manager.addCube(); refresh() }
        headerAction("▱+", "Add group") { manager.addGroup(); refresh() }
        val collapse = GlossyIconView(context, GlossyIcon.CHEVRON_DOWN, "Collapse Scene Tree").apply {
            setOnClickListener {
                expanded = !expanded
                scrollContainer.visibility = if (expanded) View.VISIBLE else View.GONE
                rotation = if (expanded) 180f else 0f
                contentDescription = if (expanded) "Collapse Scene Tree" else "Expand Scene Tree"
            }
        }
        header.addView(collapse, LayoutParams(renderer.dp(32), renderer.dp(32)))
        addView(header)

        scrollContainer = ScrollView(context)
        rows.orientation = VERTICAL
        scrollContainer.addView(rows)
        addView(scrollContainer, LayoutParams(-1, renderer.dp(170)))
        refresh()
    }

    fun refresh() {
        rows.removeAllViews()
        rows.addView(
            SceneTreeAdapter(
                context = context,
                manager = manager,
                renderer = renderer,
                onSelectionChanged = onSelectionChanged,
                onChanged = { refresh(); onSceneChanged() },
                onActivateCamera = onActivateCamera
            ).buildRows()
        )
    }
}
