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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Full-height, horizontally scrollable timeline owned by one State.
 *
 * This is the visual foundation only: callers can supply keyframe frames and
 * the current playhead frame, while animation playback/data remain separate work.
 */
class KeyframeTimeline(
    context: Context,
    val state: String
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val rulerView = TimelineRulerView(context)
    private lateinit var timelineScroll: HorizontalScrollView
    private lateinit var scrollbar: TimelineScrollbarView
    private var frameRangeStart = 1
    private var frameRangeEnd = 24

    init {
        orientation = VERTICAL
        gravity = Gravity.FILL
        contentDescription = "Keyframe Timeline for State $state"
        setPadding(dp(6), 0, dp(6), 0)
        background = GradientDrawable().apply {
            setColor(Color.argb(95, 25, 38, 58))
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), Color.argb(55, 155, 185, 220))
        }

        val contentWidth = contentWidthPx()
        timelineScroll = TimelineScrollView(context) {
            if (::scrollbar.isInitialized) scrollbar.invalidate()
        }.apply {
            contentDescription = "Timeline ruler viewport for State $state"
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
            addView(rulerView, LayoutParams(contentWidth, LayoutParams.MATCH_PARENT))
        }
        addView(timelineScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        scrollbar = TimelineScrollbarView(context).apply {
            contentDescription = "Horizontal Timeline Scrollbar for State $state"
            onScrollFractionChanged = { fraction ->
                val range = (rulerView.measuredWidth - timelineScroll.width).coerceAtLeast(0)
                timelineScroll.scrollTo((range * fraction).roundToInt(), 0)
                invalidate()
            }
            scrollFractionProvider = {
                val range = (rulerView.measuredWidth - timelineScroll.width).coerceAtLeast(0)
                if (range == 0) 0f else timelineScroll.scrollX.toFloat() / range
            }
            thumbFractionProvider = {
                val contentWidth = rulerView.measuredWidth
                if (contentWidth <= 0) 1f
                else (timelineScroll.width.toFloat() / contentWidth).coerceIn(0f, 1f)
            }
        }
        addView(scrollbar, LayoutParams(LayoutParams.MATCH_PARENT, dp(10)))
    }

    /** Set the clip's visible frame range and resize the scrollable ruler accordingly. */
    fun setFrameRange(startFrame: Int, endFrame: Int) {
        frameRangeStart = startFrame.coerceAtLeast(1)
        frameRangeEnd = endFrame.coerceAtLeast(frameRangeStart)
        rulerView.setFrameRange(frameRangeStart, frameRangeEnd)
        rulerView.layoutParams = rulerView.layoutParams.apply { width = contentWidthPx() }
        rulerView.requestLayout()
        setPlayheadFrame(rulerView.playheadFrame)
        scrollbar.invalidate()
    }

    /** Set the frames that should display a diamond overlay. Numbers remain underneath. */
    fun setKeyframeFrames(frames: Set<Int>) {
        rulerView.setKeyframeFrames(frames)
    }

    fun hasKeyframeAt(frame: Int): Boolean = rulerView.hasKeyframeAt(frame)

    /** Every visible frame has a guide diamond from the moment the timeline opens. */
    fun hasDiamondMarkerAt(frame: Int): Boolean = rulerView.hasDiamondMarkerAt(frame)

    /** The playback controller updates this frame; increasing moves right, decreasing moves left. */
    fun setPlayheadFrame(frame: Int) {
        val clampedFrame = frame.coerceIn(frameRangeStart, frameRangeEnd)
        rulerView.setPlayheadFrame(clampedFrame)
        val targetX = rulerView.frameCenterPx(clampedFrame)
        val left = timelineScroll.scrollX
        val right = left + timelineScroll.width
        if (targetX < left || targetX > right) {
            timelineScroll.smoothScrollTo((targetX - timelineScroll.width / 2f).coerceAtLeast(0f).roundToInt(), 0)
        }
    }

    fun playheadFrame(): Int = rulerView.playheadFrame

    /** All timeline markers use one shared horizontal coordinate per frame. */
    fun rulerTickCenterPx(frame: Int): Float = rulerView.frameCenterPx(frame)
    fun frameNumberCenterPx(frame: Int): Float = rulerView.frameCenterPx(frame)
    fun keyframeDiamondCenterPx(frame: Int): Float = rulerView.frameCenterPx(frame)
    fun playheadCenterPx(frame: Int): Float = rulerView.frameCenterPx(frame)

    fun setTimelineWidthPx(widthPx: Int) {
        val params = layoutParams ?: LayoutParams(widthPx, LayoutParams.MATCH_PARENT)
        params.width = widthPx
        layoutParams = params
    }

    private fun contentWidthPx(): Int =
        dp((frameRangeEnd - frameRangeStart) * TimelineRulerView.FRAME_SPACING_DP + 20)

    private fun dp(value: Int): Int = (value * density).toInt()

    /** Uses the long-standing onScrollChanged callback for API/Robolectric compatibility. */
    private class TimelineScrollView(
        context: Context,
        private val onScrollChangedCallback: () -> Unit
    ) : HorizontalScrollView(context) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            val handled = super.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return handled
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            onScrollChangedCallback()
        }
    }

    private class TimelineRulerView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(145, 170, 202)
            strokeWidth = dp(1).toFloat()
        }
        private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(205, 220, 240)
            textSize = dp(11).toFloat()
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.MONOSPACE
        }
        private val diamondFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 235, 166, 65)
            style = Paint.Style.FILL
        }
        private val diamondOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(235, 166, 65)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        }
        private val playheadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(65, 160, 255)
            strokeWidth = dp(2).toFloat()
        }
        private val diamondPath = Path()
        private var keyframeFrames: Set<Int> = emptySet()
        private var frameRangeStart: Int = 1
        private var frameRangeEnd: Int = FRAME_COUNT
        var playheadFrame: Int = 1
            private set

        init {
            contentDescription = "Ruler with frame numbers, keyframe overlays and playhead"
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }

        fun setFrameRange(startFrame: Int, endFrame: Int) {
            frameRangeStart = startFrame.coerceAtLeast(1)
            frameRangeEnd = endFrame.coerceAtLeast(frameRangeStart)
            keyframeFrames = keyframeFrames.filter { it in frameRangeStart..frameRangeEnd }.toSet()
            playheadFrame = playheadFrame.coerceIn(frameRangeStart, frameRangeEnd)
            invalidate()
        }

        fun setKeyframeFrames(frames: Set<Int>) {
            keyframeFrames = frames.filter { it in frameRangeStart..frameRangeEnd }.toSet()
            invalidate()
        }

        fun hasKeyframeAt(frame: Int): Boolean = frame in keyframeFrames

        fun hasDiamondMarkerAt(frame: Int): Boolean = frame in frameRangeStart..frameRangeEnd

        fun setPlayheadFrame(frame: Int) {
            playheadFrame = frame.coerceIn(frameRangeStart, frameRangeEnd)
            invalidate()
        }

        fun frameCenterPx(frame: Int): Float =
            dp(10).toFloat() + (frame.coerceIn(frameRangeStart, frameRangeEnd) - frameRangeStart) * dp(FRAME_SPACING_DP)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val baselineY = dp(21).toFloat()
            canvas.drawLine(dp(10).toFloat(), baselineY, width - dp(10).toFloat(), baselineY, linePaint)

            // Only visit frames intersecting the current viewport. A long clip may
            // contain 1,000 frames, but a phone typically displays only a few dozen.
            val spacingPx = dp(FRAME_SPACING_DP).coerceAtLeast(1)
            val clip = canvas.clipBounds
            val firstVisibleFrame = (
                frameRangeStart + kotlin.math.floor((clip.left - dp(10)) / spacingPx.toFloat()).toInt() - 1
            ).coerceIn(frameRangeStart, frameRangeEnd)
            val lastVisibleFrame = (
                frameRangeStart + kotlin.math.floor((clip.right - dp(10)) / spacingPx.toFloat()).toInt() + 1
            ).coerceIn(frameRangeStart, frameRangeEnd)

            // Keep the playhead behind frame labels so it does not obscure numbers.
            val playheadX = frameCenterPx(playheadFrame)
            canvas.drawLine(playheadX, 0f, playheadX, height.toFloat(), playheadPaint)

            for (frame in firstVisibleFrame..lastVisibleFrame) {
                val x = frameCenterPx(frame)

                // Long ticks are directly above their numbers; short ticks sit between them.
                canvas.drawLine(x, 0f, x, baselineY, linePaint)
                if (frame < frameRangeEnd) {
                    for (part in 1..3) {
                        val minorX = x + spacingPx * (part / 4f)
                        canvas.drawLine(minorX, dp(9).toFloat(), minorX, baselineY, linePaint)
                    }
                }

                // A subtle guide diamond is visible on every frame. Actual
                // keyframes use a stronger fill/outline but remain separate data.
                val centerY = dp(35).toFloat()
                val radius = dp(6).toFloat()
                val isKeyframe = frame in keyframeFrames
                diamondFillPaint.color = if (isKeyframe) {
                    Color.argb(185, 235, 166, 65)
                } else {
                    Color.argb(88, 235, 166, 65)
                }
                diamondOutlinePaint.color = if (isKeyframe) {
                    Color.rgb(255, 190, 80)
                } else {
                    Color.argb(175, 235, 166, 65)
                }
                diamondPath.reset()
                diamondPath.moveTo(x, centerY - radius)
                diamondPath.lineTo(x + radius, centerY)
                diamondPath.lineTo(x, centerY + radius)
                diamondPath.lineTo(x - radius, centerY)
                diamondPath.close()
                canvas.drawPath(diamondPath, diamondFillPaint)
                canvas.drawPath(diamondPath, diamondOutlinePaint)

                canvas.drawText(frame.toString(), x, dp(39).toFloat(), numberPaint)
            }
            canvas.drawCircle(playheadX, dp(3).toFloat(), dp(3).toFloat(), playheadPaint)
        }

        private fun dp(value: Int): Int = (value * density).toInt()

        companion object {
            const val FRAME_COUNT = 24
            const val FRAME_SPACING_DP = 42
        }
    }

    private class TimelineScrollbarView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 145, 170, 202)
            strokeWidth = dp(3).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(75, 145, 220)
            strokeWidth = dp(5).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        var scrollFractionProvider: (() -> Float)? = null
        var thumbFractionProvider: (() -> Float)? = null
        var onScrollFractionChanged: ((Float) -> Unit)? = null
        private var dragging = false
        private var dragOffset = 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val centerY = height / 2f
            val inset = dp(4).toFloat()
            val trackLength = (width - inset * 2f).coerceAtLeast(0f)
            val trackEnd = inset + trackLength
            canvas.drawLine(inset, centerY, trackEnd, centerY, trackPaint)
            val thumbWidth = thumbWidthPx(trackLength)
            val travel = (trackLength - thumbWidth).coerceAtLeast(0f)
            val fraction = (scrollFractionProvider?.invoke() ?: 0f).coerceIn(0f, 1f)
            val thumbStart = inset + travel * fraction
            canvas.drawLine(thumbStart, centerY, thumbStart + thumbWidth, centerY, thumbPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    dragging = true
                    val inset = dp(4).toFloat()
                    val trackLength = (width - inset * 2f).coerceAtLeast(0f)
                    val thumbWidth = thumbWidthPx(trackLength)
                    val travel = (trackLength - thumbWidth).coerceAtLeast(0f)
                    val fraction = (scrollFractionProvider?.invoke() ?: 0f).coerceIn(0f, 1f)
                    val thumbStart = inset + travel * fraction
                    dragOffset = if (event.x in thumbStart..(thumbStart + thumbWidth)) {
                        event.x - thumbStart
                    } else {
                        thumbWidth / 2f
                    }
                    updateFromTouch(event.x)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        updateFromTouch(event.x)
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasDragging = dragging
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                    return wasDragging
                }
            }
            return dragging
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        private fun thumbWidthPx(trackLength: Float): Float {
            if (trackLength <= 0f) return 0f
            val visibleFraction = (thumbFractionProvider?.invoke() ?: 1f).coerceIn(0f, 1f)
            return max(dp(28).toFloat(), trackLength * visibleFraction).coerceAtMost(trackLength)
        }

        private fun updateFromTouch(x: Float) {
            val inset = dp(4).toFloat()
            val trackLength = (width - inset * 2f).coerceAtLeast(0f)
            val thumbWidth = thumbWidthPx(trackLength)
            val travel = (trackLength - thumbWidth).coerceAtLeast(0f)
            val start = (x - dragOffset - inset).coerceIn(0f, travel)
            val fraction = if (travel <= 0f) 0f else start / travel
            onScrollFractionChanged?.invoke(fraction)
        }

        private fun dp(value: Int): Int = (value * density).toInt()
    }
}
