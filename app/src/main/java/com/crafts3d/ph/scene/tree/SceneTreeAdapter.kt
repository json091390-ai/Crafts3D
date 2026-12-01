package com.crafts3d.ph.scene.tree

import android.content.ClipData
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.crafts3d.ph.ui.GlossyIcon
import com.crafts3d.ph.ui.GlossyIconView

class SceneTreeAdapter(
    private val context: android.content.Context,
    private val manager: SceneTreeManager,
    private val renderer: SceneTreeRenderer,
    private val onChanged: () -> Unit
) {
    private fun draggedId(event: DragEvent): String? =
        event.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

    private fun showDropResult(success: Boolean, message: String) {
        Toast.makeText(
            context,
            if (success) message else "Invalid parent target — hierarchy unchanged",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun buildRows(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setOnDragListener { target, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> event.clipDescription?.hasMimeType("text/plain") == true
                DragEvent.ACTION_DRAG_ENTERED -> true
                DragEvent.ACTION_DRAG_EXITED -> true
                DragEvent.ACTION_DROP -> {
                    val childId = draggedId(event)
                    val success = childId != null && manager.setParent(childId, null)
                    showDropResult(success, "Object moved to Scene Tree root")
                    if (success) onChanged()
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
                isLongClickable = true

                setOnDragListener { target, event ->
                    when (event.action) {
                        DragEvent.ACTION_DRAG_STARTED ->
                            event.clipDescription?.hasMimeType("text/plain") == true
                        DragEvent.ACTION_DRAG_ENTERED -> {
                            val childId = draggedId(event)
                            val valid = childId != null && manager.canSetParent(childId, item.id)
                            target.background = renderer.dragTargetBackground(valid)
                            true
                        }
                        DragEvent.ACTION_DRAG_LOCATION -> true
                        DragEvent.ACTION_DRAG_EXITED -> {
                            target.background = renderer.rowBackground(item.selected)
                            true
                        }
                        DragEvent.ACTION_DROP -> {
                            val childId = draggedId(event)
                            val success = childId != null && manager.setParent(childId, item.id)
                            showDropResult(success, "Object parented successfully")
                            if (success) onChanged()
                            target.background = renderer.rowBackground(item.selected)
                            true
                        }
                        DragEvent.ACTION_DRAG_ENDED -> {
                            target.background = renderer.rowBackground(item.selected)
                            true
                        }
                        else -> true
                    }
                }

                setOnLongClickListener { view ->
                    val clip = ClipData.newPlainText("scene-object-id", item.id)
                    val started = view.startDragAndDrop(clip, View.DragShadowBuilder(view), null, 0)
                    if (!started) Toast.makeText(context, "Could not start drag", Toast.LENGTH_SHORT).show()
                    started
                }
            }

            val disclosure: View = if (item.hasChildren) {
                GlossyIconView(context, GlossyIcon.COLLAPSE, "Expand or collapse ${item.name}").apply {
                    rotation = if (manager.isExpanded(item.id)) 0f else 180f
                    setOnClickListener {
                        manager.toggleExpanded(item.id)
                        onChanged()
                    }
                    setOnLongClickListener { row.performLongClick() }
                }
            } else {
                renderer.text(" ", 12f)
            }
            row.addView(disclosure, LinearLayout.LayoutParams(renderer.dp(22), renderer.dp(32)))

            val select = renderer.text(
                (if (item.parentId != null) "↳ " else "") +
                    when (item.typeLabel) {
                        "CHARACTER" -> "♙ "
                        "OBJECT" -> "▧ "
                        else -> "◆ "
                    } + item.name
            )
            select.isSingleLine = true
            select.ellipsize = android.text.TextUtils.TruncateAt.END
            select.setOnClickListener {
                manager.select(item.id)
                onChanged()
            }
            // TextView is clickable, so forward long-press to the draggable row.
            select.setOnLongClickListener { row.performLongClick() }
            row.addView(select, LinearLayout.LayoutParams(0, renderer.dp(30), 1f))

            fun actionIcon(symbol: String, description: String, action: () -> Unit) {
                val glyph = when (description) {
                    "Toggle visibility" -> if (item.visible) GlossyIcon.EYE else GlossyIcon.EYE_OFF
                    "Lock or unlock" -> if (item.locked) GlossyIcon.LOCK else GlossyIcon.UNLOCK
                    "Copy object" -> GlossyIcon.COPY
                    else -> GlossyIcon.DELETE
                }
                val icon = GlossyIconView(context, glyph, description)
                icon.setOnClickListener {
                    action()
                    onChanged()
                }
                row.addView(icon, LinearLayout.LayoutParams(renderer.dp(32), renderer.dp(32)))
            }
            actionIcon(if (item.visible) "◉" else "○", "Toggle visibility") {
                manager.toggleVisibility(item.id)
            }
            actionIcon(if (item.locked) "🔒" else "◇", "Lock or unlock") {
                manager.toggleLock(item.id)
            }
            actionIcon("▢", "Copy object") { manager.duplicate(item.id) }
            actionIcon("×", "Delete object") { manager.delete(item.id) }

            addView(row, LinearLayout.LayoutParams(-1, renderer.dp(32)).apply {
                bottomMargin = renderer.dp(2)
            })
        }
    }
}
