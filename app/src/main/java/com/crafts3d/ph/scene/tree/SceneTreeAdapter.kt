package com.crafts3d.ph.scene.tree

import android.app.AlertDialog
import android.content.ClipData
import android.view.DragEvent
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.crafts3d.ph.ui.GlossyIcon
import com.crafts3d.ph.ui.GlossyIconView

class SceneTreeAdapter(
    private val context: android.content.Context,
    private val manager: SceneTreeManager,
    private val renderer: SceneTreeRenderer,
    private val onSelectionChanged: () -> Unit = {},
    private val onChanged: () -> Unit,
    private val onActivateCamera: (String) -> Unit = {}
) {
    private fun draggedId(event: DragEvent): String? =
        event.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

    private fun showDropResult(success: Boolean, message: String) {
        Toast.makeText(context, if (success) message else "Invalid parent target — hierarchy unchanged", Toast.LENGTH_SHORT).show()
    }

    fun buildRows(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> event.clipDescription?.hasMimeType("text/plain") == true
                DragEvent.ACTION_DRAG_ENTERED, DragEvent.ACTION_DRAG_EXITED -> true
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

        // Keep the internal Default Perspective Camera available to the renderer,
        // but never expose it as a user-managed Scene List object.
        manager.items().filterNot { manager.isDefaultCamera(it.id) }.forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, renderer.dp(1), 0)
                background = renderer.rowBackground(item.selected)
                tag = item.id
                isLongClickable = manager.canDragForParent(item.id)
                setOnDragListener { target, event ->
                    when (event.action) {
                        DragEvent.ACTION_DRAG_STARTED -> event.clipDescription?.hasMimeType("text/plain") == true
                        DragEvent.ACTION_DRAG_ENTERED -> {
                            val childId = draggedId(event)
                            target.background = renderer.dragTargetBackground(childId != null && manager.canSetParent(childId, item.id))
                            true
                        }
                        DragEvent.ACTION_DRAG_LOCATION -> true
                        DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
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
                        else -> true
                    }
                }
                setOnLongClickListener { view ->
                    if (!manager.canDragForParent(item.id)) return@setOnLongClickListener false
                    val clip = ClipData.newPlainText("scene-object-id", item.id)
                    val started = view.startDragAndDrop(clip, View.DragShadowBuilder(view), null, 0)
                    if (!started) Toast.makeText(context, "Could not start drag", Toast.LENGTH_SHORT).show()
                    started
                }
            }

            val disclosure: View = if (item.hasChildren) {
                GlossyIconView(context, GlossyIcon.CHEVRON_DOWN, "Expand or collapse ${item.name}").apply {
                    rotation = if (manager.isExpanded(item.id)) 180f else 0f
                    setOnClickListener { manager.toggleExpanded(item.id); onChanged() }
                    setOnLongClickListener { row.performLongClick() }
                }
            } else renderer.text(" ", 12f)

            val rowLead = SceneTreeConnectorView(context, renderer, item.depth, item.ancestorContinues).apply {
                addView(disclosure, LinearLayout.LayoutParams(renderer.dp(24), renderer.dp(30)))
                val objectGlyph = when (item.typeLabel) {
                    "GROUP" -> GlossyIcon.GROUP
                    "SHAPE" -> GlossyIcon.SHAPE_LIBRARY
                    "CAMERA" -> GlossyIcon.CAMERA
                    "DIRECTIONAL LIGHT" -> GlossyIcon.SUN
                    "POINT LIGHT" -> GlossyIcon.SHAPE_LIBRARY
                    "SPOT LIGHT" -> GlossyIcon.MOVE
                    else -> GlossyIcon.TRANSFORM
                }
                addView(GlossyIconView(context, objectGlyph, item.typeLabel + ": " + item.name),
                    LinearLayout.LayoutParams(renderer.dp(20), renderer.dp(30)))
            }
            row.addView(rowLead, LinearLayout.LayoutParams(renderer.dp(item.depth * 12 + 44), renderer.dp(30)))

            val select = renderer.text(item.name, 11f).apply {
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setOnClickListener {
                    manager.select(item.id)
                    onSelectionChanged()
                    onChanged()
                }
                setOnLongClickListener { row.performLongClick() }
                contentDescription = "${item.typeLabel}: ${item.name}"
            }
            row.addView(select, LinearLayout.LayoutParams(0, renderer.dp(28), 1f))

            // A checkbox keeps multi-select separate from long-press hierarchy drag.
            if (item.isRigElement && (item.typeLabel == "JOINT" || item.typeLabel == "END JOINT")) {
                val multiSelect = renderer.text(if (item.selected) "☑" else "☐", 16f).apply {
                    gravity = Gravity.CENTER
                    contentDescription = if (item.selected) "Remove bone from multi-selection" else "Add bone to multi-selection"
                    setOnClickListener {
                        manager.toggleJointSelection(item.id)
                        onSelectionChanged()
                        onChanged()
                    }
                }
                row.addView(multiSelect, LinearLayout.LayoutParams(renderer.dp(28), renderer.dp(28)))
            }

            fun actionIcon(glyph: GlossyIcon, description: String, selected: Boolean = false, action: () -> Unit) {
                GlossyIconView(context, glyph, description).apply {
                    isSelected = selected
                    setOnClickListener { action(); onChanged() }
                }.also { row.addView(it, LinearLayout.LayoutParams(renderer.dp(24), renderer.dp(28))) }
            }

            if (!item.isRigElement) {
            if (item.typeLabel == "CAMERA" && item.selected) {
                // The selected Camera exposes an explicit viewfinder action.
                // Merely selecting it never changes the viewport camera.
                actionIcon(
                    GlossyIcon.CAMERA,
                    "Enter ${item.name} FPV",
                    selected = false
                ) {
                    onActivateCamera(item.id)
                }
            }
            actionIcon(if (item.visible) GlossyIcon.EYE else GlossyIcon.EYE_OFF, "Toggle visibility") {
                manager.toggleVisibility(item.id)
            }
            actionIcon(if (item.locked) GlossyIcon.LOCK else GlossyIcon.UNLOCK, "Lock or unlock") {
                manager.toggleLock(item.id)
            }
            actionIcon(GlossyIcon.EDIT, "Rename ${item.name}") {
                val input = EditText(context).apply {
                    setSingleLine(true)
                    setText(item.name)
                    setSelection(text.length)
                    textSize = 14f
                }
                AlertDialog.Builder(context)
                    .setTitle("Rename Object")
                    .setView(input)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Save") { _, _ ->
                        if (manager.rename(item.id, input.text.toString())) onChanged()
                        else Toast.makeText(context, "Object name cannot be empty", Toast.LENGTH_SHORT).show()
                    }
                    .show()
            }
            actionIcon(GlossyIcon.COPY, if (item.isLight) "Duplicate light" else "Copy object") {
                if (item.isLight) manager.duplicateLight(item.id) else manager.duplicate(item.id)
            }
            if (item.isLight) {
                actionIcon(GlossyIcon.CAMERA_RESET, "Reset light") {
                    AlertDialog.Builder(context)
                        .setTitle("Reset Light")
                        .setMessage("Reset this light's transform and properties to their defaults?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Reset") { _, _ -> manager.resetLight(item.id); onChanged() }
                        .show()
                }
            }
            if (item.isLight || !manager.isDefaultCamera(item.id)) {
                actionIcon(GlossyIcon.DELETE, if (item.isLight) "Delete light" else "Delete object") { manager.delete(item.id) }
            }
            }

            addView(row, LinearLayout.LayoutParams(-1, renderer.dp(30)))
        }
    }
}

