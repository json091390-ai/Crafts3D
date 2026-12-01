package com.crafts3d.ph.scene.tree

import android.view.Gravity
import android.widget.LinearLayout

class SceneTreeAdapter(
    private val context: android.content.Context,
    private val manager: SceneTreeManager,
    private val renderer: SceneTreeRenderer,
    private val onChanged: () -> Unit
) {
    fun buildRows(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        manager.items().forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(renderer.dp(5 + item.depth * 11), 0, renderer.dp(3), 0)
                background = renderer.rowBackground(item.selected)
            }
            if (item.hasChildren) {
                val disclosure = renderer.text("v", 13f)
                disclosure.gravity = Gravity.CENTER
                disclosure.setOnClickListener { manager.toggleExpanded(item.id); onChanged() }
                row.addView(disclosure, LinearLayout.LayoutParams(renderer.dp(32), renderer.dp(32)))
            } else {
                row.addView(android.view.View(context), LinearLayout.LayoutParams(renderer.dp(32), renderer.dp(32)))
            }
            val select = renderer.text((if (item.parentId != null) "↳ " else "") +
                when (item.typeLabel) { "CHARACTER" -> "♙ "; "OBJECT" -> "▧ "; else -> "◆ " } + item.name)
            select.isSingleLine = true
            select.ellipsize = android.text.TextUtils.TruncateAt.END
            row.addView(select, LinearLayout.LayoutParams(0, renderer.dp(30), 1f))
            val eye = renderer.text(if (item.visible) "◉" else "○", 13f)
            eye.gravity = Gravity.CENTER
            eye.contentDescription = "Toggle visibility"
            eye.setOnClickListener { manager.toggleVisibility(item.id); onChanged() }
            row.addView(eye, LinearLayout.LayoutParams(renderer.dp(32), renderer.dp(32)))
            val more = renderer.text("⋮", 13f)
            more.gravity = Gravity.CENTER
            more.contentDescription = "Object options"
            more.setOnClickListener {
                manager.select(item.id)
                val menu = android.widget.PopupMenu(context, more)
                menu.menu.add("Duplicate").setOnMenuItemClickListener { manager.duplicate(item.id); onChanged(); true }
                menu.menu.add("Rename").setOnMenuItemClickListener {
                    val input = android.widget.EditText(context).apply { setText(item.name) }
                    android.app.AlertDialog.Builder(context).setTitle("Rename").setView(input)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Save") { _, _ -> manager.rename(item.id, input.text.toString()); onChanged() }.show()
                    true
                }
                menu.menu.add("Delete").setOnMenuItemClickListener { manager.delete(item.id); onChanged(); true }
                menu.show()
            }
            row.addView(more, LinearLayout.LayoutParams(renderer.dp(26), renderer.dp(30)))
            select.setOnClickListener { manager.select(item.id); onChanged() }
            addView(row, LinearLayout.LayoutParams(-1, renderer.dp(32)).apply { bottomMargin = renderer.dp(2) })
        }
    }
}
