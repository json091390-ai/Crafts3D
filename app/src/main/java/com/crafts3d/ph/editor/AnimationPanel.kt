package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
import com.crafts3d.ph.animation.AnimationChannel
import com.crafts3d.ph.animation.AnimationInterpolation
import com.crafts3d.ph.animation.AnimationState

/**
 * Native animation transport and keyframe authoring controls.
 * Each State owns an independent full-height KeyframeTimeline.
 */
class AnimationPanel(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    val timelinePanel: TimelinePanel
    var onPlay: (() -> Unit)? = null
    var onPause: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
    var onSeek: ((Int) -> Unit)? = null
    var onLoopChanged: ((Boolean) -> Unit)? = null
    var onAutoKeyChanged: ((Boolean) -> Unit)? = null
    var onClipSelected: ((String) -> Unit)? = null
    var onCreateClip: (() -> Unit)? = null
    var onRenameClip: (() -> Unit)? = null
    var onDeleteClip: (() -> Unit)? = null
    var onAddState: (() -> Unit)? = null
    var onSelectState: ((String) -> Unit)? = null
    var onToggleStateMode: ((String) -> Unit)? = null
    private lateinit var clipSelector: Spinner
    private var clipIds: List<String> = emptyList()
    private var updatingClipSelector = false
    var onAddKeyframe: ((Int, AnimationChannel, AnimationInterpolation) -> Unit)? = null
    var onEditKeyframe: ((Int, AnimationChannel) -> Unit)? = null
    var onDeleteKeyframe: ((Int, AnimationChannel) -> Unit)? = null
    var onCopyKeyframes: ((Int) -> Unit)? = null
    var onPasteKeyframes: ((Int) -> Unit)? = null
    var onMoveKeyframes: ((Int) -> Unit)? = null
    var onUndo: (() -> Unit)? = null
    var onRedo: (() -> Unit)? = null
    private lateinit var undoButton: TextView
    private lateinit var redoButton: TextView
    private var selectedInterpolation = AnimationInterpolation.LINEAR
    private lateinit var interpolationButtonLabel: TextView
    private var selectedChannel = AnimationChannel.POSITION
    private lateinit var channelButtonLabel: TextView
    private var looping = true
    private var autoKeyEnabled = false
    private var displayedFrame = 1
    private var frameRangeStart = 1
    private var frameRangeEnd = 24
    private lateinit var frameLabel: TextView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = "Animation Panel"
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply {
            setColor(Color.argb(244, 15, 22, 34))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.argb(75, 150, 180, 215))
        }
        elevation = dp(10).toFloat()

        val heading = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "ANIMATION CLIP"
                setTextColor(Color.rgb(225, 234, 246))
                textSize = 9f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            clipSelector = Spinner(context).apply {
                setBackgroundColor(Color.argb(90, 90, 125, 170))
                onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        if (!updatingClipSelector) clipIds.getOrNull(position)?.let { onClipSelected?.invoke(it) }
                    }
                }
            }
            addView(clipSelector, LayoutParams(dp(132), dp(30)))
            val clipActions = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            clipActions.addView(clipActionButton("+", "Create animation clip") { onCreateClip?.invoke() })
            clipActions.addView(clipActionButton("✎", "Rename animation clip") { onRenameClip?.invoke() })
            clipActions.addView(clipActionButton("−", "Delete animation clip") { onDeleteClip?.invoke() })
            addView(clipActions, LayoutParams(LayoutParams.WRAP_CONTENT, dp(24)))
        }
        addView(heading, LayoutParams(dp(142), LayoutParams.MATCH_PARENT))

        addView(View(context).apply {
            setBackgroundColor(Color.argb(90, 125, 150, 180))
        }, LayoutParams(dp(1), LayoutParams.MATCH_PARENT).apply {
            marginEnd = dp(8)
        })

        val transport = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
        }
        val transportButtons = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun transportButton(label: String, description: String, action: () -> Unit) =
            TextView(context).apply {
                text = label
                contentDescription = description
                textSize = 10f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(225, 235, 248))
                setPadding(dp(6), dp(4), dp(6), dp(4))
                background = GradientDrawable().apply {
                    setColor(Color.argb(75, 90, 125, 170))
                    cornerRadius = dp(5).toFloat()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        transportButtons.addView(transportButton("◀", "Previous frame") {
            displayedFrame = (displayedFrame - 1).coerceAtLeast(frameRangeStart)
            onSeek?.invoke(displayedFrame)
            refreshFrameLabel()
        })
        transportButtons.addView(transportButton("▶", "Play animation") { onPlay?.invoke() })
        transportButtons.addView(transportButton("Ⅱ", "Pause animation") { onPause?.invoke() })
        transportButtons.addView(transportButton("■", "Stop animation") {
            displayedFrame = frameRangeStart
            onStop?.invoke()
            refreshFrameLabel()
        })
        transportButtons.addView(transportButton("▶|", "Next frame") {
            displayedFrame = (displayedFrame + 1).coerceAtMost(frameRangeEnd)
            onSeek?.invoke(displayedFrame)
            refreshFrameLabel()
        })
        transport.addView(transportButtons, LayoutParams(LayoutParams.WRAP_CONTENT, 0, 1f))
        frameLabel = TextView(context).apply {
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(165, 190, 220))
            text = "FRAME 1 / 24"
        }
        transport.addView(frameLabel, LayoutParams(LayoutParams.MATCH_PARENT, dp(18)))
        var loopToggle: TextView? = null
        loopToggle = transportButton("LOOP ✓", "Toggle animation loop") {
            looping = !looping
            loopToggle?.text = if (looping) "LOOP ✓" else "LOOP —"
            onLoopChanged?.invoke(looping)
        }
        val keyframeControls = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        keyframeControls.addView(loopToggle!!, LayoutParams(LayoutParams.WRAP_CONTENT, dp(22)))
        var autoKeyToggle: TextView? = null
        autoKeyToggle = transportButton("AUTO —", "Toggle automatic keyframe recording") {
            autoKeyEnabled = !autoKeyEnabled
            autoKeyToggle?.text = if (autoKeyEnabled) "AUTO ✓" else "AUTO —"
            onAutoKeyChanged?.invoke(autoKeyEnabled)
        }
        keyframeControls.addView(autoKeyToggle!!, LayoutParams(LayoutParams.WRAP_CONTENT, dp(22)).apply {
            marginStart = dp(4)
        })
        val channelButton = transportButton("POS", "Cycle animation channel") {
            selectedChannel = when (selectedChannel) {
                AnimationChannel.POSITION -> AnimationChannel.ROTATION
                AnimationChannel.ROTATION -> AnimationChannel.SCALE
                AnimationChannel.SCALE -> AnimationChannel.POSITION
            }
            channelButtonLabel.text = when (selectedChannel) {
                AnimationChannel.POSITION -> "POS"
                AnimationChannel.ROTATION -> "ROT"
                AnimationChannel.SCALE -> "SCL"
            }
        }
        channelButtonLabel = channelButton
        keyframeControls.addView(channelButton, LayoutParams(dp(42), dp(22)).apply {
            marginStart = dp(4)
        })
        val interpolationButton = transportButton("LIN", "Cycle keyframe interpolation") {
            selectedInterpolation = when (selectedInterpolation) {
                AnimationInterpolation.LINEAR -> AnimationInterpolation.EASE_IN
                AnimationInterpolation.EASE_IN -> AnimationInterpolation.EASE_OUT
                AnimationInterpolation.EASE_OUT -> AnimationInterpolation.EASE_IN_OUT
                AnimationInterpolation.EASE_IN_OUT -> AnimationInterpolation.BOUNCE
                AnimationInterpolation.BOUNCE -> AnimationInterpolation.ANTICIPATION
                AnimationInterpolation.ANTICIPATION -> AnimationInterpolation.SPRING_DAMPING
                AnimationInterpolation.SPRING_DAMPING -> AnimationInterpolation.LINEAR
            }
            interpolationButtonLabel.text = when (selectedInterpolation) {
                AnimationInterpolation.LINEAR -> "LIN"
                AnimationInterpolation.EASE_IN -> "IN"
                AnimationInterpolation.EASE_OUT -> "OUT"
                AnimationInterpolation.EASE_IN_OUT -> "INOUT"
                AnimationInterpolation.BOUNCE -> "BNC"
                AnimationInterpolation.ANTICIPATION -> "ANT"
                AnimationInterpolation.SPRING_DAMPING -> "SPR"
            }
        }
        interpolationButtonLabel = interpolationButton
        keyframeControls.addView(interpolationButton, LayoutParams(dp(42), dp(22)).apply {
            marginStart = dp(4)
        })
        keyframeControls.addView(transportButton("◆", "Add keyframe for selected object and channel") {
            onAddKeyframe?.invoke(displayedFrame, selectedChannel, selectedInterpolation)
        }, LayoutParams(dp(28), dp(22)).apply {
            marginStart = dp(4)
        })
        keyframeControls.addView(transportButton("EDIT", "Edit selected frame keyframe values") {
            onEditKeyframe?.invoke(displayedFrame, selectedChannel)
        }, LayoutParams(dp(34), dp(22)).apply {
            marginStart = dp(4)
        })
        keyframeControls.addView(transportButton("DEL", "Delete keyframe at selected frame") {
            onDeleteKeyframe?.invoke(displayedFrame, selectedChannel)
        }, LayoutParams(dp(34), dp(22)).apply {
            marginStart = dp(4)
        })
        keyframeControls.addView(transportButton("COPY", "Copy all keyframes at selected frame") {
            onCopyKeyframes?.invoke(displayedFrame)
        }, LayoutParams(dp(42), dp(22)).apply { marginStart = dp(4) })
        keyframeControls.addView(transportButton("PASTE", "Paste copied keyframes at selected frame") {
            onPasteKeyframes?.invoke(displayedFrame)
        }, LayoutParams(dp(46), dp(22)).apply { marginStart = dp(4) })
        keyframeControls.addView(transportButton("MOVE", "Move all keyframes from selected frame") {
            onMoveKeyframes?.invoke(displayedFrame)
        }, LayoutParams(dp(42), dp(22)).apply { marginStart = dp(4) })
        undoButton = transportButton("↶", "Undo animation edit") { onUndo?.invoke() }.apply { isEnabled = false; alpha = 0.45f }
        keyframeControls.addView(undoButton, LayoutParams(dp(30), dp(22)).apply { marginStart = dp(4) })
        redoButton = transportButton("↷", "Redo animation edit") { onRedo?.invoke() }.apply { isEnabled = false; alpha = 0.45f }
        keyframeControls.addView(redoButton, LayoutParams(dp(30), dp(22)).apply { marginStart = dp(4) })
        val keyframeControlsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(keyframeControls, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        transport.addView(keyframeControlsScroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(26)))

        addView(transport, LayoutParams(dp(164), LayoutParams.MATCH_PARENT).apply {
            marginStart = dp(7)
            marginEnd = dp(7)
        })
        timelinePanel = TimelinePanel(context).apply {
            onAddState = { this@AnimationPanel.onAddState?.invoke() }
            onSelectState = { stateId -> this@AnimationPanel.onSelectState?.invoke(stateId) }
            onToggleStateMode = { stateId -> this@AnimationPanel.onToggleStateMode?.invoke(stateId) }
        }
        addView(timelinePanel, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    fun setClipOptions(clips: List<Pair<String, String>>, activeClipId: String?) {
        updatingClipSelector = true
        clipIds = clips.map { it.first }
        val adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, clips.map { it.second }).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        clipSelector.adapter = adapter
        val selectedIndex = clips.indexOfFirst { it.first == activeClipId }
        if (selectedIndex >= 0) clipSelector.setSelection(selectedIndex, false)
        clipSelector.isEnabled = clips.isNotEmpty()
        updatingClipSelector = false
    }

    private fun clipActionButton(label: String, description: String, action: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            contentDescription = description
            gravity = Gravity.CENTER
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(225, 235, 248))
            setPadding(dp(6), 0, dp(6), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    fun setUndoRedoEnabled(canUndo: Boolean, canRedo: Boolean) {
        if (!::undoButton.isInitialized || !::redoButton.isInitialized) return
        undoButton.isEnabled = canUndo
        undoButton.alpha = if (canUndo) 1f else 0.45f
        redoButton.isEnabled = canRedo
        redoButton.alpha = if (canRedo) 1f else 0.45f
    }

    fun currentInterpolation(): AnimationInterpolation = selectedInterpolation
    fun isAutoKeyEnabled(): Boolean = autoKeyEnabled

    fun setDisplayedFrame(frame: Int) {
        displayedFrame = frame.coerceIn(frameRangeStart, frameRangeEnd)
        refreshFrameLabel()
    }

    fun setFrameRange(startFrame: Int, endFrame: Int) {
        frameRangeStart = startFrame.coerceAtLeast(1)
        frameRangeEnd = endFrame.coerceAtLeast(frameRangeStart)
        displayedFrame = displayedFrame.coerceIn(frameRangeStart, frameRangeEnd)
        timelinePanel.setFrameRange(frameRangeStart, frameRangeEnd)
        timelinePanel.setPlayheadFrame(displayedFrame)
        refreshFrameLabel()
    }

    fun setKeyframeFrames(frames: Set<Int>) { timelinePanel.setKeyframeFrames(frames) }
    fun setAnimationStates(states: List<AnimationState>, activeStateId: String?) {
        timelinePanel.setAnimationStates(states, activeStateId)
    }
    fun setActiveAnimationState(activeStateId: String?) {
        timelinePanel.setActiveStateId(activeStateId)
    }
    fun refreshAnimationStateMode(state: AnimationState) {
        timelinePanel.refreshStateMode(state)
    }
    fun setPlayheadFrame(frame: Int) {
        setDisplayedFrame(frame)
        timelinePanel.setPlayheadFrame(frame)
    }

    private fun refreshFrameLabel() {
        if (::frameLabel.isInitialized) frameLabel.text = "FRAME $displayedFrame  ·  $frameRangeStart–$frameRangeEnd"
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
