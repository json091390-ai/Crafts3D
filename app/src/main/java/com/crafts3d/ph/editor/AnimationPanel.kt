package com.crafts3d.ph.editor

import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.Toast
import com.crafts3d.ph.animation.AnimationStateSnapshot

/** Animation System dock: 30dp tools row plus 60dp playback/state row. */
class AnimationPanel(
    context: Context,
    onAddKeyframe: (String, Int, Int, Int) -> Boolean = { _, _, _, _ -> true },
    onDeleteKeyframe: (String, Int) -> Boolean = { _, _ -> true },
    onDeleteState: (String) -> Boolean = { _ -> false },
    onFrameChanged: (String, Int) -> Unit = { _, _ -> },
    onFrameRangeChanged: (String, Int, Int) -> Unit = { _, _, _ -> },
    onUndoRequested: (String) -> AnimationStateSnapshot? = { null },
    onRedoRequested: (String) -> AnimationStateSnapshot? = { null },
    onCopyRequested: (String, Int, Int) -> AnimationStateSnapshot? = { _, _, _ -> null },
    private val onRecordToggle: (Boolean) -> Unit = {},
    private val onInterpolationClick: () -> Unit = {},
    private val onPathMotionClick: () -> Unit = {}
) : VBoxContainer(context) {
    private lateinit var playbackTimelinePanel: TimelinePanel
    private lateinit var animationTools: AnimationTools
    private lateinit var toolsScroll: HorizontalScrollView
    private val playbackHandler = Handler(Looper.getMainLooper())
    private var isPlaying = false
    private var loopEnabled = false
    private var sequenceModeEnabled = false
    private var recordEnabled = false
    private var playingStateId: String? = null
    private val playbackFrameClock = PlaybackFrameClock()

    private val playbackTick = object : Runnable {
        override fun run() {
            if (!isPlaying) return
            val timeline = playbackTimelinePanel.activeTimelineSnapshot()
            if (timeline == null || timeline.stateId != playingStateId) {
                stopPlayback()
                return
            }

            val framesDue = playbackFrameClock.consumeFrames(SystemClock.elapsedRealtimeNanos())
            if (framesDue > 0 && !advancePlaybackFrames(framesDue)) {
                stopPlayback()
                return
            }
            if (isPlaying) {
                playbackHandler.postDelayed(this, playbackFrameClock.delayUntilNextFrameMs())
            }
        }
    }

    /** Active State plus the selected keyframe (or playhead) for interpolation editing. */
    fun activeInterpolationTarget(): Pair<String, Int>? =
        playbackTimelinePanel.activeTimelineSnapshot()?.let { timeline ->
            timeline.stateId to (playbackTimelinePanel.activeSelectedKeyframe() ?: timeline.currentFrame)
        }

    /** Current State and playhead used by automatic transform recording. */
    fun activeRecordingTarget(): Pair<String, Int>? =
        playbackTimelinePanel.activeTimelineSnapshot()?.let { it.stateId to it.currentFrame }

    /** Returns the selected timeline and playhead for project persistence. */
    fun activeTimelineSnapshot(): TimelinePlaybackSnapshot? =
        playbackTimelinePanel.activeTimelineSnapshot()

    /** Restores the State rows and selected playhead after a project has loaded. */
    fun restoreAnimationStates(
        snapshots: List<AnimationStateSnapshot>,
        activeStateId: String?,
        activeFrame: Int?
    ) {
        stopPlayback()
        recordEnabled = false
        animationTools.setRecordEnabled(false)
        onRecordToggle(false)
        playbackTimelinePanel.restoreStates(snapshots, activeStateId, activeFrame)
    }

    /** Updates embedded imported animation source markers across the State timeline panel. */
    fun setImportedAnimationKeyframes(frames: Collection<Int>) {
        playbackTimelinePanel.setImportedAnimationKeyframes(frames)
    }

    /** True only for the State that owns the embedded imported glTF clip. */
    fun isImportedAnimationState(stateId: String): Boolean =
        playbackTimelinePanel.isImportedAnimationState(stateId)

    /** True when the selected frame is a source diamond from the embedded glTF clip. */
    fun isImportedAnimationKeyframe(stateId: String, frame: Int): Boolean =
        playbackTimelinePanel.isImportedAnimationKeyframe(stateId, frame)

    /** Keep the State's cached source-marker list synchronized after deletion. */
    fun forgetImportedAnimationKeyframe(frame: Int) {
        playbackTimelinePanel.forgetImportedAnimationKeyframe(frame)
    }

    /** Stops the timer and leaves the playhead on its current frame. */
    fun stopPlayback() {
        isPlaying = false
        playingStateId = null
        playbackHandler.removeCallbacks(playbackTick)
        playbackFrameClock.stop()
    }

    /**
     * Advances by the number of frames elapsed on the monotonic playback clock.
     * Only the final frame is rendered per tick, avoiding redundant scene updates
     * when Android delivers a delayed UI callback.
     */
    private fun advancePlaybackFrames(framesToAdvance: Int): Boolean {
        var timeline = playbackTimelinePanel.activeTimelineSnapshot() ?: return false
        var stateId = timeline.stateId
        var frame = timeline.currentFrame
        var startFrame = timeline.startFrame
        var endFrame = timeline.endFrame
        var reachedEnd = false

        for (step in 0 until framesToAdvance) {
            val nextFrame = PlaybackFrameStepper.nextFrame(
                frame,
                startFrame,
                endFrame,
                loopEnabled && !sequenceModeEnabled
            )
            if (nextFrame != null) {
                frame = nextFrame
                continue
            }

            if (sequenceModeEnabled) {
                val nextStateId = playbackTimelinePanel.nextStateId(stateId)
                    ?: (if (loopEnabled) playbackTimelinePanel.firstStateId() else null)
                val nextTimeline = nextStateId?.let { playbackTimelinePanel.activateState(it) }
                if (nextTimeline != null) {
                    timeline = nextTimeline
                    stateId = timeline.stateId
                    frame = timeline.startFrame
                    startFrame = timeline.startFrame
                    endFrame = timeline.endFrame
                    continue
                }
            }

            reachedEnd = true
            break
        }

        playbackTimelinePanel.setActiveFrame(frame, stateId)
        playingStateId = stateId
        return !reachedEnd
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
                playbackFrameClock.start(SystemClock.elapsedRealtimeNanos())
                playbackHandler.postDelayed(playbackTick, playbackFrameClock.delayUntilNextFrameMs())
            }
            PlaybackAction.PAUSE -> stopPlayback()
            PlaybackAction.GO_TO_START -> {
                stopPlayback()
                playbackTimelinePanel.setActiveFrame(timeline.startFrame, timeline.stateId)
            }
            PlaybackAction.STEP_BACK -> {
                stopPlayback()
                playbackTimelinePanel.setActiveFrame((timeline.currentFrame - 1).coerceAtLeast(timeline.startFrame), timeline.stateId)
            }
            PlaybackAction.STEP_FORWARD -> {
                stopPlayback()
                playbackTimelinePanel.setActiveFrame((timeline.currentFrame + 1).coerceAtMost(timeline.endFrame), timeline.stateId)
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
        playbackTimelinePanel.onDeleteStateRequested = onDeleteState
        playbackTimelinePanel.onFrameChanged = onFrameChanged
        playbackTimelinePanel.onFrameRangeChanged = onFrameRangeChanged

        animationTools = AnimationTools(
            context,
            onUndoClick = {
                val stateId = playAndTime.timelinePanel.activeTimelineSnapshot()?.stateId
                val restored = stateId?.let(onUndoRequested)
                if (restored != null) {
                    playAndTime.timelinePanel.applyAnimationSnapshot(restored)
                    Toast.makeText(context, "Undo applied", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(context, "Nothing to undo in this State.", Toast.LENGTH_SHORT).show()
            },
            onRedoClick = {
                val stateId = playAndTime.timelinePanel.activeTimelineSnapshot()?.stateId
                val restored = stateId?.let(onRedoRequested)
                if (restored != null) {
                    playAndTime.timelinePanel.applyAnimationSnapshot(restored)
                    Toast.makeText(context, "Redo applied", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(context, "Nothing to redo in this State.", Toast.LENGTH_SHORT).show()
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
                        }.show()
                }
            },
            onDeleteClick = { playAndTime.timelinePanel.deleteSelectedKeyframe() },
            onAddKeyframeClick = { playAndTime.timelinePanel.addKeyframeToActiveTimeline() },
            onLoopClick = {
                loopEnabled = !loopEnabled
                animationTools.setLoopEnabled(loopEnabled)
                Toast.makeText(context, if (loopEnabled) "Loop playback enabled." else "Loop playback disabled.", Toast.LENGTH_SHORT).show()
            },
            onRecordClick = {
                if (playAndTime.timelinePanel.activeTimelineSnapshot() == null) {
                    Toast.makeText(context, "Add or select a State before recording.", Toast.LENGTH_SHORT).show()
                } else {
                    recordEnabled = !recordEnabled
                    animationTools.setRecordEnabled(recordEnabled)
                    onRecordToggle(recordEnabled)
                    Toast.makeText(context, if (recordEnabled) "Animation recording enabled." else "Animation recording disabled.", Toast.LENGTH_SHORT).show()
                }
            },
            onIndependentClick = {
                stopPlayback()
                sequenceModeEnabled = false
                animationTools.setSequenceMode(false)
                Toast.makeText(context, "Independent State playback selected.", Toast.LENGTH_SHORT).show()
            },
            onSequenceClick = {
                stopPlayback()
                sequenceModeEnabled = true
                animationTools.setSequenceMode(true)
                Toast.makeText(context, "Sequence playback selected: States play in order.", Toast.LENGTH_SHORT).show()
            },
            onInterpolationClick = onInterpolationClick,
            onPathMotionClick = onPathMotionClick
        )
        toolsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            addView(animationTools, android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        addView(toolsScroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))

        val playAndTimeRow = HBoxContainer(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(playAndTime, LayoutParams(LayoutParams.MATCH_PARENT, dp(60)))
        }
        addView(playAndTimeRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(60)))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}