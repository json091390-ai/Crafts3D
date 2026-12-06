package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Part 1 of the Animation System: a visual-only horizontal timeline panel.
 *
 * This component intentionally contains no playback, keyframe editing,
 * animation data, or render logic. Those behaviors will be implemented in
 * later, separately validated parts.
 */
class AnimationPanel(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density

    init {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        contentDescription = "Animation Panel"
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply {
            setColor(Color.argb(244, 15, 22, 34))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.argb(75, 150, 180, 215))
        }
        elevation = dp(10).toFloat()

        val heading = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "ANIMATION"
                setTextColor(Color.rgb(225, 234, 246))
                textSize = 10f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            addView(TextView(context).apply {
                text = "TIMELINE"
                setTextColor(Color.rgb(125, 145, 170))
                textSize = 8f
            })
        }
        addView(heading, LayoutParams(dp(76), LayoutParams.MATCH_PARENT))

        addView(View(context).apply {
            setBackgroundColor(Color.argb(90, 125, 150, 180))
        }, LayoutParams(dp(1), LayoutParams.MATCH_PARENT).apply {
            marginEnd = dp(10)
        })

        val timeline = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "NO ANIMATION TRACKS YET"
                setTextColor(Color.rgb(145, 162, 185))
                textSize = 9f
            }, LayoutParams(LayoutParams.MATCH_PARENT, dp(20)))
            addView(TimelineRulerView(context), LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))
        }
        addView(timeline, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
            marginEnd = dp(10)
        })

        val frameReadout = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = android.view.Gravity.CENTER
            addView(TextView(context).apply {
                text = "FRAME"
                setTextColor(Color.rgb(125, 145, 170))
                textSize = 8f
            })
            addView(TextView(context).apply {
                text = "0001"
                setTextColor(Color.rgb(225, 234, 246))
                textSize = 14f
                typeface = android.graphics.Typeface.MONOSPACE
            })
        }
        addView(frameReadout, LayoutParams(dp(54), LayoutParams.MATCH_PARENT))
    }

    private inner class TimelineRulerView(context: Context) : View(context) {
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(93, 117, 147)
            strokeWidth = dp(1).toFloat()
        }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(125, 150, 180)
            strokeWidth = dp(1).toFloat()
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(145, 162, 185)
            textSize = dp(8).toFloat()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val left = dp(2).toFloat()
            val right = (width - dp(2)).toFloat()
            val baseline = (height - dp(5)).toFloat()
            canvas.drawLine(left, baseline, right, baseline, linePaint)
            val labels = listOf("1", "24", "48", "72", "96")
            val spacing = (right - left) / (labels.size - 1)
            labels.forEachIndexed { index, label ->
                val x = left + spacing * index
                canvas.drawLine(x, baseline - dp(7), x, baseline + dp(1), tickPaint)
                canvas.drawText(label, x - labelPaint.measureText(label) / 2f, dp(9).toFloat(), labelPaint)
            }
        }
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
