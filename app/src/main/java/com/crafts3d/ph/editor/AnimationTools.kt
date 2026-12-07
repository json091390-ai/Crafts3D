package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast

/** Top HBox row: transparent, 30dp tall, with animation editing action icons. */
class AnimationTools(context: Context) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        val actions = listOf(
            Triple("↶", "Undo", "Undo"),
            Triple("↷", "Redo", "Redo"),
            Triple("⧉", "Copy", "Copy"),
            Triple("⌫", "Delete", "Delete"),
            Triple("◇+", "Add Keyframe", "Add Keyframe"),
            Triple("⟲", "Loop", "Loop"),
            Triple("●", "Record", "Record")
        )
        actions.forEach { (symbol, label, description) ->
            addView(AnimationActionButton(context, symbol, description, 30) {
                Toast.makeText(context, "$label is not connected yet", Toast.LENGTH_SHORT).show()
            })
        }
    }
}