private class SceneTreeConnectorView(
    context: android.content.Context,
    private val renderer: SceneTreeRenderer,
    private val depth: Int,
    private val ancestorContinues: List<Boolean>
) : LinearLayout(context) {
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(91, 116, 143)
        style = Paint.Style.STROKE
        strokeWidth = renderer.dp(1).toFloat()
        strokeCap = Paint.Cap.SQUARE
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        setPadding(renderer.dp(depth * 12), 0, 0, 0)
    }

    override fun dispatchDraw(canvas: Canvas) {
        // Draw connector geometry before child icons so the lines remain visible
        // in the padded indentation gutter and terminate beneath the object icon.
        drawConnectorLines(canvas)
        super.dispatchDraw(canvas)
    }

    private fun drawConnectorLines(canvas: Canvas) {
        if (depth <= 0) return
        val unit = renderer.dp(12).toFloat()
        val centerY = height / 2f
        for (ancestorIndex in 0 until (depth - 1)) {
            if (ancestorContinues.getOrNull(ancestorIndex) == true) {
                val x = unit * (ancestorIndex + 0.5f)
                canvas.drawLine(x, 0f, x, height.toFloat(), linePaint)
            }
        }
        val currentTrunkX = unit * (depth - 0.5f)
        val parentTrunkX = if (depth == 1) currentTrunkX else unit * (depth - 1.5f)
        canvas.drawLine(currentTrunkX, 0f, currentTrunkX, centerY, linePaint)
        if (ancestorContinues.lastOrNull() == true) {
            canvas.drawLine(currentTrunkX, centerY, currentTrunkX, height.toFloat(), linePaint)
        }
        // End the branch at the center of the object-type icon.
        val objectIconCenterX = unit * depth + renderer.dp(34)
        val disclosureLeftX = unit * depth
        val disclosureRightX = disclosureLeftX + renderer.dp(24)
        // Leave the disclosure chevron unobstructed while keeping the branch
        // visually connected from the parent trunk to the object icon center.
        canvas.drawLine(parentTrunkX, centerY, disclosureLeftX, centerY, linePaint)
        canvas.drawLine(disclosureRightX, centerY, objectIconCenterX, centerY, linePaint)
    }
}
