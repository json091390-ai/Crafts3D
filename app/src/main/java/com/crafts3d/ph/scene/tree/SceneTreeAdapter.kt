package com.crafts3d.ph.scene.tree

import android.content.ClipData
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu

class SceneTreeAdapter(
    private val context: android.content.Context,
    private val manager: SceneTreeManager,
    private val renderer: SceneTreeRenderer,
    private val onChanged: () -> Unit
) {
    fun buildRows(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DROP -> {
                    val childId = event.clipData.getItemAt(0).text?.toString()
                    if (childId != null) manager.setParent(childId, null)
                    onChanged()
                    true
                }
                else -> true
            }
        }
        manager.items().forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(renderer.dp(5 + item.depth * 11), 0, renderer.dp(2), 0)
                background = renderer.rowBackground(item.selected)
                tag = item.id
                setOnDragListener { target, event ->
                    when (event.action) {
                        DragEvent.ACTION_DRAG_STARTED -> true
                        DragEvent.ACTION_DRAG_ENTERED -> {
                            target.background = renderer.rowBackground(true)
                            true
                        }
                        DragEvent.ACTION_DRAG_EXITED -> {
                            target.background = renderer.rowBackground(item.selected)
                            true
                        }
                        DragEvent.ACTION_DROP -> {
                            val childId = event.clipData.getItemAt(0).text?.toString()
                            if (childId != null && childId != item.id) {
                                manager.setParent(childId, item.id)
                                onChanged()
                            }
                            true
                        }
                        DragEvent.ACTION_DRAG_ENDED -> {
                            target.background = renderer.rowBackground(item.selected)
                            true
                        }
                        else -> true
                    }
                }
            }
            val disclosure = renderer.text(if (item.hasChildren) "⌄" else " ", 12f)
            disclosure.gravity = Gravity.CENTER
            disclosure.setOnClickListener {
                if (item.hasChildren) { manager.toggleExpanded(item.id); onChanged() }
            }
            row.addView(disclosure, LinearLayout.LayoutParams(renderer.dp(22), renderer.dp(32)))

            val select = renderer.text(
                (if (item.parentId != null) "↳ " else "") +
                    when (item.typeLabel) { "CHARACTER" -> "♙ "; "OBJECT" -> "▧ "; else -> "◆ " } + item.name
            )
            select.isSingleLine = true
            select.ellipsize = android.text.TextUtils.TruncateAt.END
            row.addView(select, LinearLayout.LayoutParams(0, renderer.dp(30), 1f))
            select.setOnClickListener { manager.select(item.id); onChanged() }

            fun actionIcon(symbol: String, description: String, action: () -> Unit) {
                val icon = renderer.text(symbol, 13f)
                icon.gravity = Gravity.CENTER
                icon.contentDescription = description
                icon.setOnClickListener { action(); onChanged() }
                row.addView(icon, LinearLayout.LayoutParams(renderer.dp(28), renderer.dp(32)))
            }
            actionIcon(if (item.visible) "◉" else "○", "Toggle visibility") {
                manager.toggleVisibility(item.id)
            }
            // Lock state is displayed by the scene item snapshot.
            actionIcon(if (item.locked) "🔒" else "◇", "Lock or unlock") {
                manager.toggleLock(item.id)
            }
            actionIcon("▢", "Copy object") { manager.duplicate(item.id) }
            actionIcon("×", "Delete object") { manager.delete(item.id) }

            row.setOnLongClickListener { view ->
                val clip = ClipData.newPlainText("scene-object-id", item.id)
                val shadow = View.DragShadowBuilder(view)
                view.startDragAndDrop(clip, shadow, null, 0)
                true
            }
            addView(row, LinearLayout.LayoutParams(-1, renderer.dp(32)).apply {
                bottomMargin = renderer.dp(2)
            })
        }
    }
}
