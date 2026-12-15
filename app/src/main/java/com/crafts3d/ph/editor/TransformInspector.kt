package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.Vector3

/**
 * Compact, editable inspector for the currently selected scene object.
 * Valid numeric edits update the selected object live; Done and focus loss finalize the field.
 */
class TransformInspector(
    context: Context,
    private val scene: SceneManager,
    private val onTransformChanged: () -> Unit,
    private val onTransformCommitted: () -> Unit = {}
) : LinearLayout(context) {
    private val objectName = TextView(context)
    private val fields = mutableMapOf<String, EditText>()
    private val dirtyFields = mutableSetOf<String>()
    private var refreshing = false
    private var suppressCommit = false
    private var lastSelectedId: String? = null
    private var rigJointName: String? = null
    private var rigJointPosition: Vector3? = null
    private var rigJointRotation: Vector3? = null
    private var rigJointScale: Vector3? = null
    private var onRigJointTransformChanged: ((Vector3, Vector3, Vector3) -> Unit)? = null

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

    fun showRigJoint(
        name: String,
        position: Vector3,
        rotation: Vector3,
        scale: Vector3,
        onTransformChanged: (Vector3, Vector3, Vector3) -> Unit
    ) {
        rigJointName = name
        rigJointPosition = position
        rigJointRotation = rotation
        rigJointScale = scale
        onRigJointTransformChanged = onTransformChanged
        refresh()
    }

    fun clearRigJoint() {
        rigJointName = null
        rigJointPosition = null
        rigJointRotation = null
        rigJointScale = null
        onRigJointTransformChanged = null
        refresh()
    }

    fun refresh() {
        val selected = scene.selectedObject()
        val rigMode = rigJointName != null && rigJointPosition != null &&
            rigJointRotation != null && rigJointScale != null && onRigJointTransformChanged != null
        if (!rigMode && selected?.id != lastSelectedId) {
            dirtyFields.clear()
            suppressCommit = true
            fields.values.forEach { it.clearFocus() }
            suppressCommit = false
            lastSelectedId = selected?.id
        }
        objectName.text = rigJointName ?: selected?.name ?: "No object selected"
        fields.forEach { (key, input) ->
            // Rig controls can be selected before they have ever moved. Keep every
            // inspector field genuinely interactive in rig mode even when its value is 0.
            input.isEnabled = if (rigMode) true else selected != null && !selected.locked
            input.isFocusable = true
            input.isFocusableInTouchMode = true
            input.isClickable = true
            input.isCursorVisible = true
            if (!input.hasFocus()) {
                val vector = when {
                    rigMode && key.startsWith("location") -> rigJointPosition
                    rigMode && key.startsWith("rotation") -> rigJointRotation
                    rigMode && key.startsWith("scale") -> rigJointScale
                    key.startsWith("location") -> selected?.transform?.position
                    key.startsWith("rotation") -> selected?.transform?.rotation
                    else -> selected?.transform?.scale
                }
                val axis = key.substringAfterLast("_")
                val value = when (axis) { "x" -> vector?.x; "y" -> vector?.y; else -> vector?.z }
                refreshing = true
                input.setText(value?.let(::formatValue) ?: "")
                input.error = null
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
                isFocusable = true
                isFocusableInTouchMode = true
                isCursorVisible = true
                showSoftInputOnFocus = true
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
                    scene.beginHistoryTransaction()
                    // Request the IME from the focus event as well as the click event.
                    // This covers taps on an untouched default "0" value.
                    input.post {
                        if (input.isEnabled && input.hasFocus()) {
                            input.selectAll()
                            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                                ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                } else {
                    if (!suppressCommit) {
                        commit(key, input)
                        if (input.error == null && dirtyFields.remove(key)) onTransformCommitted()
                        else dirtyFields.remove(key)
                    }
                    scene.endHistoryTransaction()
                }
            }
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (!refreshing && !suppressCommit && input.hasFocus()) {
                        commit(key, input, showError = false)
                    }
                }
            })
            input.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    commit(key, input)
                    input.clearFocus()
                    true
                } else false
            }
            input.setOnClickListener {
                if (input.isEnabled) {
                    input.isFocusable = true
                    input.isFocusableInTouchMode = true
                    input.requestFocus()
                    input.post {
                        if (input.isEnabled && input.hasFocus()) {
                            input.selectAll()
                            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                                ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                }
            }
            cell.addView(axisLabel, LayoutParams(-1, dp(10)))
            cell.addView(input, LayoutParams(-1, dp(28)))
            row.addView(cell, LayoutParams(0, dp(38), 1f).apply {
                if (axis != "z") marginEnd = dp(5)
            })
        }
        sections.addView(row, LayoutParams(-1, dp(38)))
    }

    private fun commit(key: String, input: EditText, showError: Boolean = true) {
        if (refreshing || suppressCommit) return
        val rigPosition = rigJointPosition
        val rigRotation = rigJointRotation
        val rigScale = rigJointScale
        val rigCallback = onRigJointTransformChanged
        if (rigPosition != null && rigRotation != null && rigScale != null && rigCallback != null) {
            val value = input.text.toString().trim().toFloatOrNull() ?: run {
                if (showError) input.error = "Enter a valid number"
                return
            }
            if (!value.isFinite()) {
                if (showError) input.error = "Enter a finite number"
                return
            }
            if (key.startsWith("scale") && kotlin.math.abs(value) < 0.001f) {
                if (showError) input.error = "Scale cannot be zero"
                return
            }
            input.error = null
            val axis = key.substringAfterLast("_")
            val updatedPosition = if (key.startsWith("location")) rigPosition.withAxis(axis, value) else rigPosition
            val updatedRotation = if (key.startsWith("rotation")) rigRotation.withAxis(axis, value) else rigRotation
            val updatedScale = if (key.startsWith("scale")) rigScale.withAxis(axis, value) else rigScale
            rigCallback(updatedPosition, updatedRotation, updatedScale)
            rigJointPosition = updatedPosition
            rigJointRotation = updatedRotation
            rigJointScale = updatedScale
            dirtyFields.add(key)
            onTransformChanged()
            if (!input.hasFocus()) refresh()
            return
        }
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
            dirtyFields.add(key)
            onTransformChanged()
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
