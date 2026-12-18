package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.crafts3d.ph.rigging.RigJointConstraints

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
    private val onJointConstraintsChanged: (RigJointConstraints) -> Boolean = { false }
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
        body.addView(actionButton("＋  ADD / PLACE BONE", "Create a Root Bone on a selected Shape/Object, or enter viewport placement for a child Bone") {
            onAddBones()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)).apply {
            topMargin = dp(7)
        })
        info("Select a Shape/Object and tap to create its Root Bone. Select any Bone, tap ADD / PLACE BONE, then tap the 3D viewport to position its child. Select a different Bone to create branches.")
        body.addView(actionButton("☷  BONE HIERARCHY", "Open the Bone Hierarchy Manager") { onOpenHierarchy() },\n            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(5) })\n        heading("RIG SAFETY")
        info("Hip and Pelvis locks are respected by the existing solver. Bone segment lengths remain solver-controlled.")
    }

    private fun buildControlPage() {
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
        info("Limits apply to the selected Bone's Transform Inspector rotation. Locked axes retain their current angle.")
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
