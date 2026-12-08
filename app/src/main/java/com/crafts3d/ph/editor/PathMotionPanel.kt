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

/** Floating Path Motion definition and FPV-camera assignment editor. Playback is a later phase. */
class PathMotionPanel(
    context: Context,
    initialData: PathMotionProjectData,
    private val camerasProvider: () -> List<SceneObject>,
    private val onProjectChanged: (PathMotionProjectData) -> Boolean,
    private val contentHeightDp: Int = 340
) : LinearLayout(context) {
    private var project = initialData
    private var selectedPathId: String? = project.paths.firstOrNull()?.id
    private var selectedCameraId: String? = null
    private val content = LinearLayout(context)

    private val selectedPath: BezierMotionPath?
        get() = project.paths.firstOrNull { it.id == selectedPathId }

    init {
        orientation = VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = roundedBackground()
        elevation = dp(12).toFloat()
        refresh()
    }

    fun setProjectData(data: PathMotionProjectData) {
        project = data
        if (selectedPathId !in project.paths.map { it.id }) selectedPathId = project.paths.firstOrNull()?.id
        refresh()
    }

    fun refresh() {
        removeAllViews()
        addView(TextView(context).apply {
            text = "PATH MOTION"
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }, LayoutParams(-1, dp(28)))
        content.orientation = VERTICAL
        content.removeAllViews()
        val scroll = ScrollView(context).apply { addView(content) }
        addView(scroll, LayoutParams(-1, dp(contentHeightDp)))

        val createRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        createRow.addView(smallButton("＋ New Path") { createPath() }, LayoutParams(0, dp(38), 1f))
        createRow.addView(smallButton("＋ Add Point") { addPoint() }, LayoutParams(0, dp(38), 1f))
        content.addView(createRow, LayoutParams(-1, dp(40)))

        project.paths.forEach { path ->
            content.addView(TextView(context).apply {
                text = (if (path.id == selectedPathId) "● " else "○ ") + path.name + " (" + path.points.size + " points)"
                textSize = 11f
                setTextColor(if (path.id == selectedPathId) 0xFF75C7FF.toInt() else 0xFFE6EAF0.toInt())
                setPadding(dp(6), dp(7), dp(4), dp(7))
                isClickable = true
                setOnClickListener { selectedPathId = path.id; refresh() }
            }, LayoutParams(-1, dp(32)))
        }

        divider()
        label("Selected Path")
        val path = selectedPath
        if (path == null) {
            label("Create or select a path to edit.")
        } else {
            val pathActions = LinearLayout(context).apply { orientation = HORIZONTAL }
            pathActions.addView(smallButton("Rename") { renamePath(path) }, LayoutParams(0, dp(36), 1f))
            pathActions.addView(smallButton("Delete") { deletePath(path) }, LayoutParams(0, dp(36), 1f))
            content.addView(pathActions, LayoutParams(-1, dp(38)))
            path.points.forEachIndexed { index, point ->
                val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(TextView(context).apply {
                    text = "Point " + (index + 1) + ": " + fmt(point.position.x) + ", " + fmt(point.position.y) + ", " + fmt(point.position.z)
                    textSize = 10f
                    setTextColor(0xFFE6EAF0.toInt())
                }, LayoutParams(0, dp(34), 1f))
                row.addView(smallButton("Edit") { editPoint(path, index) })
                row.addView(smallButton("×") { removePoint(path, index) })
                content.addView(row, LayoutParams(-1, dp(36)))
            }
        }

        divider()
        label("FPV Camera Assignment")
        val cameras = camerasProvider().filter {
            it.type == SceneObjectType.CAMERA &&
                it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
        }
        if (cameras.isEmpty()) label("Add a Camera object to the 3D Scene first.")
        cameras.forEach { camera ->
            val assignment = project.attachments.firstOrNull { it.cameraId == camera.id }
            content.addView(TextView(context).apply {
                text = (if (camera.id == selectedCameraId) "● " else "○ ") + camera.name +
                    if (assignment == null) " • Unassigned" else " • " + (project.paths.firstOrNull { it.id == assignment.pathId }?.name ?: "Missing Path")
                textSize = 10f
                setTextColor(if (camera.id == selectedCameraId) 0xFF75C7FF.toInt() else 0xFFFFFFFF.toInt())
                setPadding(dp(5), dp(6), dp(4), dp(6))
                isClickable = true
                setOnClickListener { selectedCameraId = camera.id; refresh() }
            }, LayoutParams(-1, dp(30)))
        }
        if (cameras.isNotEmpty()) {
            val actions = LinearLayout(context).apply { orientation = HORIZONTAL }
            actions.addView(smallButton("Assign Path") { assignPath() }, LayoutParams(0, dp(38), 1f))
            actions.addView(smallButton("Settings") { editSettings() }, LayoutParams(0, dp(38), 1f))
            actions.addView(smallButton("Detach") { detachCamera() }, LayoutParams(0, dp(38), 1f))
            content.addView(actions, LayoutParams(-1, dp(40)))
        }
        label("Each FPV Camera keeps its own path and settings. Internal Perspective View is excluded.")
    }

    private fun createPath() {
        val number = project.paths.size + 1
        val path = BezierMotionPath(
            name = "Path " + number.toString().padStart(2, '0'),
            points = listOf(
                BezierPathPoint(Vector3(0f, 0f, 0f)),
                BezierPathPoint(Vector3(0f, 0f, -5f))
            )
        )
        commit(project.copy(paths = project.paths + path), path.id)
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
            .setMessage("Camera assignments using this path will also be removed.")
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
                setText(value.toString())
                setSingleLine(true)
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
        AlertDialog.Builder(context).setTitle("Edit Point " + (index + 1))
            .setView(ScrollView(context).apply { addView(form) })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val v = inputs.map { it.text.toString().toFloatOrNull() }
                if (v.any { it == null || !it.isFinite() }) return@setPositiveButton toast("Enter finite numbers for every value.")
                val n = v.map { it!! }
                val updated = BezierPathPoint(Vector3(n[0], n[1], n[2]), Vector3(n[3], n[4], n[5]), Vector3(n[6], n[7], n[8]))
                replacePath(path.copy(points = path.points.mapIndexed { i, old -> if (i == index) updated else old }))
            }.show()
    }

    private fun assignPath() {
        val path = selectedPath ?: return toast("Select a path first.")
        val cameraId = selectedCameraId ?: return toast("Select an FPV Camera first.")
        val old = project.attachments.firstOrNull { it.cameraId == cameraId }
        val attachment = old?.copy(pathId = path.id) ?: PathMotionAttachment(cameraId, path.id)
        commit(project.copy(attachments = project.attachments.filterNot { it.cameraId == cameraId } + attachment), path.id)
    }

    private fun detachCamera() {
        val id = selectedCameraId ?: return toast("Select an FPV Camera first.")
        if (project.attachments.none { it.cameraId == id }) return toast("This camera has no path assignment.")
        commit(project.copy(attachments = project.attachments.filterNot { it.cameraId == id }), selectedPathId)
    }

    private fun editSettings() {
        val id = selectedCameraId ?: return toast("Select an FPV Camera first.")
        val item = project.attachments.firstOrNull { it.cameraId == id } ?: return toast("Assign a path first.")
        val labels = listOf("Start Frame", "End Frame", "Speed", "Look Ahead Distance")
        val values = listOf(item.startFrame.toString(), item.endFrame.toString(), item.speed.toString(), item.lookAheadDistance.toString())
        val inputs = values.map { value ->
            EditText(context).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(value); setSingleLine(true)
            }
        }
        val loop = CheckBox(context).apply { text = "Loop"; isChecked = item.loop }
        val reverse = CheckBox(context).apply { text = "Reverse"; isChecked = item.reverse }
        val look = CheckBox(context).apply { text = "Look Ahead"; isChecked = item.lookAhead }
        val form = LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4))
            inputs.forEachIndexed { i, input ->
                addView(TextView(context).apply { text = labels[i]; textSize = 10f; setTextColor(0xFFCBD5E1.toInt()) })
                addView(input, LayoutParams(-1, dp(40)))
            }
            addView(loop); addView(reverse); addView(look)
        }
        AlertDialog.Builder(context).setTitle("Camera Path Settings").setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val start = inputs[0].text.toString().toIntOrNull()
                val end = inputs[1].text.toString().toIntOrNull()
                val speed = inputs[2].text.toString().toFloatOrNull()
                val distance = inputs[3].text.toString().toFloatOrNull()
                if (start == null || end == null || speed == null || distance == null) return@setPositiveButton toast("Enter valid numeric values.")
                val updated = item.copy(startFrame = start, endFrame = end, speed = speed, lookAheadDistance = distance, loop = loop.isChecked, reverse = reverse.isChecked, lookAhead = look.isChecked)
                if (!updated.isValid()) return@setPositiveButton toast("Invalid settings: end frame must be later; speed range is 0.01–100.")
                commit(project.copy(attachments = project.attachments.map { if (it.cameraId == id) updated else it }), selectedPathId)
            }.show()
    }

    private fun replacePath(path: BezierMotionPath) {
        commit(project.copy(paths = project.paths.map { if (it.id == path.id) path else it }), path.id)
    }

    private fun commit(next: PathMotionProjectData, nextPathId: String?) {
        if (!onProjectChanged(next)) return toast("Could not save changes. Check path and camera assignments.")
        project = next
        selectedPathId = nextPathId
        refresh()
    }

    private fun divider() {
        content.addView(View(context).apply { setBackgroundColor(0x665B6B82) }, LayoutParams(-1, dp(1)).apply {
            topMargin = dp(5); bottomMargin = dp(5)
        })
    }

    private fun label(value: String) {
        content.addView(TextView(context).apply {
            text = value; textSize = 10f; setTextColor(0xFFCBD5E1.toInt())
            setPadding(dp(3), dp(4), dp(3), dp(4))
        }, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
    }

    private fun smallButton(textValue: String, action: () -> Unit): Button =
        Button(context).apply {
            text = textValue; textSize = 9f; isAllCaps = false; minHeight = dp(34)
            setPadding(dp(3), 0, dp(3), 0); setOnClickListener { action() }
        }

    private fun toast(message: String) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    private fun fmt(value: Float) = "%.2f".format(value)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun roundedBackground() = android.graphics.drawable.GradientDrawable().apply {
        setColor(0xF0172030.toInt()); cornerRadius = dp(12).toFloat(); setStroke(dp(1), 0x665B6B82)
    }
}
