package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.widget.LinearLayout

/** Transparent horizontal layout container; sizing is supplied by its parent. */
open class HBoxContainer(context: Context) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false
    }
}

/** Transparent vertical layout container; sizing is supplied by its parent. */
open class VBoxContainer(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false
    }
}
