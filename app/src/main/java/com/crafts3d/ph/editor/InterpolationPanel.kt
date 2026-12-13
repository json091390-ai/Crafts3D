package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import com.crafts3d.ph.ui.GlossyIcon
import com.crafts3d.ph.ui.GlossyIconView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.FrameLayout
import com.crafts3d.ph.animation.InterpolationCurve
import com.crafts3d.ph.animation.InterpolationMode
import com.crafts3d.ph.animation.InterpolationSettings
import kotlin.math.hypot

/**
 * Compact, draggable interpolation editor. The graph edits the outgoing Bezier
 * segment of the selected keyframe; the containing 3D viewport is never resized.
 */
class InterpolationPanel(
    context: Context,
    private val onSettingsChanged: (InterpolationSettings) -> Boolean,
    private val onClose: () -> Unit
) : LinearLayout(context) {
    private val graph = InterpolationGraphView(context)
    private val beforePreview = CurvePreviewView(context)
    private val afterPreview = CurvePreviewView(context)
    private val statusLabel = TextView(context)
    private var settings = InterpolationSettings()
    private var baselineCurve = InterpolationCurve()
    private var minimized = false
    private val body = LinearLayout(context)

    init {
        orientation = VERTICAL
        setPadding(dp(7), dp(5), dp(7), dp(6))
        background = GradientDrawable().apply {
            setColor(Color.rgb(28, 38, 54))
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), Color.rgb(91, 119, 151))
        }
        elevation = dp(12).toFloat()

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, 0, dp(2))
            isClickable = true
            isFocusable = true
        }
        val title = TextView(context).apply {
            text = "Interpolation"
            textSize = 12f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LayoutParams(0, dp(32), 1f)
        }
        val minimize = iconButton(GlossyIcon.COLLAPSE, "Minimize interpolation panel") {
            minimized = !minimized
            body.visibility = if (minimized) GONE else VISIBLE
        }
        val close = iconButton(GlossyIcon.CLOSE, "Close interpolation panel", onClose)
        header.addView(title)
        header.addView(minimize)
        header.addView(close)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Row 1: interpolation presets. Row 2: full-width editable graph.
        body.orientation = VERTICAL
        body.gravity = Gravity.CENTER_HORIZONTAL
        val modes = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(
            Triple(GlossyIcon.CURVE_LINEAR, InterpolationMode.LINEAR, "Linear"),
            Triple(GlossyIcon.CURVE_EASE_IN, InterpolationMode.EASE_IN, "Ease in"),
            Triple(GlossyIcon.CURVE_EASE_OUT, InterpolationMode.EASE_OUT, "Ease out"),
            Triple(GlossyIcon.CURVE_EASE_IN_OUT, InterpolationMode.EASE_IN_OUT, "Ease in-out")
        ).forEach { (icon, mode, description) ->
            modes.addView(iconButton(icon, description) {
                update(settings.copy(mode = mode, curve = presetCurve(mode)))
            }, LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(3) })
        }
        body.addView(modes, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))
        statusLabel.apply {
            textSize = 9f
            setPadding(dp(2), dp(2), dp(2), dp(1))
            setTextColor(Color.rgb(177, 192, 211))
        }
        body.addView(statusLabel, LayoutParams(LayoutParams.MATCH_PARENT, dp(18)))

        val previewRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun previewColumn(label: String, preview: CurvePreviewView): LinearLayout =
            LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                addView(TextView(context).apply {
                    text = label
                    textSize = 8f
                    gravity = Gravity.CENTER
                    setTextColor(Color.rgb(177, 192, 211))
                }, LayoutParams(LayoutParams.MATCH_PARENT, dp(13)))
                addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))
            }
        previewRow.addView(previewColumn("BEFORE", beforePreview),
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5) })
        previewRow.addView(previewColumn("AFTER", afterPreview),
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5) })
        body.addView(previewRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(49)))

        graph.onCurveChanged = { curve -> update(settings.copy(mode = InterpolationMode.CUSTOM, curve = curve)) }
        // A taller graph keeps the floating editor useful without stretching across the viewport.
        body.addView(graph, LayoutParams(LayoutParams.MATCH_PARENT, dp(132)).apply {
            topMargin = dp(3)
        })
        header.setOnTouchListener(DragHandleTouchListener())
    }

    fun setInterpolation(value: InterpolationSettings, isApplied: Boolean) {
        settings = value
        baselineCurve = if (value.mode == InterpolationMode.CUSTOM) value.curve else presetCurve(value.mode)
        graph.setCurve(baselineCurve)
        beforePreview.setCurve(baselineCurve)
        afterPreview.setCurve(baselineCurve)
        renderStatus(isApplied)
    }

    private fun update(value: InterpolationSettings) {
        settings = value
        val activeCurve = if (value.mode == InterpolationMode.CUSTOM) value.curve else presetCurve(value.mode)
        graph.setCurve(activeCurve)
        afterPreview.setCurve(activeCurve)
        renderStatus(onSettingsChanged(value))
    }

    private fun renderStatus(isApplied: Boolean) {
        val modeLabel = when (settings.mode) {
            InterpolationMode.LINEAR -> "LINEAR"
            InterpolationMode.EASE_IN -> "EASE IN"
            InterpolationMode.EASE_OUT -> "EASE OUT"
            InterpolationMode.EASE_IN_OUT -> "EASE IN-OUT"
            InterpolationMode.CUSTOM -> "CUSTOM"
        }
        statusLabel.text = if (isApplied) "● APPLIED  ·  $modeLabel" else "○ NOT APPLIED  ·  $modeLabel"
        statusLabel.setTextColor(
            if (isApplied) Color.rgb(91, 220, 155) else Color.rgb(255, 190, 105)
        )
    }

    private fun presetCurve(mode: InterpolationMode): InterpolationCurve = when (mode) {
        InterpolationMode.LINEAR -> InterpolationCurve(0.33f, 0.33f, 0.67f, 0.67f)
        InterpolationMode.EASE_IN -> InterpolationCurve(0.42f, 0f, 1f, 1f)
        InterpolationMode.EASE_OUT -> InterpolationCurve(0f, 0f, 0.58f, 1f)
        InterpolationMode.EASE_IN_OUT -> InterpolationCurve(0.42f, 0f, 0.58f, 1f)
        InterpolationMode.CUSTOM -> settings.curve
    }

    private fun iconButton(
        icon: GlossyIcon,
        description: String,
        action: () -> Unit
    ) = GlossyIconView(
        context,
        icon,
        description,
        graphicSizeDp = 16f,
        minimumTouchTargetDp = 32
    ).apply {
        layoutParams = LayoutParams(dp(32), dp(32))
        setOnClickListener { action() }
    }

    private inner class DragHandleTouchListener : OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0f
        private var startY = 0f
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val parentView = parent as? FrameLayout ?: return false
            val params = layoutParams as? FrameLayout.LayoutParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = view.x
                    startY = view.y
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxX = (parentView.width - width).coerceAtLeast(0)
                    val maxY = (parentView.height - height).coerceAtLeast(0)
                    params.gravity = Gravity.TOP or Gravity.START
                    params.leftMargin = (startX + event.rawX - downX).toInt().coerceIn(0, maxX)
                    params.topMargin = (startY + event.rawY - downY).toInt().coerceIn(0, maxY)
                    layoutParams = params
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
            }
            return false
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

