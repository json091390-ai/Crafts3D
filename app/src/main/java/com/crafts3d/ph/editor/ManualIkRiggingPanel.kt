package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * Compact entry panel for the Manual IK Rigging workflow.
 * This UI pass does not mutate skeletons or claim to run an IK solver.
 */
class ManualIkRiggingPanel(
    context: Context,
    private val onClose: () -> Unit,
    private val onModeChanged: (Boolean) -> Unit = {},
    private val onHandleSelected: (String) -> Unit = {},
    private val onLocalAxisChanged: (Boolean) -> Unit = {},
    private val onRealtimeChanged: (Boolean) -> Unit = {},
    private val onTestIk: () -> Unit = {},
    private val onSaveRig: () -> Unit = {},
    private val onResetRig: () -> Unit = {}
) : ScrollView(context) {
    private val density = resources.displayMetrics.density
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(9), dp(8), dp(9), dp(8))
        background = rounded(Color.argb(245, 17, 24, 38), 12)
    }
    private var activeMode = "IK"
    private var activeHandle = "Foot"
    private var localAxis = true
    private var preserveLocks = true
    private var keepLength = true
    private var realtime = true

    init {
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buildContent()
    }

    private fun buildContent() {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("Manual IK Rigging", 14f, true), LinearLayout.LayoutParams(0, dp(36), 1f))
        header.addView(actionButton("×", "Close Manual IK Rigging") { onClose() },
            LinearLayout.LayoutParams(dp(32), dp(32)))
        content.addView(header)
        content.addView(label("SETUP  •  HANDLES  •  SOLVER", 9f, true, Color.rgb(113, 177, 255)))
        divider()

        section("1  Rig Mode")
        val modeRow = row()
        modeRow.addView(choice("IK Mode", "IK") { activeMode = it; refreshMode(modeRow); onModeChanged(true) }, weightParams())
        modeRow.addView(choice("FK Mode", "FK") { activeMode = it; refreshMode(modeRow); onModeChanged(false) }, weightParams())
        content.addView(modeRow)
        refreshMode(modeRow)

        section("2  IK Handles")
        val handleRow = row()
        listOf("Foot", "Knee", "Pole").forEach { name ->
            handleRow.addView(choice(name + " Handle", name) {
                activeHandle = it
                refreshMode(handleRow)
                onHandleSelected(name)
            }, weightParams())
        }
        content.addView(handleRow)
        refreshMode(handleRow)

        section("3  Rig Protection")
        content.addView(actionButton("✓  Preserve existing Hip & Pelvis locks", "Preserve existing Hip & Pelvis locks") {
            notifyPending("Hip and Pelvis locks remain protected by the IK solver")
        }.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(9), 0, dp(7), 0)
        })
        content.addView(toggleRow("Keep Bone Length", keepLength) {
            keepLength = true
            notifyPending("IK solver always preserves bone segment lengths")
        })
        divider()

        section("4  Gizmo Orientation")
        val axisRow = row()
        axisRow.addView(choice("Local Axis", "LOCAL") { localAxis = true; refreshMode(axisRow); onLocalAxisChanged(true) }, weightParams())
        axisRow.addView(choice("World Axis", "WORLD") { localAxis = false; refreshMode(axisRow); onLocalAxisChanged(false) }, weightParams())
        content.addView(axisRow)
        refreshMode(axisRow)

        section("5  Solver Settings")
        content.addView(sliderRow("Pole Angle", 45, "°"))
        content.addView(sliderRow("IK Strength", 100, "%"))
        content.addView(toggleRow("Real-time Update", realtime) { realtime = it; onRealtimeChanged(it) })
        divider()

        section("6  Test & Save")
        val actionRow = row()
        listOf("Test IK", "Save Rig", "Reset").forEach { name ->
            actionRow.addView(actionButton(name, name) {
                when (name) {
                    "Test IK" -> onTestIk()
                    "Save Rig" -> onSaveRig()
                    else -> onResetRig()
                }
            }, weightParams())
        }
        content.addView(actionRow)
        val note = label("Connected: rig mode, handle selection, gizmo axis, real-time solving, Test IK and project save. Pole Angle, IK Strength and Reset are not yet engine-backed. Existing locks and skin binding are preserved.",
            10f, false, Color.rgb(177, 190, 211))
        note.setPadding(dp(2), dp(8), dp(2), dp(2))
        content.addView(note)
    }

    private fun section(title: String) {
        content.addView(label(title, 11f, true).apply {
            setPadding(dp(2), dp(8), 0, dp(5))
        })
    }

    private fun divider() {
        content.addView(View(context).apply {
            setBackgroundColor(Color.argb(55, 210, 225, 245))
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(6); bottomMargin = dp(5)
        })
    }

    private fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
        marginEnd = dp(4)
    }

    private fun choice(title: String, value: String, onSelect: (String) -> Unit) =
        actionButton(title, title) { onSelect(value) }

    private fun refreshMode(container: LinearLayout) {
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i) as? TextView ?: continue
            val text = child.text.toString()
            val selected = (text.contains("IK") && activeMode == "IK") ||
                (text.contains("FK") && activeMode == "FK") ||
                (text.contains(activeHandle) && text.contains("Handle")) ||
                (text.contains("Local") && localAxis) ||
                (text.contains("World") && !localAxis)
            child.background = rounded(
                if (selected) Color.argb(220, 30, 91, 166) else Color.argb(190, 31, 43, 62),
                8
            )
        }
    }

    private fun toggleRow(title: String, initial: Boolean, onChanged: (Boolean) -> Unit): View {
        var checked = initial
        return actionButton((if (checked) "✓  " else "○  ") + title, title) { view ->
            checked = !checked
            (view as TextView).text = (if (checked) "✓  " else "○  ") + title
            onChanged(checked)
        }.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(9), 0, dp(7), 0)
        }
    }

    private fun sliderRow(title: String, initial: Int, suffix: String): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = rounded(Color.argb(150, 9, 13, 22), 7)
        }
        val heading = row()
        heading.addView(label(title, 11f, false), LinearLayout.LayoutParams(0, dp(24), 1f))
        val value = label(initial.toString() + suffix, 10f, true, Color.rgb(128, 190, 255))
        heading.addView(value)
        wrapper.addView(heading)
        wrapper.addView(SeekBar(context).apply {
            max = 100
            progress = initial
            isEnabled = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    value.text = progress.toString() + suffix
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    notifyPending(title + " preference changed; solver is not connected yet")
                }
            })
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))
        return wrapper
    }

    private fun actionButton(title: String, description: String, action: (View) -> Unit) =
        TextView(context).apply {
            text = title
            contentDescription = description
            gravity = Gravity.CENTER
            textSize = 10f
            setTextColor(Color.WHITE)
            maxLines = 2
            setPadding(dp(3), dp(4), dp(3), dp(4))
            background = rounded(Color.argb(190, 31, 43, 62), 8)
            isClickable = true
            isFocusable = true
            setOnClickListener { action(this) }
        }

    private fun label(text: String, size: Float, bold: Boolean, color: Int = Color.WHITE) =
        TextView(context).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), Color.argb(45, 210, 225, 245))
    }

    private fun notifyPending(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int) = (value * density + 0.5f).toInt()
}
