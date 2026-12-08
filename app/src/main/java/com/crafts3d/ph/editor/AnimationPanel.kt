package com.crafts3d.ph.editor

import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.Toast
import com.crafts3d.ph.animation.AnimationStateSnapshot

/**
 * Animation System dock: 30dp tools row plus 60dp playback/state row.
 * Total dock height is 90dp.
 */
class AnimationPanel(
    context: Context,
    onAddKeyframe: (String, Int, Int, Int) -> Boolean = { _, _, _, _ -> true },
    onDeleteKeyframe: (String, Int) -> Boolean = { _, _ -> true },
    onFrameChanged: (String, Int) -> Unit = { _, _ -> },
    onFrameRangeChanged: (String, Int, Int) -> Unit = { _, _, _ -> },
    onUndoRequested: (String) -> AnimationStateSnapshot? = { null },
    onRedoRequested: (String) -> AnimationStateSnapshot? = { null },
    onCopyRequested: (String, Int, Int) -> AnimationStateSnapshot? = { _, _, _ -> null }
) : VBoxContainer(context) {
    private lateinit var playbackTimelinePanel: TimelinePanel
    private val playbackHandler = Handler(Looper.getMainLooper())
    private var isPlaying = false
    private var playingStateId: String? = null
    private val playbackFrameDelayMs = 33L

    private val playbackTick = object : Runnable {
        override fun run() {
            if (!isPlaying) return
            val timeline = playbackTimelinePanel.activeTimelineSnapshot()
            if (timeline == null || timeline.stateId != playingStateId) {
                stopPlayback()
                return
            }
            if (timeline.currentFrame >= timeline.endFrame) {
                stopPlayback()
                return
            }
            playbackTimelinePanel.setActiveFrame(timeline.currentFrame + 1, timeline.stateId)
            if (isPlaying) playbackHandler.postDelayed(this, playbackFrameDelayMs)
        }
    }

    /** Stops the timer and leaves the playhead on its current frame. */
    fun stopPlayback() {
        isPlaying = false
        playingStateId = null
        playbackHandler.removeCallbacks(playbackTick)
    }

    private fun handlePlaybackAction(action: PlaybackAction) {
        val timeline = playbackTimelinePanel.activeTimelineSnapshot()
        if (timeline == null) {
            Toast.makeText(context, "Add or select a State first.", Toast.LENGTH_SHORT).show()
            return
        }
        when (action) {
            PlaybackAction.PLAY -> {
                stopPlayback()
                if (timeline.currentFrame >= timeline.endFrame) {
                    playbackTimelinePanel.setActiveFrame(timeline.startFrame, timeline.stateId)
                }
                playingStateId = timeline.stateId
                isPlaying = true
                playbackHandler.postDelayed(playbackTick, playbackFrameDelayMs)
            }
            PlaybackAction.PAUSE -> stopPlayback()
            PlaybackAction.GO_TO_START -> {
                stopPlayback()
                playbackTimelinePanel.setActiveFrame(timeline.startFrame, timeline.stateId)
            }
            PlaybackAction.STEP_BACK -> {
                stopPlayback()
                playbackTimelinePanel.setActiveFrame(
                    (timeline.currentFrame - 1).coerceAtLeast(timeline.startFrame),
                    timeline.stateId
                )
            }
            PlaybackAction.STEP_FORWARD -> {
                stopPlayback()
                playbackTimelinePanel.setActiveFrame(
                    (timeline.currentFrame + 1).coerceAtMost(timeline.endFrame),
                    timeline.stateId
                )
            }
            PlaybackAction.GO_TO_END -> {
                stopPlayback()
                playbackTimelinePanel.setActiveFrame(timeline.endFrame, timeline.stateId)
            }
        }
    }

    override fun onDetachedFromWindow() {
        stopPlayback()
        super.onDetachedFromWindow()
    }
    init {
        gravity = Gravity.TOP
        clipChildren = false
        clipToPadding = false

        val playAndTime = PlayAndTime(context, ::handlePlaybackAction)
        playbackTimelinePanel = playAndTime.timelinePanel
        playbackTimelinePanel.onAddKeyframeRequested = onAddKeyframe
        playbackTimelinePanel.onDeleteKeyframeRequested = onDeleteKeyframe
        playbackTimelinePanel.onFrameChanged = onFrameChanged
        playbackTimelinePanel.onFrameRangeChanged = onFrameRangeChanged
        val toolsRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            addView(
                AnimationTools(
                    context,
                    onUndoClick = {
                        val stateId = playAndTime.timelinePanel.activeTimelineSnapshot()?.stateId
                        val restored = stateId?.let(onUndoRequested)
                        if (restored != null) {
                            playAndTime.timelinePanel.applyAnimationSnapshot(restored)
                            Toast.makeText(context, "Undo applied", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Nothing to undo in this State.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onRedoClick = {
                        val stateId = playAndTime.timelinePanel.activeTimelineSnapshot()?.stateId
                        val restored = stateId?.let(onRedoRequested)
                        if (restored != null) {
                            playAndTime.timelinePanel.applyAnimationSnapshot(restored)
                            Toast.makeText(context, "Redo applied", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Nothing to redo in this State.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onStartClick = { playAndTime.timelinePanel.promptFrameEdit(true) },
                    onEndClick = { playAndTime.timelinePanel.promptFrameEdit(false) },
                    onCopyClick = {
                        val timeline = playAndTime.timelinePanel.activeTimelineSnapshot()
                        val sourceFrame = playAndTime.timelinePanel.activeSelectedKeyframe()
                        if (timeline == null || sourceFrame == null) {
                            Toast.makeText(context, "Tap a keyframe diamond to select it first.", Toast.LENGTH_SHORT).show()
                        } else {
                            val input = EditText(context).apply {
                                inputType = InputType.TYPE_CLASS_NUMBER
                                setSingleLine(true)
                                setText((sourceFrame + 1).coerceAtMost(timeline.endFrame).toString())
                                selectAll()
                            }
                            AlertDialog.Builder(context)
                                .setTitle("Copy Keyframe")
                                .setMessage("Copy keyframes from frame $sourceFrame to:")
                                .setView(input)
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Copy") { _, _ ->
                                    val targetFrame = input.text.toString().toIntOrNull()
                                    if (targetFrame == null) {
                                        Toast.makeText(context, "Enter a valid target frame.", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val copied = onCopyRequested(timeline.stateId, sourceFrame, targetFrame)
                                        if (copied != null) {
                                            playAndTime.timelinePanel.applyAnimationSnapshot(copied)
                                            Toast.makeText(context, "Keyframe copied to frame $targetFrame.", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Copy failed. Check the frame range and make sure the target has no existing keyframe.", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                                .show()
                        }
                    },
                    onDeleteClick = { playAndTime.timelinePanel.deleteSelectedKeyframe() },
                    onAddKeyframeClick = { playAndTime.timelinePanel.addKeyframeToActiveTimeline() }
                ),
                LayoutParams(LayoutParams.MATCH_PARENT, dp(30))
            )
        }
        addView(toolsRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))

        val playAndTimeRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(
                playAndTime,
                LayoutParams(LayoutParams.MATCH_PARENT, dp(60))
            )
        }
        addView(playAndTimeRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(60)))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
