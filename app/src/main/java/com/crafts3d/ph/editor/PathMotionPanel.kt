package com.crafts3d.ph.editor

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.BezierPathPoint
import com.crafts3d.ph.animation.PathMotionAttachment
import com.crafts3d.ph.animation.PathMotionProjectData
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.Vector3

/** Compact floating Path Motion editor. Its scroll content is attached once and rebuilt safely. */
class PathMotionPanel(
    context: Context,
    initialData: PathMotionProjectData,
    private val targetsProvider: () -> List<SceneObject>,
    private val onProjectChanged: (PathMotionProjectData) -> Boolean,
    private val selectedTargetProvider: () -> SceneObject? = { null },
    private val targetPositionProvider: (String) -> Vector3? = { null },
    private val contentHeightDp: Int = 150,
    private val onClose: () -> Unit = {},
    private val onViewportModeChanged: (enabled: Boolean, drawing: Boolean) -> Unit = { _, _ -> }
) : LinearLayout(context) {
    private var project = initialData
    private var selectedPathId: String? = project.paths.firstOrNull()?.id
    private var selectedTargetId: String? = selectedTargetProvider()?.id
    private var viewportEditEnabled = false
    private var viewportDrawing = false
    private val content = LinearLayout(context)
    private val scroll = ScrollView(context)

    private val selectedPath: BezierMotionPath?
        get() = project.paths.firstOrNull { it.id == selectedPathId }

    init {
        orientation = VERTICAL
        setPadding(dp(9), dp(6), dp(9), dp(7))
        background = roundedBackground()
        elevation = dp(14).toFloat()
        clipToPadding = false
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "PATH MOTION"
                textSize = 12f
                setTextColor(0xFFFFFFFF.toInt())
            }, LayoutParams(0, dp(28), 1f))
            // Hiding the panel must not stop viewport drawing/editing.
            // Panel visibility and the active viewport tool are independent states.
            addView(smallButton("×") {
                onClose()
            }, LayoutParams(dp(38), dp(32)))
        }
        addView(header, LayoutParams(-1, dp(30)))
        content.orientation = VERTICAL
        scroll.isFillViewport = false
        scroll.isVerticalScrollBarEnabled = true
        scroll.addView(content, android.widget.FrameLayout.LayoutParams(-1, -2))
        addView(scroll, LayoutParams(-1, dp(contentHeightDp)))
        refresh()
    }

    fun selectedPathId(): String? = selectedPathId

    fun setProjectData(data: PathMotionProjectData) {
        project = data
        if (selectedPathId !in project.paths.map { it.id }) selectedPathId = project.paths.firstOrNull()?.id
        refresh()
    }

    /** Rebuild only the child rows; never re-parent the content view into another ScrollView. */
    fun refresh() {
        content.removeAllViews()
        val createRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        createRow.addView(smallButton("＋ New Path") { createPath() }, LayoutParams(0, dp(36), 1f))
        createRow.addView(smallButton("＋ Add Point") { addPoint() }, LayoutParams(0, dp(36), 1f))
        content.addView(createRow, LayoutParams(-1, dp(38)))
        val viewportRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        viewportRow.addView(smallButton(if (viewportDrawing) "● Draw" else "Draw") {
            viewportEditEnabled = true
            viewportDrawing = true
            onViewportModeChanged(true, true)
            refresh()
        }, LayoutParams(0, dp(34), 1f))
        viewportRow.addView(smallButton(if (viewportEditEnabled && !viewportDrawing) "● Edit Points" else "Edit Points") {
            viewportEditEnabled = true
            viewportDrawing = false
            onViewportModeChanged(true, false)
            refresh()
        }, LayoutParams(0, dp(34), 1f))
        viewportRow.addView(smallButton("Done") {
            viewportEditEnabled = false
            viewportDrawing = false
            onViewportModeChanged(false, false)
            refresh()
        }, LayoutParams(0, dp(34), 1f))
        content.addView(viewportRow, LayoutParams(-1, dp(36)))
        label(if (viewportEditEnabled) {
            if (viewportDrawing) "Tap a path segment to preview a Bezier point; drag elsewhere to extend the path."
            else "Drag yellow points, the green endpoint to extend, or orange Bezier handles."
        } else "Viewport editing is off.")

        project.paths.forEach { path ->
            content.addView(TextView(context).apply {
                text = (if (path.id == selectedPathId) "● " else "○ ") + path.name + " (" + path.points.size + " pts)"
                textSize = 10f
                setTextColor(if (path.id == selectedPathId) 0xFF75C7FF.toInt() else 0xFFE6EAF0.toInt())
                setPadding(dp(6), dp(5), dp(4), dp(5))
                isClickable = true
                setOnClickListener {
                    selectedPathId = path.id
                    if (viewportEditEnabled) onViewportModeChanged(true, viewportDrawing)
                    refresh()
                }
            }, LayoutParams(-1, dp(28)))
        }

        divider()
        label("Selected Path")
        val path = selectedPath
        if (path == null) {
            label("Create or select a path to edit.")
        } else {
            val pathActions = LinearLayout(context).apply { orientation = HORIZONTAL }
            pathActions.addView(smallButton("Rename") { renamePath(path) }, LayoutParams(0, dp(34), 1f))
            pathActions.addView(smallButton("Delete") { deletePath(path) }, LayoutParams(0, dp(34), 1f))
            content.addView(pathActions, LayoutParams(-1, dp(36)))
            path.points.forEachIndexed { index, point ->
                val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(TextView(context).apply {
                    text = "P" + (index + 1) + ": " + fmt(point.position.x) + ", " + fmt(point.position.y) + ", " + fmt(point.position.z)
                    textSize = 9f
                    setTextColor(0xFFE6EAF0.toInt())
                }, LayoutParams(0, dp(32), 1f))
                row.addView(smallButton("Edit") { editPoint(path, index) })
                row.addView(smallButton("×") { removePoint(path, index) })
                content.addView(row, LayoutParams(-1, dp(34)))
            }
        }

        divider()
        label("Scene Target Assignment")
        val targets = targetsProvider().filter { isSupportedTarget(it) }
        if (targets.isEmpty()) label("Add a Shape, Object, Character, or FPV Camera to the Scene.")
        targets.forEach { target ->
            val assignment = project.attachments.firstOrNull { it.targetId == target.id }
            content.addView(TextView(context).apply {
                text = (if (target.id == selectedTargetId) "● " else "○ ") + target.name +
                    " • " + target.type.name + if (assignment == null) " • Unassigned" else " • " +
                    (project.paths.firstOrNull { it.id == assignment.pathId }?.name ?: "Missing Path")
                textSize = 9f
                setTextColor(if (target.id == selectedTargetId) 0xFF75C7FF.toInt() else 0xFFFFFFFF.toInt())
                setPadding(dp(5), dp(5), dp(4), dp(5))
                isClickable = true
                setOnClickListener { selectedTargetId = target.id; refresh() }
            }, LayoutParams(-1, dp(28)))
        }
        if (targets.isNotEmpty()) {
            val actions = LinearLayout(context).apply { orientation = HORIZONTAL }
            actions.addView(smallButton("Assign") { assignPath() }, LayoutParams(0, dp(34), 1f))
            actions.addView(smallButton("Settings") { editSettings() }, LayoutParams(0, dp(34), 1f))
            actions.addView(smallButton("Detach") { detachTarget() }, LayoutParams(0, dp(34), 1f))
            content.addView(actions, LayoutParams(-1, dp(36)))
        }
        label("Objects and Characters move by root transform; FPV cameras also follow Look Ahead. Internal Perspective View is excluded.")
    }

    private fun isSupportedTarget(item: SceneObject): Boolean =
        item.type != SceneObjectType.GROUP &&
            item.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID

    private fun createPath() {
        val target = selectedTargetProvider()?.takeIf { isSupportedTarget(it) }
            ?: targetsProvider().firstOrNull { it.id == selectedTargetId && isSupportedTarget(it) }
            ?: return toast("Select a Shape, Object, or Character before creating a path.")
        val start = targetPositionProvider(target.id) ?: target.transform.position
        val path = BezierMotionPath(
            name = "Path " + (project.paths.size + 1).toString().padStart(2, '0'),
            points = listOf(
                BezierPathPoint(start),
                BezierPathPoint(Vector3(start.x, start.y, start.z - 5f))
            )
        )
        val attachment = project.attachments.firstOrNull { it.targetId == target.id }
            ?.copy(pathId = path.id) ?: PathMotionAttachment(target.id, path.id)
        selectedTargetId = target.id
        commit(
            project.copy(
                paths = project.paths + path,
                attachments = project.attachments.filterNot { it.targetId == target.id } + attachment
            ),
            path.id
        )
    }

    private fun addPoint() {
        val path = selectedPath ?: return toast("Select a path first.")
        if (path.points.size >= BezierMotionPath.MAX_PATH_POINTS) return toast("Path point limit reached.")
        val last = path.points.last().position
        replacePath(path.copy(points = path.points + BezierPathPoint(Vector3(last.x, last.y, last.z - 2f))))
    }

    private fun removePoint(path: BezierMotionPath, index: Int) {
        if (path.points.size <= 2) return toast("A path needs at least two points.")
        replacePath(path.copy(points = path.points.filterIndexed { i, _ -> i != index }))
    }

    private fun renamePath(path: BezierMotionPath) {
        val input = EditText(context).apply { setSingleLine(true); setText(path.name); selectAll() }
        AlertDialog.Builder(context).setTitle("Rename Path").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) toast("Path name cannot be empty.") else replacePath(path.copy(name = name))
            }.show()
    }

    private fun deletePath(path: BezierMotionPath) {
        AlertDialog.Builder(context).setTitle("Delete " + path.name + "?")
            .setMessage("Assignments using this path will also be removed.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                val next = project.copy(
                    paths = project.paths.filterNot { it.id == path.id },
                    attachments = project.attachments.filterNot { it.pathId == path.id }
                )
                commit(next, next.paths.firstOrNull()?.id)
            }.show()
    }

    private fun editPoint(path: BezierMotionPath, index: Int) {
        val point = path.points[index]
        val labels = listOf("Position X", "Position Y", "Position Z", "In Handle X", "In Handle Y", "In Handle Z", "Out Handle X", "Out Handle Y", "Out Handle Z")
        val values = listOf(
            point.position.x, point.position.y, point.position.z,
            point.incomingHandle.x, point.incomingHandle.y, point.incomingHandle.z,
            point.outgoingHandle.x, point.outgoingHandle.y, point.outgoingHandle.z
        )
        val inputs = values.map { value ->
            EditText(context).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(value.toString()); setSingleLine(true)
            }
        }
        val form = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(4))
            inputs.forEachIndexed { i, input ->
                addView(TextView(context).apply { text = labels[i]; textSize = 10f; setTextColor(0xFFCBD5E1.toInt()) })
                addView(input, LayoutParams(-1, dp(40)))
            }
        }
        val metrics = resources.displayMetrics
        val formScroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            addView(form, ScrollView.LayoutParams(-1, -2))
            // Keep long point forms inside a compact viewport; the action buttons stay visible.
            layoutParams = LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                minOf(dp(320), (metrics.heightPixels - dp(180)).coerceAtLeast(dp(180)))
            )
        }
        val dialog = AlertDialog.Builder(context).setTitle("Edit Point " + (index + 1))
            .setView(formScroll, dp(12), dp(2), dp(12), dp(2))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val v = inputs.map { it.text.toString().toFloatOrNull() }
                if (v.any { it == null || !it.isFinite() }) return@setPositiveButton toast("Enter finite numbers for every value.")
                val n = v.map { it!! }
                val updated = BezierPathPoint(Vector3(n[0], n[1], n[2]), Vector3(n[3], n[4], n[5]), Vector3(n[6], n[7], n[8]))
                replacePath(path.copy(points = path.points.mapIndexed { i, old -> if (i == index) updated else old }))
            }.create()
        dialog.show()
        dialog.window?.setLayout(
            minOf(dp(460), (metrics.widthPixels - dp(32)).coerceAtLeast(dp(240))),
            LayoutParams.WRAP_CONTENT
        )
    }

    private fun assignPath() {
        val path = selectedPath ?: return toast("Select a path first.")
        val targetId = selectedTargetId ?: return toast("Select a Scene target first.")
        val old = project.attachments.firstOrNull { it.targetId == targetId }
        val attachment = old?.copy(pathId = path.id) ?: PathMotionAttachment(targetId, path.id)
        commit(project.copy(attachments = project.attachments.filterNot { it.targetId == targetId } + attachment), path.id)
    }

    private fun detachTarget() {
        val id = selectedTargetId ?: return toast("Select a Scene target first.")
        if (project.attachments.none { it.targetId == id }) return toast("This target has no path assignment.")
        commit(project.copy(attachments = project.attachments.filterNot { it.targetId == id }), selectedPathId)
    }

    private fun editSettings() {
        val id = selectedTargetId ?: return toast("Select a Scene target first.")
        val item = project.attachments.firstOrNull { it.targetId == id } ?: return toast("Assign a path first.")
        val target = targetsProvider().firstOrNull { it.id == id }
        val isCamera = target?.type == SceneObjectType.CAMERA
        val isCharacter = target?.type == SceneObjectType.CHARACTER
        val labels = mutableListOf("Start Frame", "End Frame", "Speed")
        if (isCamera) labels += "Look Ahead Distance"
        if (isCharacter) labels += "Ground Contact Offset (Y)"
        val values = mutableListOf(item.startFrame.toString(), item.endFrame.toString(), item.speed.toString())
        if (isCamera) values += item.lookAheadDistance.toString()
        if (isCharacter) values += item.groundContactOffset.toString()
        val inputs = values.map { value ->
            EditText(context).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(value); setSingleLine(true)
            }
        }
        val loop = CheckBox(context).apply { text = "Loop"; isChecked = item.loop }
        val reverse = CheckBox(context).apply { text = "Reverse"; isChecked = item.reverse }
        val look = CheckBox(context).apply { text = "Look Ahead (Camera)"; isChecked = item.lookAhead; visibility = if (isCamera) View.VISIBLE else View.GONE }
        val form = LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4))
            inputs.forEachIndexed { i, input ->
                addView(TextView(context).apply { text = labels[i]; textSize = 10f; setTextColor(0xFFCBD5E1.toInt()) })
                addView(input, LayoutParams(-1, dp(40)))
            }
            addView(loop); addView(reverse); addView(look)
        }
        AlertDialog.Builder(context).setTitle("Path Motion Settings").setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val start = inputs[0].text.toString().toIntOrNull()
                val end = inputs[1].text.toString().toIntOrNull()
                val speed = inputs[2].text.toString().toFloatOrNull()
                val distance = if (isCamera) inputs[3].text.toString().toFloatOrNull() else item.lookAheadDistance
                val groundOffsetIndex = if (isCamera) 4 else 3
                val groundOffset = if (isCharacter) inputs[groundOffsetIndex].text.toString().toFloatOrNull() else item.groundContactOffset
                if (start == null || end == null || speed == null || distance == null || groundOffset == null) return@setPositiveButton toast("Enter valid numeric values.")
                val updated = item.copy(startFrame = start, endFrame = end, speed = speed, lookAheadDistance = distance, groundContactOffset = groundOffset, loop = loop.isChecked, reverse = reverse.isChecked, lookAhead = look.isChecked)
                if (!updated.isValid()) return@setPositiveButton toast("Invalid settings: end frame must be later; speed range is 0.01–100.")
                commit(project.copy(attachments = project.attachments.map { if (it.targetId == id) updated else it }), selectedPathId)
            }.show()
    }

    private fun replacePath(path: BezierMotionPath) {
        commit(project.copy(paths = project.paths.map { if (it.id == path.id) path else it }), path.id)
    }

    private fun commit(next: PathMotionProjectData, nextPathId: String?) {
        if (!onProjectChanged(next)) return toast("Could not save changes. Check path and Scene target assignments.")
        project = next
        selectedPathId = nextPathId
        refresh()
    }

    private fun divider() {
        content.addView(View(context).apply { setBackgroundColor(0x665B6B82) }, LayoutParams(-1, dp(1)).apply {
            topMargin = dp(4); bottomMargin = dp(4)
        })
    }

    private fun label(value: String) {
        content.addView(TextView(context).apply {
            text = value; textSize = 9f; setTextColor(0xFFCBD5E1.toInt())
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
    }

    private fun smallButton(textValue: String, action: () -> Unit): Button =
        Button(context).apply {
            text = textValue; textSize = 9f; isAllCaps = false; minHeight = dp(30)
            setPadding(dp(3), 0, dp(3), 0); setOnClickListener { action() }
        }

    private fun toast(message: String) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    private fun fmt(value: Float) = "%.2f".format(value)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun roundedBackground() = android.graphics.drawable.GradientDrawable().apply {
        setColor(0xF0172030.toInt()); cornerRadius = dp(12).toFloat(); setStroke(dp(1), 0x665B6B82)
    }
}
