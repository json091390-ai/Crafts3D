package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.Vector3
import com.crafts3d.ph.scene.Transform3D

/**
 * Compact, editable inspector for the currently selected scene object.
 * Valid numeric edits update the selected object live; Done and focus loss finalize the field.
 */
class TransformInspector(
    context: Context,
    private val scene: SceneManager,
    private val onTransformChanged: (String, Transform3D, Transform3D) -> Unit
) : LinearLayout(context) {
    private val objectName = TextView(context)
    private val fields = mutableMapOf<String, EditText>()
    private var refreshing = false
    private var suppressCommit = false
    private var lastSelectedId: String? = null
    private var editStartObjectId: String? = null
    private var editStartTransform: Transform3D? = null

    init {
        orientation = VERTICAL
        setPadding(dp(5), dp(4), dp(5), dp(4))
        background = panelBackground()

        objectName.apply {
            text = "No object selected"
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
        }
        addView(objectName, LayoutParams(-1, dp(22)))

        val sections = LinearLayout(context).apply { orientation = VERTICAL }
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(sections, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        }
        addView(scroll, LayoutParams(-1, dp(138)))

        addSection("LOCATION", "location", sections)
        addSection("ROTATION", "rotation", sections)
        addSection("SCALE", "scale", sections)
        refresh()
    }

    fun refresh() {
        val selected = scene.selectedObject()
        if (selected?.id != lastSelectedId) {
            suppressCommit = true
            fields.values.forEach { it.clearFocus() }
            editStartObjectId = null
            editStartTransform = null
            suppressCommit = false
            lastSelectedId = selected?.id
        }
        objectName.text = selected?.name ?: "No object selected"
        fields.forEach { (key, input) ->
            if (!input.hasFocus()) {
                val transform = selected?.transform
                val vector = when {
                    key.startsWith("location") -> transform?.position
                    key.startsWith("rotation") -> transform?.rotation
                    else -> transform?.scale
                }
                val axis = key.substringAfterLast("_")
                val value = when (axis) {
                    "x" -> vector?.x
                    "y" -> vector?.y
                    else -> vector?.z
                }
                refreshing = true
                input.setText(value?.let(::formatValue) ?: "")
                input.error = null
                input.isEnabled = selected != null && !selected.locked
                refreshing = false
            }
        }
    }

    private fun addSection(label: String, keyPrefix: String, sections: LinearLayout) {
        val title = TextView(context).apply {
            text = label
            setTextColor(Color.rgb(150, 174, 205))
            textSize = 9f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }
        sections.addView(title, LayoutParams(-1, dp(14)))

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("x", "y", "z").forEach { axis ->
            val cell = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
            }
            val axisLabel = TextView(context).apply {
                text = axis.uppercase()
                setTextColor(Color.LTGRAY)
                textSize = 9f
                gravity = Gravity.CENTER
            }
            val input = EditText(context).apply {
                textSize = 11f
                setSingleLine(true)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setHintTextColor(Color.GRAY)
                hint = "0"
                inputType = InputType.TYPE_CLASS_NUMBER or
                    InputType.TYPE_NUMBER_FLAG_DECIMAL or
                    InputType.TYPE_NUMBER_FLAG_SIGNED
                imeOptions = EditorInfo.IME_ACTION_DONE
                setPadding(dp(3), 0, dp(3), 0)
                background = fieldBackground()
                setSelectAllOnFocus(true)
            }
            val key = "${keyPrefix}_${axis}"
            fields[key] = input
            input.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val selected = scene.selectedObject()
                    editStartObjectId = selected?.id
                    editStartTransform = selected?.transform
                } else if (!suppressCommit) {
                    commit(key, input, notifyChange = false)
                    val objectId = editStartObjectId
                    val before = editStartTransform
                    val after = objectId?.let { scene.getObject(it)?.transform }
                    if (objectId != null && before != null && after != null && before != after) {
                        onTransformChanged(objectId, before, after)
                    }
                    editStartObjectId = null
                    editStartTransform = null
                }
            }
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (!refreshing && !suppressCommit && input.hasFocus()) {
                        commit(key, input, showError = false, notifyChange = false)
                    }
                }
            })
            input.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    commit(key, input, notifyChange = false)
                    input.clearFocus()
                    true
                } else false
            }
            cell.addView(axisLabel, LayoutParams(-1, dp(10)))
            cell.addView(input, LayoutParams(-1, dp(22)))
            row.addView(cell, LayoutParams(0, dp(32), 1f).apply {
                if (axis != "z") marginEnd = dp(5)
            })
        }
        sections.addView(row, LayoutParams(-1, dp(32)))
    }

    private fun commit(
        key: String,
        input: EditText,
        showError: Boolean = true,
        notifyChange: Boolean = true
    ) {
        if (refreshing || suppressCommit) return
        val selected = scene.selectedObject() ?: run {
            if (!input.hasFocus()) refresh()
            return
        }
        if (selected.locked) return
        val value = input.text.toString().trim().toFloatOrNull() ?: run {
            if (showError) {
                input.error = "Enter a valid number"
                if (!input.hasFocus()) refresh()
            }
            return
        }
        if (!value.isFinite()) {
            if (showError) {
                input.error = "Enter a finite number"
                if (!input.hasFocus()) refresh()
            }
            return
        }
        if (key.startsWith("scale") && kotlin.math.abs(value) < 0.001f) {
            if (showError) {
                input.error = "Scale cannot be zero"
                if (!input.hasFocus()) refresh()
            }
            return
        }
        input.error = null
        val old = selected.transform
        val axis = key.substringAfterLast("_")
        val updatedVector = when {
            key.startsWith("location") -> old.position.withAxis(axis, value)
            key.startsWith("rotation") -> old.rotation.withAxis(axis, value)
            else -> old.scale.withAxis(axis, value)
        }
        val updated = when {
            key.startsWith("location") -> old.copy(position = updatedVector)
            key.startsWith("rotation") -> old.copy(rotation = updatedVector)
            else -> old.copy(scale = updatedVector)
        }
        if (scene.updateTransform(selected.id, updated)) {
            if (notifyChange) onTransformChanged(selected.id, old, updated)
            if (!input.hasFocus()) refresh()
        }
    }

    private fun Vector3.withAxis(axis: String, value: Float) = when (axis) {
        "x" -> copy(x = value)
        "y" -> copy(y = value)
        else -> copy(z = value)
    }

    private fun formatValue(value: Float): String =
        if (value == value.toInt().toFloat()) value.toInt().toString()
        else String.format(java.util.Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')

    private fun panelBackground() = GradientDrawable().apply {
        setColor(Color.argb(232, 17, 24, 38))
        cornerRadius = dp(10).toFloat()
        setStroke(dp(1), Color.argb(65, 210, 225, 245))
    }

    private fun fieldBackground() = GradientDrawable().apply {
        setColor(Color.argb(210, 35, 47, 65))
        cornerRadius = dp(5).toFloat()
        setStroke(dp(1), Color.argb(55, 210, 225, 245))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
