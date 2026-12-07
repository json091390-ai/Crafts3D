package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import com.crafts3d.ph.animation.AnimationState
import com.crafts3d.ph.animation.AnimationStateMode

/**
 * Horizontal state strip. Every State owns an independent, full-height KeyframeTimeline.
 * Long-pressing a State letter resizes that same State's timeline.
 */
class TimelinePanel(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val statesRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val statesById = linkedMapOf<String, AnimationState>()
    private val timelinesByState = linkedMapOf<String, KeyframeTimeline>()
    private val expandedStates = mutableSetOf<String>()
    private val keyframeFramesByState = linkedMapOf<String, Set<Int>>()
    private var activeState: String? = null
    var onAddState: (() -> Unit)? = null
    var onSelectState: ((String) -> Unit)? = null
    var onToggleStateMode: ((String) -> Unit)? = null
    private var frameRangeStart: Int = 1
    private var frameRangeEnd: Int = 24
    private var currentPlayheadFrame: Int = 1

    private val minTimelineWidth = dp(116)
    private val maxTimelineWidth = dp(480)
    private val defaultTimelineWidth = dp(170)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = "Timeline Panel"
        setPadding(dp(8), 0, dp(8), 0)
        background = panelBackground()

        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(statesRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addStateButton()
    }

    fun stateCount(): Int = statesById.size

    /** Updates only the currently active State timeline; other States retain their own markers. */
    fun setKeyframeFrames(frames: Set<Int>) {
        val state = activeState ?: statesById.keys.firstOrNull() ?: return
        setKeyframeFrames(state, frames)
    }

    /** Explicit State-scoped marker update for callers that manage multiple animation tracks. */
    fun setKeyframeFrames(state: String, frames: Set<Int>) {
        if (state !in statesById) return
        val stateFrames = frames.toSet()
        keyframeFramesByState[state] = stateFrames
        timelinesByState[state]?.setKeyframeFrames(stateFrames)
    }

    fun activeStateName(): String? = activeState?.let { statesById[it]?.name }
    fun activeStateId(): String? = activeState
    fun refreshStateMode(state: AnimationState) {
        if (state.id !in statesById) return
        statesById[state.id] = state
        var item: LinearLayout? = null
        for (index in 0 until statesRow.childCount) {
            val candidate = statesRow.getChildAt(index) as? LinearLayout ?: continue
            if ((candidate.getChildAt(0)?.tag as? String) == state.id) {
                item = candidate
                break
            }
        }
        val modeButton = item?.getChildAt(1) as? TextView ?: return
        modeButton.text = if (state.mode == AnimationStateMode.CONTINUE_POSE) "C" else "I"
        modeButton.contentDescription = stateModeDescription(state)
        modeButton.background = pillBackground(
            if (state.mode == AnimationStateMode.CONTINUE_POSE) Color.argb(75, 85, 145, 195)
            else Color.argb(105, 145, 105, 190)
        )
    }

    private fun stateModeDescription(state: AnimationState): String =
        "Change State ${state.name} mode from ${if (state.mode == AnimationStateMode.CONTINUE_POSE) "Continue Pose" else "Independent"}"
    fun setActiveStateId(stateId: String?) {
        require(stateId == null || stateId in statesById) { "Active State must exist in the timeline" }
        activeState = stateId
        refreshStateStyles()
    }

    /** Rebuilds the visible State strip from the persistent model, keyed by stable IDs. */
    fun setAnimationStates(states: List<AnimationState>, activeStateId: String?) {
        val expanded = expandedStates.toSet()
        statesById.clear()
        states.forEach { state ->
            statesById[state.id] = state
            keyframeFramesByState[state.id] = state.tracks.flatMap { it.keyframes }.map { it.frame }.toSet()
        }
        keyframeFramesByState.keys.retainAll(statesById.keys)
        timelinesByState.keys.retainAll(statesById.keys)
        expandedStates.retainAll(statesById.keys)
        activeState = activeStateId?.takeIf { it in statesById }
        statesRow.removeAllViews()
        states.forEachIndexed { index, state -> addStateItem(state, index, state.id in expanded) }
        refreshStateStyles()
    }

    fun setFrameRange(startFrame: Int, endFrame: Int) {
        frameRangeStart = startFrame.coerceAtLeast(1)
        frameRangeEnd = endFrame.coerceAtLeast(frameRangeStart)
        currentPlayheadFrame = currentPlayheadFrame.coerceIn(frameRangeStart, frameRangeEnd)
        timelinesByState.values.forEach { timeline ->
            timeline.setFrameRange(frameRangeStart, frameRangeEnd)
            timeline.setPlayheadFrame(currentPlayheadFrame)
        }
        keyframeFramesByState.keys.toList().forEach { state ->
            setKeyframeFrames(state, keyframeFramesByState[state].orEmpty())
        }
    }

    fun setPlayheadFrame(frame: Int) {
        currentPlayheadFrame = frame.coerceIn(frameRangeStart, frameRangeEnd)
        timelinesByState.values.forEach { it.setPlayheadFrame(currentPlayheadFrame) }
    }

    fun isStateTimelineVisible(state: String): Boolean =
        timelinesByState[state]?.visibility == View.VISIBLE

    fun timelineForState(state: String): KeyframeTimeline? = timelinesByState[state]

    /** Public for deterministic regression coverage; the State's own letter calls this path. */
    fun resizeTimeline(state: String, deltaPx: Int): Int {
        if (state !in statesById) return 0
        val timeline = timelinesByState[state] ?: return 0
        val currentWidth = timeline.layoutParams?.width ?: defaultTimelineWidth
        val newWidth = (currentWidth + deltaPx).coerceIn(minTimelineWidth, maxTimelineWidth)
        timeline.setTimelineWidthPx(newWidth)
        return newWidth
    }

    private fun addStateButton() {
        val button = TextView(context).apply {
            text = "+ State"
            textSize = 11f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(220, 232, 248))
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            background = pillBackground(Color.argb(75, 95, 145, 205))
            contentDescription = "Add State"
            isClickable = true
            isFocusable = true
            setOnClickListener { onAddState?.invoke() }
        }
        addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply {
            marginStart = dp(6)
        })
    }

    private fun addStateItem(state: AnimationState, index: Int, expanded: Boolean) {
        val id = state.id
        keyframeFramesByState.putIfAbsent(id, state.tracks.flatMap { it.keyframes }.map { it.frame }.toSet())
        val stateItem = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Animation State ${state.name}"
        }
        val timeline = KeyframeTimeline(context, id).apply {
            visibility = if (expanded) View.VISIBLE else View.GONE
            setFrameRange(frameRangeStart, frameRangeEnd)
            setKeyframeFrames(keyframeFramesByState.getValue(id))
            setPlayheadFrame(currentPlayheadFrame)
        }
        timelinesByState[id] = timeline
        val stateView = StateHandleView(
            context = context,
            onTap = { toggleState(id) },
            onResize = { delta -> resizeTimeline(id, delta) }
        ).apply {
            text = alphabeticName(index)
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(220, 232, 248))
            minWidth = dp(36)
            setPadding(dp(8), 0, dp(8), 0)
            contentDescription = "State ${state.name}"
            tag = id
            background = pillBackground(Color.argb(65, 100, 130, 170))
        }
        stateItem.addView(stateView, LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        val modeButton = TextView(context).apply {
            text = if (state.mode == AnimationStateMode.CONTINUE_POSE) "C" else "I"
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = stateModeDescription(state)
            isClickable = true
            isFocusable = true
            background = pillBackground(
                if (state.mode == AnimationStateMode.CONTINUE_POSE) Color.argb(75, 85, 145, 195)
                else Color.argb(105, 145, 105, 190)
            )
            setOnClickListener { onToggleStateMode?.invoke(id) }
        }
        stateItem.addView(modeButton, LayoutParams(dp(26), dp(26)).apply {
            marginStart = dp(3)
            marginEnd = dp(2)
        })
        stateItem.addView(timeline, LayoutParams(defaultTimelineWidth, LayoutParams.MATCH_PARENT).apply {
            marginStart = dp(3)
        })
        statesRow.addView(stateItem, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply {
            marginEnd = dp(5)
        })
    }

    private fun toggleState(state: String) {
        val timeline = timelinesByState[state] ?: return
        activeState = state
        onSelectState?.invoke(state)
        val shouldOpen = timeline.visibility != View.VISIBLE
        timeline.visibility = if (shouldOpen) View.VISIBLE else View.GONE
        if (shouldOpen) expandedStates.add(state) else expandedStates.remove(state)
        refreshStateStyles()
    }

    private fun refreshStateStyles() {
        for (index in 0 until statesRow.childCount) {
            val item = statesRow.getChildAt(index) as? LinearLayout ?: continue
            val stateView = item.getChildAt(0) as? TextView ?: continue
            val state = stateView.tag as? String ?: continue
            val active = state in expandedStates
            stateView.background = pillBackground(
                if (active) Color.argb(190, 45, 125, 220) else Color.argb(65, 100, 130, 170)
            )
            stateView.setTextColor(if (active) Color.WHITE else Color.rgb(205, 220, 240))
        }
    }

    /**
     * Consumes the complete touch sequence so long-press and horizontal resizing
     * remain attached to the State letter from ACTION_DOWN through ACTION_UP.
     */
    private class StateHandleView(
        context: Context,
        private val onTap: () -> Unit,
        private val onResize: (Int) -> Unit
    ) : AppCompatTextView(context) {
        private val handler = Handler(Looper.getMainLooper())
        private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downRawX = 0f
        private var lastRawX = 0f
        private var downRawY = 0f
        private var resizing = false
        private var longPressTriggered = false

        private val beginResize = Runnable {
            resizing = true
            longPressTriggered = true
            parent?.requestDisallowInterceptTouchEvent(true)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.removeCallbacks(beginResize)
                    downRawX = event.rawX
                    lastRawX = event.rawX
                    downRawY = event.rawY
                    resizing = false
                    longPressTriggered = false
                    isPressed = true
                    handler.postDelayed(beginResize, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (resizing) {
                        val delta = (event.rawX - lastRawX).toInt()
                        if (delta != 0) {
                            onResize(delta)
                            lastRawX = event.rawX
                        }
                        return true
                    }
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (dx * dx + dy * dy > touchSlop * touchSlop) {
                        handler.removeCallbacks(beginResize)
                    }
                    return true
                }

                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(beginResize)
                    isPressed = false
                    val wasResizing = resizing || longPressTriggered
                    resizing = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (!wasResizing) performClick()
                    return true
                }

                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(beginResize)
                    isPressed = false
                    resizing = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            onTap()
            return true
        }
    }

    private fun alphabeticName(index: Int): String {
        var value = index + 1
        val result = StringBuilder()
        while (value > 0) {
            value--
            result.insert(0, ('A'.code + value % 26).toChar())
            value /= 26
        }
        return result.toString()
    }

    private fun panelBackground() = GradientDrawable().apply {
        setColor(Color.argb(115, 35, 48, 68))
        cornerRadius = dp(8).toFloat()
        setStroke(dp(1), Color.argb(55, 155, 185, 220))
    }

    private fun pillBackground(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(6).toFloat()
        setStroke(dp(1), Color.argb(65, 175, 200, 230))
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