/** Compact read-only curve preview used to compare the saved and edited shapes. */
private class CurvePreviewView(context: Context) : View(context) {
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(75, 91, 111)
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(67, 181, 255)
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }
    private var curve = InterpolationCurve()

    fun setCurve(value: InterpolationCurve) {
        curve = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = 4f
        val top = 3f
        val right = width - 4f
        val bottom = height - 3f
        val w = (right - left).coerceAtLeast(1f)
        val h = (bottom - top).coerceAtLeast(1f)
        canvas.drawLine(left, bottom, right, top, gridPaint)
        val path = Path().apply {
            moveTo(left, bottom)
            cubicTo(
                left + curve.x1 * w, bottom - curve.y1 * h,
                left + curve.x2 * w, bottom - curve.y2 * h,
                right, top
            )
        }
        canvas.drawPath(path, curvePaint)
    }
}

/** Small editable cubic-Bezier graph with two draggable handles. */
private class InterpolationGraphView(context: Context) : View(context) {
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(75, 91, 111); strokeWidth = 1f; style = Paint.Style.STROKE
    }
    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(67, 181, 255); strokeWidth = 2.5f; style = Paint.Style.STROKE
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.FILL
    }
    private var curve = InterpolationCurve()
    private var activeHandle = 0
    var onCurveChanged: ((InterpolationCurve) -> Unit)? = null

    fun setCurve(value: InterpolationCurve) {
        curve = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft + 12f
        val top = paddingTop + 9f
        val right = width - paddingRight - 12f
        val bottom = height - paddingBottom - 9f
        val w = right - left
        val h = bottom - top
        for (i in 0..4) {
            val x = left + w * i / 4f
            val y = top + h * i / 4f
            canvas.drawLine(x, top, x, bottom, gridPaint)
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        val x1 = left + curve.x1 * w
        val y1 = bottom - curve.y1 * h
        val x2 = left + curve.x2 * w
        val y2 = bottom - curve.y2 * h
        val path = Path().apply {
            moveTo(left, bottom)
            cubicTo(x1, y1, x2, y2, right, top)
        }
        canvas.drawPath(path, curvePaint)
        canvas.drawCircle(x1, y1, 4f, handlePaint)
        canvas.drawCircle(x2, y2, 4f, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val left = paddingLeft + 12f
        val top = paddingTop + 9f
        val right = width - paddingRight - 12f
        val bottom = height - paddingBottom - 9f
        val w = (right - left).coerceAtLeast(1f)
        val h = (bottom - top).coerceAtLeast(1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val p1x = left + curve.x1 * w
                val p1y = bottom - curve.y1 * h
                val p2x = left + curve.x2 * w
                val p2y = bottom - curve.y2 * h
                activeHandle = if (hypot(event.x - p1x, event.y - p1y) <= hypot(event.x - p2x, event.y - p2y)) 1 else 2
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val x = ((event.x - left) / w).coerceIn(0f, 1f)
                val y = (1f - (event.y - top) / h).coerceIn(0f, 1f)
                curve = if (activeHandle == 1) curve.copy(x1 = x, y1 = y) else curve.copy(x2 = x, y2 = y)
                invalidate()
                onCurveChanged?.invoke(curve)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }
}
