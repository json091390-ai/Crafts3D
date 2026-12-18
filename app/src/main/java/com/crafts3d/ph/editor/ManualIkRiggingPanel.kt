package com.crafts3d.ph.editor

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.crafts3d.ph.rigging.RigJointConstraints
import com.crafts3d.ph.rigging.RigJointPositionConstraints
import com.crafts3d.ph.rigging.RigDiagnosticReport
import com.crafts3d.ph.scene.Vector3

/**
 * Compact, task-oriented Manual IK workspace.
 *
 * Only engine-backed actions are exposed as interactive controls. Solver options
 * that do not yet have a real engine contract are intentionally not represented
 * as editable sliders.
 */
class ManualIkRiggingPanel(
    context: Context,
    private val onClose: () -> Unit,
    private val onModeChanged: (Boolean) -> Unit = {},
    private val onHandleSelected: (String) -> Unit = {},
    private val onLocalAxisChanged: (Boolean) -> Unit = {},
    private val onRealtimeChanged: (Boolean) -> Unit = {},
    private val onTestIk: () -> Unit = {},
    private val onSaveRig: () -> Unit = {},
    private val onResetRig: () -> Unit = {},
    private val onAddBones: () -> Unit = {},
    private val onOpenHierarchy: () -> Unit = {},
    private val onLiveMirrorChanged: (Boolean) -> Boolean = { true },
    private val onJointConstraintsChanged: (RigJointConstraints) -> Boolean = { false },
    private val onGetJointConstraints: () -> RigJointConstraints? = { null },
    private val onPositionConstraintsChanged: (RigJointPositionConstraints) -> Boolean = { false },
    private val onGetPositionConstraints: () -> RigJointPositionConstraints? = { null },
    private val onOpenTransformInspector: () -> Unit = {},
    private val onPoseModeChanged: (Boolean) -> Boolean = { true },
    private val onResetSelectedPose: () -> Unit = {},
    private val onCreateIkTarget: () -> Unit = {},
    private val onSelectIkChain: () -> Unit = {},
    private val onSetBoneTransformMode: (Boolean) -> Unit = {},
    private val onUndoRigEdit: () -> Unit = {},
    private val onRedoRigEdit: () -> Unit = {},
    private val onGetRigDiagnostics: () -> RigDiagnosticReport? = { null }
) : ScrollView(context) {
    private val density = resources.displayMetrics.density
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(7), dp(8), dp(8))
        background = rounded(Color.argb(248, 15, 22, 35), 13)
    }
    private val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    private var activeMode = true
    private var activeHandle = "Foot"
    private var localAxis = true
    private var realtime = true
    private var liveMirror = false
    private var poseMode = false

    private enum class Page(val glyph: String, val title: String) {
        RIG("◇", "Rig"),
        CONTROL("⌖", "Controls"),
        SOLVE("⟲", "Solve"),
        PROJECT("▣", "Project")
    }

    init {
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buildShell()
        showPage(Page.RIG)
    }

    private fun buildShell() {
        val header = row()
        header.addView(label("MANUAL IK", 13f, true, Color.WHITE),
            LinearLayout.LayoutParams(0, dp(36), 1f))
        header.addView(actionButton("×", "Close rigging tools") { onClose() },
            LinearLayout.LayoutParams(dp(36), dp(36)))
        content.addView(header)

        val tabs = row().apply { setPadding(0, dp(4), 0, dp(6)) }
        Page.values().forEach { page ->
            tabs.addView(actionButton(page.glyph + "\n" + page.title, page.title + " tools") {
                showPage(page)
            }, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginEnd = dp(3)
            })
        }
        content.addView(tabs)
        content.addView(View(context).apply {
            setBackgroundColor(Color.argb(55, 210, 225, 245))
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1)))
        content.addView(body)
    }

    private fun showPage(page: Page) {
        val tabs = content.getChildAt(1) as? LinearLayout
        tabs?.let {
            for (index in 0 until it.childCount) {
                val button = it.getChildAt(index) as? TextView ?: continue
                val selected = Page.values().getOrNull(index) == page
                button.background = rounded(
                    if (selected) Color.rgb(34, 91, 151) else Color.rgb(29, 39, 56), 8
                )
            }
        }
        body.removeAllViews()
        when (page) {
            Page.RIG -> buildRigPage()
            Page.CONTROL -> buildControlPage()
            Page.SOLVE -> buildSolvePage()
            Page.PROJECT -> buildProjectPage()
        }
    }

    private fun buildRigPage() {
        heading("POSE WORKSPACE")
        body.addView(actionButton(
            (if (poseMode) "✓  " else "○  ") + if (poseMode) "POSE MODE ON" else "ENTER POSE MODE",
            "Switch between structural Bone editing and non-destructive posing"
        ) { view ->
            val enabled = !poseMode
            if (onPoseModeChanged(enabled)) {
                poseMode = enabled
                (view as TextView).text = (if (enabled) "✓  " else "○  ") +
                    if (enabled) "POSE MODE ON" else "ENTER POSE MODE"
                showPage(Page.RIG)
            }
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(5) })
        if (poseMode) {
            body.addView(actionButton("↺  RESET SELECTED BONE POSE", "Restore the selected Bone to its captured rest transform") {
                onResetSelectedPose()
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(5) })
            info("Pose edits preserve the captured Rest Pose and Bone hierarchy. Use Undo / Redo to step through pose changes.")
        } else {
            info("Edit Mode changes the rig structure. Enter Pose Mode to animate Bone transforms without changing the captured Rest Pose.")
        }
        heading("MODE")
        val modes = row()
        modes.addView(choice("IK") {
            activeMode = true
            refreshMode(modes, activeMode)
            onModeChanged(true)
        }, weightParams())
        modes.addView(choice("FK") {
            activeMode = false
            refreshMode(modes, activeMode)
            onModeChanged(false)
        }, weightParams())
        body.addView(modes)
        refreshMode(modes, activeMode)
        info("IK solves connected chains. FK moves bones directly.")
        heading("BONE TRANSFORM")
        val transformModes = row()
        transformModes.addView(actionButton("↔  MOVE BONE", "Activate the Move Gizmo for the selected Bone") {
            onSetBoneTransformMode(false)
        }, weightParams())
        transformModes.addView(actionButton("⟳  ROTATE BONE", "Activate the Rotate Gizmo for the selected Bone") {
            onSetBoneTransformMode(true)
        }, weightParams())
        body.addView(transformModes)
        info("Select a Bone in the viewport or hierarchy, then use its Move or Rotate Gizmo. Locked Bones remain protected.")
        heading("EDIT HISTORY")
        val historyActions = row()
        historyActions.addView(actionButton("↶  UNDO", "Undo the last Manual IK rig edit") {
            onUndoRigEdit()
        }, weightParams())
        historyActions.addView(actionButton("↷  REDO", "Redo the last undone Manual IK rig edit") {
            onRedoRigEdit()
        }, weightParams())
        body.addView(historyActions)
        body.addView(actionButton("＋  ADD / PLACE BONE", "Create a Root Bone on a selected Shape/Object, or enter viewport placement for a child Bone") {
            onAddBones()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)).apply {
            topMargin = dp(7)
        })
        info("Select a Shape/Object and tap to create its Root Bone. Select any Bone, tap ADD / PLACE BONE, then tap the 3D viewport to position its child. Select a different Bone to create branches.")
        body.addView(actionButton("✣  BONE TRANSFORM", "Open the Transform Inspector for the selected Bone") {
            onOpenTransformInspector()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(5) })
        body.addView(actionButton("☷  BONE HIERARCHY", "Open the Bone Hierarchy Manager") { onOpenHierarchy() },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(5) })
        heading("RIG HEALTH")
        body.addView(actionButton("✓  RUN RIG HEALTH CHECK", "Validate Bone hierarchy and inspect rig control coverage") {
            showRigHealthCheck()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)).apply { bottomMargin = dp(5) })
        info("Checks Root-to-End connectivity, hierarchy roles, control links, and missing IK Targets without changing the rig.")
        heading("RIG SAFETY")
        info("Hip and Pelvis locks are respected by the existing solver. Bone segment lengths remain solver-controlled.")
    }

    private fun buildControlPage() {
        heading("IK TARGET")
        body.addView(actionButton("＋  ADD IK TARGET", "Create an independent IK Target for the selected Bone endpoint") {
            onCreateIkTarget()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)).apply { bottomMargin = dp(5) })
        info("Select an End Bone first. The new target appears as a draggable viewport control linked to that Bone chain.")
        body.addView(actionButton("☷  SELECT IK CHAIN", "Choose a connected Root-to-End Bone chain for IK control") {
            onSelectIkChain()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(5) })
        info("Choose the limb or object chain you want this IK Target to control.")
        heading("ACTIVE TARGET")
        val handles = row()
        listOf("Foot", "Knee", "Pole").forEach { name ->
            handles.addView(actionButton(name, "Select $name control") {
                activeHandle = name
                refreshHandles(handles)
                onHandleSelected(name)
            }, weightParams())
        }
        body.addView(handles)
        refreshHandles(handles)
        heading("GIZMO SPACE")
        val axes = row()
        axes.addView(actionButton("Local", "Use local bone axes") {
            localAxis = true
            refreshAxes(axes)
            onLocalAxisChanged(true)
        }, weightParams())
        axes.addView(actionButton("World", "Use world axes") {
            localAxis = false
            refreshAxes(axes)
            onLocalAxisChanged(false)
        }, weightParams())
        body.addView(axes)
        refreshAxes(axes)
        info("Drag the selected handle in the viewport. Local axes follow the selected bone.")
        heading("SYMMETRY")
        body.addView(actionButton(
            (if (liveMirror) "✓  " else "○  ") + "Live Mirror",
            "Toggle live X-axis symmetry for mirrored Bone branches"
        ) { view ->
            val enabled = !liveMirror
            if (onLiveMirrorChanged(enabled)) {
                liveMirror = enabled
                (view as TextView).text = (if (enabled) "✓  " else "○  ") + "Live Mirror"
            }
        })
        info("Mirror a Bone branch first. Edits reflect across the local X centerline; locked counterparts stay fixed.")
        heading("JOINT LIMITS")
        val limits = row()
        limits.addView(actionButton("FREE", "Remove rotation limits from selected Bone") {
            reportConstraint("Free rotation", RigJointConstraints.unrestricted())
        }, weightParams())
        limits.addView(actionButton("HINGE", "Limit selected Bone to Z rotation ±90 degrees") {
            reportConstraint("Hinge Z ±90°", RigJointConstraints.hingeZ())
        }, weightParams())
        limits.addView(actionButton("BALL", "Limit selected Bone rotation to ±90 degrees on all axes") {
            reportConstraint("Ball ±90°", RigJointConstraints.ballJoint())
        }, weightParams())
        body.addView(limits)
        body.addView(actionButton("CUSTOM LIMITS + AXIS LOCKS", "Set custom per-axis rotation ranges and lock selected joint axes") {
            showCustomJointLimitsDialog()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(5) })
        heading("POSITION AXIS LOCKS")
