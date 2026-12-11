package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.crafts3d.ph.rig.RiggingMode
import com.crafts3d.ph.rig.RiggingTool

/**
 * Compact IK-only controls drawn over the shared MainViewport.
 * Its axis widget owns its hit testing and never delegates to the editor gizmo.
 */
class IkRiggingOverlay(
    context: Context,
    private val onClose: () -> Unit,
    private val onModeChanged: (RiggingMode) -> Unit,
    private val onToolSelected: (RiggingTool) -> Unit,
    private val onAxisDragged: (axis: Char, deltaPixels: Float) -> Unit
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private var mode = RiggingMode.EASY
    private val modeButton = TextView(context)
    private val toolButtons = mutableListOf<TextView>()
    private lateinit var statusLabel: TextView

    init {
        isClickable = false
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = panelBackground()
            elevation = dp(8).toFloat()
        }
        modeButton.apply {
            text = "EASY"
            textSize = 9f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            background = chipBackground(true)
            contentDescription = "Switch Easy or Advanced rigging mode"
            setOnClickListener {
                mode = if (mode == RiggingMode.EASY) RiggingMode.ADVANCED else RiggingMode.EASY
                text = if (mode == RiggingMode.EASY) "EASY" else "ADV"
                background = chipBackground(true)
                onModeChanged(mode)
            }
        }
        toolbar.addView(modeButton, LinearLayout.LayoutParams(dp(42), dp(32)).apply { marginEnd = dp(4) })
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        val tools = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val entries = listOf(
            "AUTO" to RiggingTool.AUTO_RIG,
            "BONE" to RiggingTool.BONE,
            "JOINT" to RiggingTool.JOINT,
            "MOVE" to RiggingTool.MOVE,
            "ROT" to RiggingTool.ROTATE,
            "TGT" to RiggingTool.IK_TARGET,
            "POLE" to RiggingTool.POLE,
            "MIRROR" to RiggingTool.MIRROR_BONES,
            "LIVE OFF" to RiggingTool.LIVE_MIRROR,
            "WEIGHT" to RiggingTool.AUTO_WEIGHT,
            "TEST" to RiggingTool.TEST_POSE
        )
        entries.forEach { (label, tool) ->
            val button = TextView(context).apply {
                text = label
                textSize = 8f
                setTextColor(Color.rgb(220, 229, 242))
                gravity = Gravity.CENTER
                background = chipBackground(false)
                contentDescription = label
                setOnClickListener {
                    if (tool == RiggingTool.LIVE_MIRROR) {
                        val enabled = text == "LIVE OFF"
                        text = if (enabled) "LIVE ON" else "LIVE OFF"
                        background = chipBackground(enabled)
                    }
                    onToolSelected(tool)
                }
            }
            toolButtons += button
            tools.addView(button, LinearLayout.LayoutParams(dp(36), dp(32)).apply { marginEnd = dp(3) })
        }
        scroll.addView(tools)
        toolbar.addView(scroll, LinearLayout.LayoutParams(0, dp(36), 1f))
        val close = TextView(context).apply {
            text = "×"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "Close IK Rigging"
            setOnClickListener { onClose() }
        }
        toolbar.addView(close, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(3) })
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setMargins(dp(8), dp(8), dp(8), 0)
        })
        statusLabel = TextView(context).apply {
            text = "IK Rigging ready"
            textSize = 9f
            setTextColor(Color.rgb(210, 222, 238))
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = panelBackground()
            maxLines = 2
        }
        addView(statusLabel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START
            setMargins(dp(10), dp(58), dp(10), 0)
        })
        val axis = AxisGizmoView(context, onAxisDragged)
        addView(axis, LayoutParams(dp(104), dp(104)).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setMargins(0, 0, dp(14), dp(18))
        })
    }

    fun setStatus(message: String) {
        statusLabel.text = message
        statusLabel.visibility = View.VISIBLE
    }

    private fun panelBackground() = android.graphics.drawable.GradientDrawable().apply {
        setColor(Color.argb(232, 12, 18, 30))
        cornerRadius = dp(10).toFloat()
        setStroke(dp(1), Color.argb(100, 115, 139, 166))
    }

    private fun chipBackground(selected: Boolean) = android.graphics.drawable.GradientDrawable().apply {
        setColor(if (selected) Color.rgb(38, 83, 119) else Color.argb(180, 34, 45, 61))
        cornerRadius = dp(7).toFloat()
        setStroke(dp(1), Color.argb(75, 180, 200, 220))
    }

    private fun dp(value: Int) = (value * density).toInt()
}

private class AxisGizmoView(
    context: Context,
    private val onAxisDragged: (Char, Float) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var activeAxis: Char? = null
    private var lastX = 0f
    private var lastY = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        paint.color = Color.argb(205, 12, 18, 30)
        canvas.drawCircle(cx, cy, 43f * density, paint)
        drawAxis(canvas, cx, cy, 35f * density, -8f * density, Color.rgb(239, 83, 80), "X")
        drawAxis(canvas, cx, cy, 0f, -40f * density, Color.rgb(102, 187, 106), "Y")
        drawAxis(canvas, cx, cy, -25f * density, 26f * density, Color.rgb(66, 165, 245), "Z")
        paint.color = Color.WHITE
        paint.textSize = 9f * density
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("IK", cx, cy + 3f * density, paint)
    }

    private fun drawAxis(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float, color: Int, label: String) {
        paint.color = color
        paint.strokeWidth = 4f * density
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x, y, x + dx, y + dy, paint)
        val angle = kotlin.math.atan2(dy, dx)
        val tipX = x + dx
        val tipY = y + dy
        val path = Path().apply {
            moveTo(tipX, tipY)
            lineTo(tipX - 9f * density * kotlin.math.cos(angle - 0.55f), tipY - 9f * density * kotlin.math.sin(angle - 0.55f))
            lineTo(tipX - 9f * density * kotlin.math.cos(angle + 0.55f), tipY - 9f * density * kotlin.math.sin(angle + 0.55f))
            close()
        }
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
        paint.textSize = 10f * density
        canvas.drawText(label, tipX + dx.signUnit() * 8f * density, tipY + dy.signUnit() * 8f * density, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cx = width * 0.5f
        val cy = height * 0.5f
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = event.x - cx
                val y = event.y - cy
                val candidates = listOf(
                    Triple('X', 35f * density, -8f * density),
                    Triple('Y', 0f, -40f * density),
                    Triple('Z', -25f * density, 26f * density)
                )
                activeAxis = candidates.minByOrNull { (_, ax, ay) ->
                    kotlin.math.hypot((x - ax).toDouble(), (y - ay).toDouble())
                }?.takeIf { (_, ax, ay) ->
                    kotlin.math.hypot((x - ax).toDouble(), (y - ay).toDouble()) <= 19.0 * density
                }?.first
                lastX = event.x
                lastY = event.y
                return activeAxis != null
            }
            MotionEvent.ACTION_MOVE -> {
                val axis = activeAxis ?: return false
                val dx = event.x - lastX
                val dy = event.y - lastY
                onAxisDragged(axis, when (axis) {
                    'X' -> dx
                    'Y' -> -dy
                    else -> (dx - dy) * 0.7071f
                } / density)
                lastX = event.x
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val handled = activeAxis != null
                activeAxis = null
                return handled
            }
        }
        return activeAxis != null
    }

    private fun Float.signUnit() = if (this < 0f) -1f else 1f
}
