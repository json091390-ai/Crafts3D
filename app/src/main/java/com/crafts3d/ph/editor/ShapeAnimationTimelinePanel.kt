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
import com.crafts3d.ph.animation.FrameFpsMode
import com.crafts3d.ph.animation.FrameFpsSettings
import com.crafts3d.ph.animation.ShapeAnimationSession
import com.crafts3d.ph.scene.Transform3D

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
    private val onCurveEditRequested: (String, String, Long) -> Unit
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
        fpsButton.apply {
            isAllCaps = false
            setOnClickListener { cycleGlobalFps() }
        }
        listOf(addState, addKey, curve, play, pause, stop, fpsButton).forEach {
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
