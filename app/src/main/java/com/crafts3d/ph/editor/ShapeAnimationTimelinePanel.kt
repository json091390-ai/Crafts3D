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
    private val onPlayheadChanged: (Long) -> Unit
) : LinearLayout(context) {
    private val title = TextView(context)
    private val stateRow = LinearLayout(context)
    private val timeLabel = TextView(context)
    private val seekBar = SeekBar(context)
    private val frameLabel = TextView(context)
    private val stateButtons = mutableListOf<Button>()
    private var currentTimeMs = 0L
    private var selectedDurationMs = 1_000L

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
        controls.addView(addState, LayoutParams(0, dp(40), 1f))
        controls.addView(addKey, LayoutParams(0, dp(40), 1f))
        addView(controls, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))

        timeLabel.setTextColor(Color.LTGRAY)
        timeLabel.textSize = 11f
        addView(timeLabel, LayoutParams(LayoutParams.MATCH_PARENT, dp(20)))
        seekBar.max = 1_000
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                currentTimeMs = selectedDurationMs * progress / 1_000L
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
                    selectedDurationMs = state.durationMs.coerceAtLeast(1L)
                    currentTimeMs = currentTimeMs.coerceIn(0L, selectedDurationMs)
                    seekBar.progress = (currentTimeMs * 1_000L / selectedDurationMs).toInt()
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
        val active = states.firstOrNull { it.stateId == activeId }
        if (active != null) {
            selectedDurationMs = active.durationMs.coerceAtLeast(1L)
            currentTimeMs = currentTimeMs.coerceIn(0L, selectedDurationMs)
            seekBar.progress = (currentTimeMs * 1_000L / selectedDurationMs).toInt()
            frameLabel.text = active.frames.joinToString("   ") {
                "FRAME [${it.frameNumber}] ${formatTime(it.startTimeMs)}–${formatTime(it.endTimeMs)}"
            }
        } else {
            selectedDurationMs = 1_000L
            currentTimeMs = 0L
            seekBar.progress = 0
            frameLabel.text = "No State yet — create one for this Shape."
        }
        updateTimeLabel()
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
                    selectedDurationMs = created.durationMs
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
        timeLabel.text = "PLAYHEAD  ${formatTime(currentTimeMs)} / ${formatTime(selectedDurationMs)}"
    }

    private fun formatTime(ms: Long): String = String.format(
        java.util.Locale.US, "%d:%02d.%03d", ms / 60_000L, (ms / 1_000L) % 60L, ms % 1_000L
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
