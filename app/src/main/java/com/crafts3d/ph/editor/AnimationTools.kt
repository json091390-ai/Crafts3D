package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import com.crafts3d.ph.R

/** Centered 32dp icon toolbar row with frame-range, keyframe and playback-mode actions. */
class AnimationTools(
    context: Context,
    onUndoClick: () -> Unit,
    onRedoClick: () -> Unit,
    onStartClick: () -> Unit,
    onEndClick: () -> Unit,
    onCopyClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onAddKeyframeClick: () -> Unit,
    onLoopClick: () -> Unit = {},
    onRecordClick: () -> Unit = {},
    onIndependentClick: () -> Unit = {},
    onSequenceClick: () -> Unit = {},
    onInterpolationClick: () -> Unit = {},
    onPathMotionClick: () -> Unit = {}
) : HBoxContainer(context) {
    private lateinit var loopButton: AnimationActionButton
    private lateinit var recordButton: AnimationActionButton
    private lateinit var independentButton: AnimationActionButton
    private lateinit var sequenceButton: AnimationActionButton

    init {
        gravity = Gravity.CENTER
        val actions = listOf(
            Triple(R.drawable.ic_anim_undo, "Undo", onUndoClick),
            Triple(R.drawable.ic_anim_redo, "Redo", onRedoClick),
            Triple(R.drawable.ic_anim_start, "Set Start Frame", onStartClick),
            Triple(R.drawable.ic_anim_end, "Set End Frame", onEndClick),
            Triple(R.drawable.ic_anim_copy, "Copy Keyframe", onCopyClick),
            Triple(R.drawable.ic_anim_delete, "Delete", onDeleteClick),
            Triple(R.drawable.ic_anim_keyframe, "Add Keyframe", onAddKeyframeClick)
        )
        actions.forEach { (iconRes, description, callback) ->
            addView(AnimationActionButton(context, iconRes, description, 32, callback))
        }
        loopButton = AnimationActionButton(context, R.drawable.ic_anim_loop, "Loop", 32, onLoopClick)
        addView(loopButton)
        recordButton = AnimationActionButton(context, R.drawable.ic_anim_record, "Record", 32, onRecordClick)
        addView(recordButton)
        addView(AnimationActionButton(context, R.drawable.ic_anim_interpolation, "Interpolation Graph", 32, onInterpolationClick))
        addView(AnimationActionButton(context, R.drawable.ic_anim_path_motion, "Path Motion", 32, onPathMotionClick))
        independentButton = AnimationActionButton(context, R.drawable.ic_anim_independent, "Independent State", 32, onIndependentClick)
        addView(independentButton)
        sequenceButton = AnimationActionButton(context, R.drawable.ic_anim_sequence, "Sequence States", 32, onSequenceClick)
        addView(sequenceButton)
        setSequenceMode(false)
    }

    fun setLoopEnabled(enabled: Boolean) = loopButton.setActive(enabled)

    fun setRecordEnabled(enabled: Boolean) = recordButton.setActive(enabled)

    /** Keeps the two playback modes mutually exclusive. */
    fun setSequenceMode(enabled: Boolean) {
        independentButton.setActive(!enabled)
        sequenceButton.setActive(enabled)
    }
}