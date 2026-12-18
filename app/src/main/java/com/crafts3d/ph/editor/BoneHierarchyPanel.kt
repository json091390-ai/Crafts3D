package com.crafts3d.ph.editor

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.crafts3d.ph.rigging.ManualRig
import com.crafts3d.ph.rigging.RigJoint

/** Compact, live Bone hierarchy browser. All edits are delegated to ManualRigSession. */
class BoneHierarchyPanel(
    context: Context,
    private val onClose: () -> Unit,
    private val onSelect: (String, Boolean) -> Unit,
    private val onRename: (String, String) -> Boolean,
    private val onReparent: (String, String) -> Boolean,
    private val onCanReparent: (String, String) -> Boolean,
    private val onDuplicate: (String) -> Boolean,
    private val onDeleteBone: (String) -> Boolean,
    private val onDeleteBranch: (String) -> Boolean
) : ScrollView(context) {
    private val density = resources.displayMetrics.density
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(7), dp(8), dp(8))
        background = rounded(Color.argb(250, 15, 22, 35), 12)
    }
    private var currentRig: ManualRig? = null
    private var selectedIds: Set<String> = emptySet()

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        rebuild()
    }

    fun update(rig: ManualRig?, selected: Collection<String>) {
        currentRig = rig
        selectedIds = selected.toSet()
        rebuild()
    }

    private fun rebuild() {
        content.removeAllViews()
        val header = row()
        header.addView(label("BONE HIERARCHY", 12f, true, Color.WHITE), LinearLayout.LayoutParams(0, dp(34), 1f))
        header.addView(button("×", "Close hierarchy") { onClose() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        content.addView(header)
        val rig = currentRig
        if (rig == null) {
            content.addView(label("Create or load a rig to view its Bones.", 10f, false, 0xFFB1BED3.toInt()))
            return
        }
        content.addView(label("${rig.joints.size} Bones · tap a row to select", 9f, false, 0xFF91A6C4.toInt()))
        val toolbar = row()
        toolbar.addView(button("ALL", "Select all Bones") {
            rig.joints.filter { it.id !in selectedIds }.forEach { onSelect(it.id, true) }
        }, weight())
        toolbar.addView(button("CLEAR", "Clear Bone selection") {
            selectedIds.toList().forEach { onSelect(it, true) }
        }, weight())
        content.addView(toolbar)
        val byParent = rig.joints.groupBy { it.parentJointId }
        fun addBranch(parentId: String?, depth: Int) {
            byParent[parentId].orEmpty().forEach { joint ->
                val row = row().apply { setPadding(dp(depth * 11), dp(2), 0, dp(2)) }
                val selected = joint.id in selectedIds
                row.addView(button((if (selected) "● " else "○ ") + joint.name,
                    "Select ${joint.name}") { onSelect(joint.id, false) },
                    LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(3) })
                row.addView(button("＋", "Add ${joint.name} to multi-selection") { onSelect(joint.id, true) },
                    LinearLayout.LayoutParams(dp(32), dp(34)).apply { marginEnd = dp(2) })
                row.addView(button("✎", "Rename ${joint.name}") { renameDialog(joint) },
                    LinearLayout.LayoutParams(dp(32), dp(34)).apply { marginEnd = dp(2) })
                row.addView(button("↳", "Reparent ${joint.name}") { parentDialog(joint, rig) },
                    LinearLayout.LayoutParams(dp(32), dp(34)).apply { marginEnd = dp(2) })
                row.addView(button("+", "Duplicate ${joint.name} branch") {
                    confirm("Duplicate branch", "Duplicate this Bone and its descendants?") { onDuplicate(joint.id) }
                }, LinearLayout.LayoutParams(dp(32), dp(34)).apply { marginEnd = dp(2) })
                row.addView(button("−", "Delete only ${joint.name}") {
                    confirm("Delete Bone", "Delete this Bone? Its direct children will be preserved and reparented.") { onDeleteBone(joint.id) }
                }, LinearLayout.LayoutParams(dp(32), dp(34)))
                content.addView(row)
                addBranch(joint.id, depth + 1)
            }
        }
        addBranch(null, 0)
        val selected = rig.joints.filter { it.id in selectedIds }
        if (selected.isNotEmpty()) {
            content.addView(label("Selected: ${selected.size}", 9f, true, 0xFF74B5FF.toInt()))
            content.addView(button("DELETE SELECTED BRANCH", "Delete selected Bone and all descendants") {
                val target = selected.last()
                confirm("Delete Bone branch", "Permanently remove ${target.name} and all of its descendant Bones?") {
                    onDeleteBranch(target.id)
                }
            })
        }
    }

    private fun renameDialog(joint: RigJoint) {
        val input = EditText(context).apply {
            setText(joint.name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(true)
            setSelection(text.length)
        }
        AlertDialog.Builder(context).setTitle("Rename Bone").setView(input)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ -> onRename(joint.id, input.text.toString()) }
            .show()
    }

    private fun parentDialog(joint: RigJoint, rig: ManualRig) {
        val candidates = rig.joints.filter { it.id != joint.id && onCanReparent(joint.id, it.id) }
        if (candidates.isEmpty()) return
        AlertDialog.Builder(context).setTitle("Move ${joint.name} under…")
            .setItems(candidates.map { it.name }.toTypedArray()) { _, which ->
                onReparent(joint.id, candidates[which].id)
            }.show()
    }

    private fun confirm(title: String, message: String, action: () -> Unit) {
        AlertDialog.Builder(context).setTitle(title).setMessage(message)
            .setNegativeButton("CANCEL", null).setPositiveButton("CONFIRM") { _, _ -> action() }.show()
    }

    private fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun weight() = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(3) }

    private fun button(value: String, description: String, action: () -> Unit) =
        TextView(context).apply {
            text = value
            contentDescription = description
            gravity = Gravity.CENTER
            textSize = 9f
            setTextColor(Color.WHITE)
            maxLines = 1
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = rounded(0xFF1D2738.toInt(), 7)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun label(value: String, size: Float, bold: Boolean, color: Int) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(4), dp(3), dp(4))
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), Color.argb(42, 210, 225, 245))
    }

    private fun dp(value: Int) = (value * density + 0.5f).toInt()
}