val positionLocks = row()
listOf("X", "Y", "Z").forEach { axis ->
    val current = onGetPositionConstraints() ?: RigJointPositionConstraints()
    val locked = when (axis) { "X" -> current.lockX; "Y" -> current.lockY; else -> current.lockZ }
    positionLocks.addView(actionButton((if (locked) "LOCK " else "FREE ") + axis, "Toggle world-space position lock on " + axis + " axis") { view ->
        val updated = when (axis) {
            "X" -> current.copy(enabled = true, lockX = !current.lockX)
            "Y" -> current.copy(enabled = true, lockY = !current.lockY)
            else -> current.copy(enabled = true, lockZ = !current.lockZ)
        }
        if (onPositionConstraintsChanged(updated)) {
            val nowLocked = when (axis) { "X" -> updated.lockX; "Y" -> updated.lockY; else -> updated.lockZ }
            (view as TextView).text = (if (nowLocked) "LOCK " else "FREE ") + axis
        }
    }, weightParams())
}
body.addView(positionLocks)
        body.addView(actionButton("CUSTOM POSITION LIMITS", "Set minimum and maximum world-space position for the selected Bone") {
            showCustomPositionLimitsDialog()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(5) })
        info("Position limits are enforced by direct Bone movement and the Manual IK solver.")
    }

    private fun showRigHealthCheck() {
        val report = onGetRigDiagnostics()
        if (report == null) {
            AlertDialog.Builder(context)
                .setTitle("RIG HEALTH CHECK")
                .setMessage("No Manual IK rig is active. Create or select a rig first.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val status = if (report.isHealthy) "VALID" else "NEEDS ATTENTION"
        val details = buildString {
            appendLine(status)
            appendLine()
            appendLine("ROOT BONES: ${report.rootCount}")
            appendLine("CHILD BONES: ${report.childBoneCount}")
            appendLine("END BONES: ${report.endBoneCount}")
            appendLine("IK TARGETS: ${report.ikTargetCount}")
            appendLine("POLE TARGETS: ${report.poleTargetCount}")
            appendLine("BONE HANDLES: ${report.boneHandleCount}")
            appendLine()
            appendLine("FINDINGS")
            report.findings.forEach { finding ->
                val label = when (finding.severity) {
                    com.crafts3d.ph.rigging.RigDiagnosticSeverity.ERROR -> "ERROR"
                    com.crafts3d.ph.rigging.RigDiagnosticSeverity.WARNING -> "WARNING"
                    com.crafts3d.ph.rigging.RigDiagnosticSeverity.INFO -> "INFO"
                }
                appendLine("[$label] ${finding.message}")
            }
        }
        AlertDialog.Builder(context)
            .setTitle("RIG HEALTH CHECK")
            .setMessage(details.trim())
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showCustomJointLimitsDialog() {
        val current = onGetJointConstraints()
        if (current == null) {
            info("Select a Bone first to edit its joint limits.")
            return
        }
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(4))
        }
        val minimum = mutableListOf<EditText>()
        val maximum = mutableListOf<EditText>()
        val locks = mutableListOf<CheckBox>()
        val axes = listOf(
            Triple("X", current.minimumDegrees.x, current.maximumDegrees.x) to current.lockX,
            Triple("Y", current.minimumDegrees.y, current.maximumDegrees.y) to current.lockY,
            Triple("Z", current.minimumDegrees.z, current.maximumDegrees.z) to current.lockZ
        )
        axes.forEach { (range, locked) ->
            val line = row().apply { setPadding(0, dp(3), 0, dp(3)) }
            line.addView(label(range.first, 11f, true, Color.WHITE),
                LinearLayout.LayoutParams(dp(22), dp(42)))
            fun numberField(value: Float, hint: String): EditText =
                EditText(context).apply {
                    setText(value.toString())
                    this.hint = hint
                    textSize = 12f
                    setSingleLine(true)
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
                        InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setPadding(dp(5), 0, dp(5), 0)
                }
            val minField = numberField(range.second, "Min")
            val maxField = numberField(range.third, "Max")
            minimum += minField
            maximum += maxField
            line.addView(minField, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(4)
            })
            line.addView(maxField, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(4)
            })
            val lock = CheckBox(context).apply {
                text = "Lock"
                textSize = 10f
                setTextColor(Color.WHITE)
                isChecked = locked
                minWidth = dp(48)
            }
            locks += lock
            line.addView(lock, LinearLayout.LayoutParams(dp(58), dp(42)))
            form.addView(line)
        }
        AlertDialog.Builder(context)
            .setTitle("Custom Joint Limits")
            .setMessage("Rotation limits in degrees. Lock freezes that axis at its current angle.")
            .setView(form)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("APPLY") { _, _ ->
                val minValues = minimum.map { it.text.toString().toFloatOrNull() ?: Float.NaN }
                val maxValues = maximum.map { it.text.toString().toFloatOrNull() ?: Float.NaN }
                val constraints = RigJointConstraints(
                    enabled = true,
                    minimumDegrees = Vector3(minValues[0], minValues[1], minValues[2]),
                    maximumDegrees = Vector3(maxValues[0], maxValues[1], maxValues[2]),
                    lockX = locks[0].isChecked,
                    lockY = locks[1].isChecked,
                    lockZ = locks[2].isChecked
                )
                if (!constraints.isValid()) {
                    info("Invalid limits. Each minimum must be less than or equal to its maximum.")
                } else if (onJointConstraintsChanged(constraints)) {
                    info("Custom joint limits and axis locks applied.")
                } else {
                    info("Select a valid Bone before applying joint limits.")
                }
            }
            .show()
    }

    private fun showCustomPositionLimitsDialog() {
        val current = onGetPositionConstraints()
        if (current == null) {
            info("Select a Bone first to edit its position limits.")
            return
        }
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(4))
        }
        val enabled = CheckBox(context).apply {
            text = "Enable position limits"
            setTextColor(Color.WHITE)
            isChecked = current.enabled
        }
        form.addView(enabled)
        val minimum = mutableListOf<EditText>()
        val maximum = mutableListOf<EditText>()
        val locks = mutableListOf<CheckBox>()
        val axes = listOf(
            Triple("X", current.minimum.x, current.maximum.x) to current.lockX,
            Triple("Y", current.minimum.y, current.maximum.y) to current.lockY,
            Triple("Z", current.minimum.z, current.maximum.z) to current.lockZ
        )
        axes.forEach { (range, locked) ->
            val line = row().apply { setPadding(0, dp(3), 0, dp(3)) }
            line.addView(label(range.first, 11f, true, Color.WHITE),
                LinearLayout.LayoutParams(dp(22), dp(42)))
            fun numberField(value: Float, hint: String): EditText =
                EditText(context).apply {
                    setText(value.toString())
                    this.hint = hint
                    textSize = 12f
                    setSingleLine(true)
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
                        InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setPadding(dp(5), 0, dp(5), 0)
                }
            val minField = numberField(range.second, "Min")
            val maxField = numberField(range.third, "Max")
            minimum += minField
            maximum += maxField
            line.addView(minField, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(4)
            })
            line.addView(maxField, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(4)
            })
            val lock = CheckBox(context).apply {
                text = "Lock"
                textSize = 10f
                setTextColor(Color.WHITE)
                isChecked = locked
                minWidth = dp(48)
            }
            locks += lock
            line.addView(lock, LinearLayout.LayoutParams(dp(58), dp(42)))
            form.addView(line)
        }
        AlertDialog.Builder(context)
            .setTitle("Custom Position Limits")
            .setMessage("World-space position ranges. Lock freezes an axis at its current position.")
            .setView(form)
            .setNegativeButton("CANCEL", null)
            .setNeutralButton("DISABLE") { _, _ ->
                val unrestricted = RigJointPositionConstraints.unrestricted()
                if (onPositionConstraintsChanged(unrestricted)) {
                    info("Position limits disabled for the selected Bone.")
                } else {
                    info("Could not update position limits. Check the selected Bone and Edit Mode.")
                }
            }
            .setPositiveButton("APPLY") { _, _ ->
                val minValues = minimum.map { it.text.toString().toFloatOrNull() ?: Float.NaN }
                val maxValues = maximum.map { it.text.toString().toFloatOrNull() ?: Float.NaN }
                val constraints = RigJointPositionConstraints(
                    enabled = enabled.isChecked,
                    minimum = Vector3(minValues[0], minValues[1], minValues[2]),
                    maximum = Vector3(maxValues[0], maxValues[1], maxValues[2]),
                    lockX = locks[0].isChecked,
                    lockY = locks[1].isChecked,
                    lockZ = locks[2].isChecked
                )
                if (!constraints.isValid()) {
                    info("Invalid position limits. Each minimum must be less than or equal to its maximum.")
                } else if (onPositionConstraintsChanged(constraints)) {
                    info("Custom position limits applied to the selected Bone.")
                } else {
                    info("Could not update position limits. Check the selected Bone and Edit Mode.")
                }
            }
            .show()
    }

    private fun reportConstraint(label: String, constraints: RigJointConstraints) {
        val applied = onJointConstraintsChanged(constraints)
        info(if (applied) "$label applied to selected Bone." else "Select a Bone first to edit its joint limits.")
    }

    private fun buildSolvePage() {
        heading("SOLVER")
        body.addView(toggle("Live Solve", realtime) {
            realtime = it
            onRealtimeChanged(it)
        })
        info("When Live Solve is off, handles can be positioned without solving until Test IK is pressed.")
        body.addView(actionButton("▶  TEST IK", "Run IK solve for the selected target") {
            onTestIk()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)).apply {
            topMargin = dp(7)
        })
        info("Pole Angle and IK Strength are omitted until the solver supports those parameters directly.")
    }

    private fun buildProjectPage() {
        heading("RIG DATA")
        body.addView(actionButton("▣  SAVE PROJECT", "Save the current project and rig") {
            onSaveRig()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))
        body.addView(actionButton("↺  RESET POSE", "Reset rig pose") {
            onResetRig()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)).apply {
            topMargin = dp(6)
        })
        info("Reset restores the captured pose while preserving the current bone hierarchy, locks, and controls.")
    }

    private fun heading(value: String) {
        body.addView(label(value, 9f, true, Color.rgb(116, 181, 255)).apply {
            setPadding(dp(2), dp(9), dp(2), dp(5))
        })
    }

    private fun info(value: String) {
        body.addView(label(value, 10f, false, Color.rgb(177, 190, 211)).apply {
            setPadding(dp(3), dp(6), dp(3), dp(5))
        })
    }

    private fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
        marginEnd = dp(3)
    }

    private fun choice(title: String, onClick: () -> Unit): View =
        actionButton(title, title) { onClick() }

    private fun toggle(title: String, initial: Boolean, onChanged: (Boolean) -> Unit): View {
        var checked = initial
        return actionButton((if (checked) "✓  " else "○  ") + title, title) {
            checked = !checked
            (it as TextView).text = (if (checked) "✓  " else "○  ") + title
            onChanged(checked)
        }.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(10), 0, dp(8), 0)
        }
    }

    private fun refreshMode(container: LinearLayout, isIk: Boolean) {
        for (index in 0 until container.childCount) {
            val child = container.getChildAt(index) as? TextView ?: continue
            val selected = if (index == 0) isIk else !isIk
            child.background = rounded(if (selected) Color.rgb(34, 91, 151) else Color.rgb(29, 39, 56), 8)
        }
    }

    private fun refreshHandles(container: LinearLayout) {
        for (index in 0 until container.childCount) {
            val child = container.getChildAt(index) as? TextView ?: continue
            child.background = rounded(
                if (listOf("Foot", "Knee", "Pole").getOrNull(index) == activeHandle)
                    Color.rgb(34, 91, 151) else Color.rgb(29, 39, 56), 8
            )
        }
    }

    private fun refreshAxes(container: LinearLayout) {
        for (index in 0 until container.childCount) {
            val child = container.getChildAt(index) as? TextView ?: continue
            val selected = (index == 0 && localAxis) || (index == 1 && !localAxis)
            child.background = rounded(if (selected) Color.rgb(34, 91, 151) else Color.rgb(29, 39, 56), 8)
        }
    }

    private fun actionButton(title: String, description: String, action: (View) -> Unit) =
        TextView(context).apply {
            text = title
            contentDescription = description
            gravity = Gravity.CENTER
            textSize = 10f
            setTextColor(Color.WHITE)
            maxLines = 2
            setPadding(dp(3), dp(4), dp(3), dp(4))
            background = rounded(Color.rgb(29, 39, 56), 8)
            isClickable = true
            isFocusable = true
            setOnClickListener { action(this) }
        }

    private fun label(value: String, size: Float, bold: Boolean, color: Int) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), Color.argb(42, 210, 225, 245))
    }

    private fun dp(value: Int) = (value * density + 0.5f).toInt()
}
