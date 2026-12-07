package com.crafts3d.ph.editor

import android.content.Context
import android.view.Gravity

/** Top HBox row: transparent, full width, with 44dp visual placeholders. */
class AnimationTools(context: Context) : HBoxContainer(context) {
    init {
        gravity = Gravity.CENTER_VERTICAL or Gravity.START

        val actions = listOf(
            Triple("↶", "Undo", "Undo"),
            Triple("↷", "Redo", "Redo"),
            Triple("⧉", "Copy", "Copy"),
            Triple("⌫", "Delete", "Delete"),
            Triple("◇+", "Add Keyframe", "Add Keyframe"),
            Triple("⟲", "Loop", "Loop"),
            Triple("●", "Record", "Record")
        )
        actions.forEach { (symbol, _, description) ->
            addView(AnimationActionButton(context, symbol, description, 44))
        }
    }
}
