package com.crafts3d.ph.editor

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import com.crafts3d.ph.animation.FrameFpsMode
import com.crafts3d.ph.animation.FrameFpsSettings
import com.crafts3d.ph.animation.ShapeAnimationSession
import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.BezierPathPoint
import com.crafts3d.ph.animation.PathMotionAttachment
import com.crafts3d.ph.animation.PathMotionTimelineSettings
import com.crafts3d.ph.animation.PathMotionEvaluator
import com.crafts3d.ph.animation.ShapeStatePathMotionTrack
import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3

/**
 * Millisecond-based timeline for independent Shape-owned animation States.
 * Selecting a Shape only refreshes this editing view; it never changes Scene membership.
 */
class ShapeAnimationTimelinePanel(
    context: Context,
    private val session: ShapeAnimationSession,
    private val transformProvider: (String) -> Transform3D?,
    private val onPlayheadChanged: (Long) -> Unit,
    private val onPlayRequested: () -> Unit,
    private val onPauseRequested: () -> Unit,
    private val onStopRequested: () -> Unit,
    private val onGlobalFpsChanged: (Int?) -> Unit,
    private val onCurveEditRequested: (String, String, Long) -> Unit,
    private val onPathPreviewTransformChanged: (String, Transform3D) -> Unit
) : LinearLayout(context) {
    private val title = TextView(context)
    private val stateRow = LinearLayout(context)
    private val timeLabel = TextView(context)
    private val seekBar = SeekBar(context)
    private val frameLabel = TextView(context)
    private val frameSettingsRow = LinearLayout(context)
    private val stateButtons = mutableListOf<Button>()
    private var currentTimeMs = 0L
    private var sceneDurationMs = 1_000L
    private var globalFps: Int? = 60
    private val fpsButton = Button(context)

    init {
        orientation = VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setBackgroundColor(Color.rgb(20, 27, 40))
        title.setTextColor(Color.WHITE)
        title.textSize = 12f
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, dp(24)))

        stateRow.orientation = HORIZONTAL
        stateRow.gravity = Gravity.CENTER_VERTICAL
        addView(stateRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))

        val controls = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val addState = Button(context).apply {
            text = "+ State"
            setOnClickListener { showCreateStateDialog() }
        }
        val addKey = Button(context).apply {
            text = "+ Key"
            setOnClickListener { captureKeyframe() }
        }
        val play = Button(context).apply {
            text = "Play"
            setOnClickListener { onPlayRequested() }
        }
        val pause = Button(context).apply {
            text = "Pause"
            setOnClickListener { onPauseRequested() }
        }
        val stop = Button(context).apply {
            text = "Stop"
            setOnClickListener { onStopRequested() }
        }
        val curve = Button(context).apply {
            text = "Curve"
            setOnClickListener { editNearestKeyframeCurve() }
        }
        val path = Button(context).apply {
            text = "Path"
            setOnClickListener { showPathMotionDialog() }
        }
        fpsButton.apply {
            isAllCaps = false
            setOnClickListener { cycleGlobalFps() }
        }
        listOf(addState, addKey, curve, path, play, pause, stop, fpsButton).forEach {
            controls.addView(it, LayoutParams(0, dp(40), 1f))
        }
        updateFpsButton()
        addView(controls, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))

        timeLabel.setTextColor(Color.LTGRAY)
        timeLabel.textSize = 11f
        addView(timeLabel, LayoutParams(LayoutParams.MATCH_PARENT, dp(20)))
        seekBar.max = 1_000
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                currentTimeMs = sceneDurationMs * progress / 1_000L
                updateTimeLabel()
                onPlayheadChanged(currentTimeMs)
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        addView(seekBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(28)))
        frameLabel.setTextColor(Color.LTGRAY)
        frameLabel.textSize = 10f
        addView(frameLabel, LayoutParams(LayoutParams.MATCH_PARENT, dp(18)))
        frameSettingsRow.orientation = HORIZONTAL
        val frameScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = true
            addView(frameSettingsRow, LayoutParams(LayoutParams.WRAP_CONTENT, dp(42)))
        }
        addView(frameScroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
        refresh()
    }

    fun refresh() {
        val shapeId = session.selectedShape()
        val states = session.statesForSelectedShape()
        title.text = if (shapeId == null) "SHAPE TIMELINE • Select a Shape" else "SHAPE TIMELINE • ${shapeId.take(18)}"
        stateRow.removeAllViews()
        stateButtons.clear()
        states.forEach { state ->
            val button = Button(context).apply {
                text = state.stateId
                isAllCaps = false
                setOnClickListener {
                    session.selectState(state.shapeId, state.stateId)
                    refresh()
                    onPlayheadChanged(currentTimeMs)
                }
            }
            stateRow.addView(button, LayoutParams(dp(56), dp(38)))
            stateButtons.add(button)
        }
        val activeId = shapeId?.let(session::activeStateForShape)
        states.forEachIndexed { index, state ->
            stateButtons.getOrNull(index)?.alpha = if (state.stateId == activeId) 1f else 0.55f
        }
        val project = session.projectData()
        val activeStates = project.states.filter { state ->
            project.activeStateByShape[state.shapeId] == state.stateId
        }
        sceneDurationMs = (activeStates.maxOfOrNull { it.durationMs } ?: 1_000L).coerceAtLeast(1L)
        val active = states.firstOrNull { it.stateId == activeId }
        if (active != null) {
            currentTimeMs = currentTimeMs.coerceIn(0L, sceneDurationMs)
            seekBar.progress = (currentTimeMs * 1_000L / sceneDurationMs).toInt()
            frameLabel.text = "Tap a Frame segment to edit its FPS and Smoothness."
            renderFrameSettings(shapeId!!, active)
        } else {
            currentTimeMs = currentTimeMs.coerceIn(0L, sceneDurationMs)
            seekBar.progress = (currentTimeMs * 1_000L / sceneDurationMs).toInt()
            frameLabel.text = "No State yet — create one for this Shape."
            frameSettingsRow.removeAllViews()
        }
        updateTimeLabel()
    }

    /** Updates the shared scene playhead without generating a user-seek callback. */
    fun setPlaybackTime(timeMs: Long) {
        currentTimeMs = timeMs.coerceIn(0L, sceneDurationMs)
        seekBar.progress = (currentTimeMs * 1_000L / sceneDurationMs).toInt()
        updateTimeLabel()
    }

    private fun editNearestKeyframeCurve() {
        val shapeId = session.selectedShape() ?: return
        val stateId = session.activeStateForShape(shapeId) ?: return
        val state = session.statesForSelectedShape().firstOrNull { it.stateId == stateId } ?: return
        val keyframe = state.keyframes.minByOrNull { kotlin.math.abs(it.timeMs - currentTimeMs) }
        if (keyframe == null) {
            Toast.makeText(context, "Add a keyframe first, then select its time.", Toast.LENGTH_SHORT).show()
            return
        }
        onCurveEditRequested(shapeId, stateId, keyframe.timeMs)
    }

    private fun renderFrameSettings(shapeId: String, state: com.crafts3d.ph.animation.ShapeAnimationStateSnapshot) {
        frameSettingsRow.removeAllViews()
        state.frames.forEach { frame ->
            val fpsText = when (frame.fps.mode) {
                FrameFpsMode.INHERIT_GLOBAL -> "Global"
                FrameFpsMode.AUTO_DISPLAY -> "Auto"
                FrameFpsMode.MANUAL -> "${frame.fps.manualFps} FPS"
            }
            val button = Button(context).apply {
                isAllCaps = false
                text = "F${frame.frameNumber} • $fpsText • S ${"%.2f".format(java.util.Locale.US, frame.smoothness)}"
                setOnClickListener { showFrameSettingsDialog(shapeId, state.stateId, frame) }
            }
            frameSettingsRow.addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, dp(40)).apply {
                marginEnd = dp(4)
            })
        }
    }

    private fun showFrameSettingsDialog(
        shapeId: String,
        stateId: String,
        frame: com.crafts3d.ph.animation.AnimationFrameSegment
    ) {
        val fields = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val modeSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("INHERIT_GLOBAL", "AUTO_DISPLAY", "MANUAL")
            )
            setSelection(when (frame.fps.mode) {
                FrameFpsMode.INHERIT_GLOBAL -> 0
                FrameFpsMode.AUTO_DISPLAY -> 1
                FrameFpsMode.MANUAL -> 2
            })
        }
        val manualFps = EditText(context).apply {
            hint = "Manual FPS (1–240)"
            inputType = 2
            setText((frame.fps.manualFps ?: 60).toString())
        }
        val smoothness = EditText(context).apply {
            hint = "Smoothness (0.0–2.0)"
            inputType = 8194
            setText(frame.smoothness.toString())
        }
        fields.addView(TextView(context).apply { text = "Frame FPS mode" })
        fields.addView(modeSpinner)
        fields.addView(manualFps)
        fields.addView(TextView(context).apply { text = "Smoothness multiplier" })
        fields.addView(smoothness)
        AlertDialog.Builder(context)
            .setTitle("FRAME [${frame.frameNumber}] Settings")
            .setView(fields)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val mode = when (modeSpinner.selectedItemPosition) {
                    1 -> FrameFpsMode.AUTO_DISPLAY
                    2 -> FrameFpsMode.MANUAL
                    else -> FrameFpsMode.INHERIT_GLOBAL
                }
                val fpsValue = if (mode == FrameFpsMode.MANUAL) {
                    manualFps.text.toString().toIntOrNull()
                } else null
                val smoothnessValue = smoothness.text.toString().toFloatOrNull() ?: Float.NaN
                val settings = FrameFpsSettings(mode, fpsValue)
                if (session.updateFrameSettings(shapeId, stateId, frame.frameNumber, settings, smoothnessValue)) {
                    refresh()
                    onPlayheadChanged(currentTimeMs)
                } else {
                    Toast.makeText(context, "Invalid Frame settings. FPS must be 1–240 and Smoothness 0.0–2.0.", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    /**
     * Edits Path Motion owned by the currently selected Shape + active State only.
     * Creating a path never changes Scene membership or another Shape's track.
     */
    private fun showPathMotionDialog() {
        val shapeId = session.selectedShape() ?: run {
            Toast.makeText(context, "Select a Shape first.", Toast.LENGTH_SHORT).show()
            return
        }
        val stateId = session.activeStateForShape(shapeId) ?: run {
            Toast.makeText(context, "Create/select a State for this Shape first.", Toast.LENGTH_SHORT).show()
            return
        }
        val existing = session.pathMotionTrack(shapeId, stateId)
        val previewBaseTransform = transformProvider(shapeId) ?: Transform3D()
        // Track the last preview pose so dismissal never overwrites a newer external transform.
        var lastPreviewTransform: Transform3D? = null
        val current = previewBaseTransform.position
        val initialEnd = existing?.path?.points?.lastOrNull()?.position
            ?: Vector3(current.x, current.y, current.z - 5f)
        val fields = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        fun numberField(hintText: String, value: String, decimal: Boolean = true) =
            EditText(context).apply {
                hint = hintText
                inputType = if (decimal) 8194 else 2
                setText(value)
            }
        val duration = numberField("Duration (seconds)", ((existing?.settings?.durationMs ?: 10_000L) / 1_000.0).toString())
        val fpsMode = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
                listOf("INHERIT_GLOBAL", "AUTO_DISPLAY", "MANUAL"))
            setSelection(when (existing?.settings?.fps?.mode ?: FrameFpsMode.INHERIT_GLOBAL) {
                FrameFpsMode.INHERIT_GLOBAL -> 0
                FrameFpsMode.AUTO_DISPLAY -> 1
                FrameFpsMode.MANUAL -> 2
            })
        }
        val manualFps = numberField("Manual FPS (1–240)", (existing?.settings?.fps?.manualFps ?: 30).toString(), false)
        val smoothness = numberField("Smoothness (0.0–2.0)", (existing?.settings?.smoothness ?: 1f).toString())
        val editablePoints = (existing?.path?.points ?: listOf(
            BezierPathPoint(current),
            BezierPathPoint(initialEnd)
        )).toMutableList()
        var selectedPointIndex = editablePoints.lastIndex
        val pointSpinner = Spinner(context)
        fun pointLabel(index: Int) = "Point ${index + 1}"
        fun refreshPointChoices() {
            pointSpinner.adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                editablePoints.indices.map(::pointLabel)
            )
            selectedPointIndex = selectedPointIndex.coerceIn(0, editablePoints.lastIndex)
            pointSpinner.setSelection(selectedPointIndex)
        }
        val pointX = numberField("Point X", editablePoints[selectedPointIndex].position.x.toString())
        val pointY = numberField("Point Y", editablePoints[selectedPointIndex].position.y.toString())
        val pointZ = numberField("Point Z", editablePoints[selectedPointIndex].position.z.toString())
        val inX = numberField("Incoming handle X (offset)", editablePoints[selectedPointIndex].incomingHandle.x.toString())
        val inY = numberField("Incoming handle Y (offset)", editablePoints[selectedPointIndex].incomingHandle.y.toString())
        val inZ = numberField("Incoming handle Z (offset)", editablePoints[selectedPointIndex].incomingHandle.z.toString())
        val outX = numberField("Outgoing handle X (offset)", editablePoints[selectedPointIndex].outgoingHandle.x.toString())
        val outY = numberField("Outgoing handle Y (offset)", editablePoints[selectedPointIndex].outgoingHandle.y.toString())
        val outZ = numberField("Outgoing handle Z (offset)", editablePoints[selectedPointIndex].outgoingHandle.z.toString())
        fun showPoint(index: Int) {
            selectedPointIndex = index.coerceIn(0, editablePoints.lastIndex)
            val point = editablePoints[selectedPointIndex]
            pointX.setText(point.position.x.toString())
            pointY.setText(point.position.y.toString())
            pointZ.setText(point.position.z.toString())
            inX.setText(point.incomingHandle.x.toString())
            inY.setText(point.incomingHandle.y.toString())
            inZ.setText(point.incomingHandle.z.toString())
            outX.setText(point.outgoingHandle.x.toString())
            outY.setText(point.outgoingHandle.y.toString())
            outZ.setText(point.outgoingHandle.z.toString())
            pointSpinner.setSelection(selectedPointIndex)
        }
        fun storeSelectedPoint(): Boolean {
            val values = listOf(pointX, pointY, pointZ, inX, inY, inZ, outX, outY, outZ)
                .map { it.text.toString().toFloatOrNull() ?: Float.NaN }
            if (values.any { !it.isFinite() }) return false
            editablePoints[selectedPointIndex] = BezierPathPoint(
                Vector3(values[0], values[1], values[2]),
                Vector3(values[3], values[4], values[5]),
                Vector3(values[6], values[7], values[8])
            )
            return true
        }
        pointSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position != selectedPointIndex && storeSelectedPoint()) showPoint(position)
            }
        }
        val pointActions = LinearLayout(context).apply { orientation = HORIZONTAL }
        val addPoint = Button(context).apply {
            text = "+ Point"
            setOnClickListener {
                if (!storeSelectedPoint()) {
                    Toast.makeText(context, "Enter valid point and handle values first.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val last = editablePoints.last().position
                editablePoints.add(BezierPathPoint(Vector3(last.x, last.y, last.z - 2f)))
                selectedPointIndex = editablePoints.lastIndex
                refreshPointChoices()
                showPoint(selectedPointIndex)
            }
        }
        val removePoint = Button(context).apply {
            text = "Remove Point"
            setOnClickListener {
                if (editablePoints.size <= 2) {
                    Toast.makeText(context, "A Bezier path needs at least 2 points.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                editablePoints.removeAt(selectedPointIndex)
                selectedPointIndex = (selectedPointIndex - 1).coerceAtLeast(0)
                refreshPointChoices()
                showPoint(selectedPointIndex)
            }
        }
        pointActions.addView(addPoint, LayoutParams(0, dp(40), 1f))
        pointActions.addView(removePoint, LayoutParams(0, dp(40), 1f))
        val loop = android.widget.CheckBox(context).apply {
            text = "Loop Path"
            isChecked = existing?.attachment?.loop ?: false
        }
        val reverse = android.widget.CheckBox(context).apply {
            text = "Reverse Direction"
            isChecked = existing?.attachment?.reverse ?: false
        }
        val follow = android.widget.CheckBox(context).apply {
            text = "Follow Path Orientation"
            isChecked = existing?.followOrientation ?: false
        }
        val groundOffset = numberField("Ground contact offset", (existing?.attachment?.groundContactOffset ?: 0f).toString())
        val previewLabel = TextView(context).apply {
            text = "Preview: move the slider to inspect this Shape-State path."
            setTextColor(Color.LTGRAY)
        }
        val previewSeek = SeekBar(context).apply { max = 1_000; progress = 0 }
        fun updatePathPreview(progress: Int) {
            if (!storeSelectedPoint()) {
                previewLabel.text = "Preview paused • enter valid point and handle values."
                return
            }
            val seconds = duration.text.toString().toDoubleOrNull()
            val smoothValue = smoothness.text.toString().toFloatOrNull()
            val ground = groundOffset.text.toString().toFloatOrNull()
            val durationValue = seconds?.takeIf { it.isFinite() && it in 0.001..86_400.0 }?.let { (it * 1_000.0).toLong() }
            if (durationValue == null || smoothValue == null || !smoothValue.isFinite() || smoothValue !in 0f..2f || ground == null || !ground.isFinite()) {
                previewLabel.text = "Preview paused • check duration, smoothness and ground offset."
                return
            }
            val previewPath = (existing?.path ?: BezierMotionPath(
                name = "${shapeId.take(12)} Path",
                points = editablePoints.toList()
            )).copy(points = editablePoints.toList())
            val previewAttachment = (existing?.attachment ?: PathMotionAttachment(shapeId, previewPath.id)).copy(
                cameraId = shapeId, pathId = previewPath.id, loop = loop.isChecked,
                reverse = reverse.isChecked, groundContactOffset = ground
            )
            val previewSettings = PathMotionTimelineSettings(
                durationValue,
                FrameFpsSettings(
                    when (fpsMode.selectedItemPosition) {
                        1 -> FrameFpsMode.AUTO_DISPLAY
                        2 -> FrameFpsMode.MANUAL
                        else -> FrameFpsMode.INHERIT_GLOBAL
                    },
                    if (fpsMode.selectedItemPosition == 2) manualFps.text.toString().toIntOrNull() else null
                ),
                smoothValue
            )
            val sample = PathMotionEvaluator.evaluateAtTime(
                previewPath, previewAttachment, durationValue * progress / 1_000L, previewSettings
            )
            previewLabel.text = sample?.let {
                // Use the same transform blending rules as global playback so the scrub preview
                // also respects Follow Orientation and the path's rotation offset.
                val previewTrack = ShapeStatePathMotionTrack(
                    shapeId = shapeId,
                    stateId = stateId,
                    path = previewPath,
                    attachment = previewAttachment,
                    settings = previewSettings,
                    followOrientation = follow.isChecked
                )
                val previewTransform = previewTrack.blendTransform(previewBaseTransform, it)
                val previewPosition = previewTransform.position
                lastPreviewTransform = previewTransform
                onPathPreviewTransformChanged(shapeId, previewTransform)
                "LIVE VIEWPORT PREVIEW ${progress / 10}% • X ${"%.3f".format(java.util.Locale.US, previewPosition.x)}  Y ${"%.3f".format(java.util.Locale.US, previewPosition.y)}  Z ${"%.3f".format(java.util.Locale.US, previewPosition.z)}"
            } ?: run {
                lastPreviewTransform = previewBaseTransform
                onPathPreviewTransformChanged(shapeId, previewBaseTransform)
                "Preview unavailable • adjust path points and handles."
            }
        }
        previewSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) updatePathPreview(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        fields.addView(TextView(context).apply { text = "PATH MOTION • $shapeId / State $stateId" })
        fields.addView(duration)
        fields.addView(TextView(context).apply { text = "Path FPS mode" })
        fields.addView(fpsMode)
        fields.addView(manualFps)
        fields.addView(smoothness)
        fields.addView(TextView(context).apply { text = "Bezier control points • select a point to edit" })
        refreshPointChoices()
        fields.addView(pointSpinner)
        fields.addView(pointActions)
        fields.addView(pointX); fields.addView(pointY); fields.addView(pointZ)
        fields.addView(TextView(context).apply { text = "Incoming handle offset" })
        fields.addView(inX); fields.addView(inY); fields.addView(inZ)
        fields.addView(TextView(context).apply { text = "Outgoing handle offset" })
        fields.addView(outX); fields.addView(outY); fields.addView(outZ)
        fields.addView(TextView(context).apply { text = "Path Preview • scrub to inspect evaluated position" })
        fields.addView(previewLabel)
        fields.addView(previewSeek)
        fields.addView(loop); fields.addView(reverse); fields.addView(follow); fields.addView(groundOffset)
        // Do not move the Shape when the dialog opens; preview starts only after user scrubbing.
        val pathDialog = AlertDialog.Builder(context)
            .setTitle(if (existing == null) "Create Shape Path" else "Edit Shape Path")
            .setView(ScrollView(context).apply { addView(fields) })
            .setNegativeButton("Cancel", null)
            .setNeutralButton(if (existing == null) " " else "Remove") { _, _ ->
                if (existing != null) {
                    session.removePathMotionTrack(shapeId, stateId)
                    refresh()
                    onPlayheadChanged(currentTimeMs)
                }
            }
            .setPositiveButton("Apply") { _, _ ->
                val durationMs = ((duration.text.toString().toDoubleOrNull() ?: Double.NaN) * 1_000.0)
                    .takeIf { it.isFinite() && it in 1.0..86_400_000.0 }?.toLong()
                val mode = when (fpsMode.selectedItemPosition) {
                    1 -> FrameFpsMode.AUTO_DISPLAY
                    2 -> FrameFpsMode.MANUAL
                    else -> FrameFpsMode.INHERIT_GLOBAL
                }
                val manual = if (mode == FrameFpsMode.MANUAL) manualFps.text.toString().toIntOrNull() else null
                val smooth = smoothness.text.toString().toFloatOrNull() ?: Float.NaN
                val pointsValid = storeSelectedPoint()
                val offset = groundOffset.text.toString().toFloatOrNull() ?: Float.NaN
                val fps = FrameFpsSettings(mode, manual)
                if (durationMs == null || !fps.isValid() || !smooth.isFinite() || smooth !in 0f..2f ||
                    !pointsValid || editablePoints.size !in 2..BezierMotionPath.MAX_PATH_POINTS || !offset.isFinite()
                ) {
                    Toast.makeText(context, "Invalid Path Motion settings.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val path = existing?.path?.copy(points = editablePoints.toList()) ?: BezierMotionPath(
                    name = "${shapeId.take(12)} Path",
                    points = editablePoints.toList()
                )
                val attachment = (existing?.attachment ?: PathMotionAttachment(shapeId, path.id)).copy(
                    cameraId = shapeId,
                    pathId = path.id,
                    loop = loop.isChecked,
                    reverse = reverse.isChecked,
                    groundContactOffset = offset
                )
                val track = ShapeStatePathMotionTrack(
                    shapeId = shapeId,
                    stateId = stateId,
                    path = path,
                    attachment = attachment,
                    settings = PathMotionTimelineSettings(durationMs, fps, smooth),
                    followOrientation = follow.isChecked
                )
                if (session.setPathMotionTrack(track)) {
                    refresh()
                    onPlayheadChanged(currentTimeMs)
                    Toast.makeText(context, "Path Motion saved for $shapeId / State $stateId.", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Could not save Path Motion.", Toast.LENGTH_LONG).show()
                }
            }
            .create()
        pathDialog.setOnDismissListener {
            // Restore only if the Scene still contains our last preview pose. If another system
            // changed this Shape while the dialog was open, preserve that newer transform.
            val lastPreview = lastPreviewTransform
            if (lastPreview != null && transformProvider(shapeId) == lastPreview) {
                onPathPreviewTransformChanged(shapeId, previewBaseTransform)
            }
        }
        pathDialog.show()
    }

    fun setGlobalFps(fps: Int?) {
        require(fps == null || fps in 24..120 && fps in listOf(24, 30, 60, 90, 120))
        globalFps = fps
        updateFpsButton()
    }

    private fun cycleGlobalFps() {
        globalFps = when (globalFps) {
            24 -> 30
            30 -> 60
            60 -> 90
            90 -> 120
            120 -> null
            else -> 24
        }
        updateFpsButton()
        onGlobalFpsChanged(globalFps)
    }

    private fun updateFpsButton() {
        fpsButton.text = if (globalFps == null) "FPS: Auto" else "FPS: $globalFps"
    }

    private fun showCreateStateDialog() {
        if (session.selectedShape() == null) {
            title.text = "Select a Shape before creating a State."
            return
        }
        val fields = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val frameCount = EditText(context).apply {
            hint = "Frame segments (e.g. 2)"
            inputType = 2
            setText("2")
        }
        val durationSeconds = EditText(context).apply {
            hint = "Total duration in seconds"
            inputType = 8194
            setText("60")
        }
        fields.addView(frameCount)
        fields.addView(durationSeconds)
        AlertDialog.Builder(context)
            .setTitle("Create Shape State")
            .setView(fields)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                val count = frameCount.text.toString().toIntOrNull() ?: return@setPositiveButton
                val seconds = durationSeconds.text.toString().toDoubleOrNull() ?: return@setPositiveButton
                val millis = (seconds * 1_000.0).takeIf { it.isFinite() && it in 1.0..86_400_000.0 }
                    ?.toLong() ?: return@setPositiveButton
                val created = session.createNextState(count, millis)
                if (created != null) {
                    currentTimeMs = 0L
                    refresh()
                    onPlayheadChanged(0L)
                }
            }
            .show()
    }

    private fun captureKeyframe() {
        val shapeId = session.selectedShape() ?: return
        val stateId = session.activeStateForShape(shapeId) ?: return
        val transform = transformProvider(shapeId) ?: return
        session.addKeyframe(shapeId, stateId, currentTimeMs, transform)
        refresh()
    }

    private fun updateTimeLabel() {
        timeLabel.text = "GLOBAL PLAYHEAD  ${formatTime(currentTimeMs)} / ${formatTime(sceneDurationMs)}"
    }

    private fun formatTime(ms: Long): String = String.format(
        java.util.Locale.US, "%d:%02d.%03d", ms / 60_000L, (ms / 1_000L) % 60L, ms % 1_000L
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
