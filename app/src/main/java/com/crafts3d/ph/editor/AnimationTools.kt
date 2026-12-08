package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import com.crafts3d.ph.R

/** Centered 30dp toolbar row with frame-range, keyframe-add and keyframe-delete actions. */
class AnimationTools(
    context: Context,
    onUndoClick: () -> Unit,
    onRedoClick: () -> Unit,
    onStartClick: () -> Unit,
    onEndClick: () -> Unit,
    onCopyClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onAddKeyframeClick: () -> Unit
) : HBoxContainer(context) {
    init {
        gravity = Gravity.CENTER

        val actions = listOf(
            Triple(R.drawable.ic_anim_undo, "Undo", onUndoClick),
            Triple(R.drawable.ic_anim_redo, "Redo", onRedoClick),
            Triple(R.drawable.ic_anim_start, "Set Start Frame", onStartClick),
            Triple(R.drawable.ic_anim_end, "Set End Frame", onEndClick),
            Triple(R.drawable.ic_anim_copy, "Copy Keyframe", onCopyClick),
            Triple(R.drawable.ic_anim_delete, "Delete", onDeleteClick),
            Triple(R.drawable.ic_anim_keyframe, "Add Keyframe", onAddKeyframeClick),
            Triple(R.drawable.ic_anim_loop, "Loop", null),
            Triple(R.drawable.ic_anim_record, "Record", null)
        )
        actions.forEach { (iconRes, description, callback) ->
            addView(AnimationActionButton(context, iconRes, description, 30, callback))
        }
    }
}
