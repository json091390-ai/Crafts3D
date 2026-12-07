package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity
import com.crafts3d.ph.R

/** Top HBox row: transparent, full width, with 44dp vector icon targets. */
class AnimationTools(context: Context) : HBoxContainer(context) {
    init {
        gravity = Gravity.CENTER_VERTICAL or Gravity.START

        val actions = listOf(
            R.drawable.ic_anim_undo to "Undo",
            R.drawable.ic_anim_redo to "Redo",
            R.drawable.ic_anim_copy to "Copy",
            R.drawable.ic_anim_delete to "Delete",
            R.drawable.ic_anim_keyframe to "Add Keyframe",
            R.drawable.ic_anim_loop to "Loop",
            R.drawable.ic_anim_record to "Record"
        )
        actions.forEach { (iconRes, description) ->
            addView(AnimationActionButton(context, iconRes, description, 44))
        }
    }
}
