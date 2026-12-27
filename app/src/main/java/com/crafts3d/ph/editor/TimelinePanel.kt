package com.crafts3d.ph.editor

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import com.crafts3d.ph.animation.AnimationStateSnapshot
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.abs

/** Immutable current playhead information for the active State. */
data class TimelinePlaybackSnapshot(
    val stateId: String,
    val currentFrame: Int,
    val startFrame: Int,
    val endFrame: Int
)

/**
 * Horizontally ordered State items. Each State owns its own timeline.
 * The panel is a bounded viewport; only its State/timeline content scrolls.
 */
class TimelinePanel(context: Context) : HorizontalScrollView(context) {
    private var stateCount = 0
    private var activeTimeline: KeyframeTimeline? = null
    private val timelinesByState = linkedMapOf<String, KeyframeTimeline>()
    private var importedAnimationKeyframes: List<Int> = emptyList()
    private var importedAnimationStateId: String? = null
    private val stateContainer = LinearLayout(context)

    /** The embedded source clip belongs only to the original imported-animation State. */
    fun isImportedAnimationState(stateId: String): Boolean =
        importedAnimationStateId == stateId

    fun isImportedAnimationKeyframe(stateId: String, frame: Int): Boolean =
        isImportedAnimationState(stateId) &&
            timelinesByState[stateId]?.isImportedKeyframe(frame) == true

    fun forgetImportedAnimationKeyframe(frame: Int) {
        importedAnimationKeyframes = importedAnimationKeyframes.filterNot { it == frame }
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout()
    var onAddKeyframeRequested: ((String, Int, Int, Int) -> Boolean)? = null
    var onDeleteKeyframeRequested: ((String, Int) -> Boolean)? = null
    var onDeleteStateRequested: ((String) -> Boolean)? = null
    var onFrameChanged: ((String, Int) -> Unit)? = null
    var onFrameRangeChanged: ((String, Int, Int) -> Unit)? = null

    /** Returns the selected keyframe frame for the active State, if any. */
    fun activeSelectedKeyframe(): Int? = activeTimeline?.getSelectedKeyframe()

    fun activeTimelineSnapshot(): TimelinePlaybackSnapshot? {
        val timeline = activeTimeline ?: return null
        return TimelinePlaybackSnapshot(
            timeline.stateId,
            timeline.getCurrentFrame(),
            timeline.getStartFrame(),
            timeline.getEndFrame()
        )
    }

    /** Rebuilds the visible State rows from the animation data loaded with a project. */
    fun restoreStates(
        snapshots: List<AnimationStateSnapshot>,
        activeStateId: String?,
        activeFrame: Int?
    ) {
        if (stateContainer.childCount > 1) {
            stateContainer.removeViews(0, stateContainer.childCount - 1)
        }
        timelinesByState.clear()
        activeTimeline = null
        stateCount = 0
        snapshots.forEach { addStateBadge(it) }

        val targetId = activeStateId ?: snapshots.firstOrNull()?.stateId
        val target = targetId?.let { timelinesByState[it] }
        activeTimeline = target
        if (target != null) {
            val frame = activeFrame ?: target.getStartFrame()
            target.setCurrentFrame(frame.coerceIn(target.getStartFrame(), target.getEndFrame()))
            onFrameChanged?.invoke(target.stateId, target.getCurrentFrame())
        }
        stateContainer.requestLayout()
    }

    /** Applies imported glTF source diamonds to every current and future State without creating editable engine tracks. */
    fun setImportedAnimationKeyframes(frames: Collection<Int>) {
        importedAnimationKeyframes = frames.filter { it >= 0 }.distinct().sorted()
        // The imported glTF clip is the source animation for the first State only.
        // User-created States must remain independent and static until their own
        // authored keyframes are scrubbed or Play is pressed.
        importedAnimationStateId = timelinesByState.keys.firstOrNull()
        timelinesByState.values.forEach { timeline ->
            val sourceFrames = if (timeline.stateId == importedAnimationStateId) {
                importedAnimationKeyframes
            } else emptyList()
            timeline.replaceImportedKeyframes(sourceFrames)
            onFrameRangeChanged?.invoke(
                timeline.stateId, timeline.getStartFrame(), timeline.getEndFrame()
            )
        }
    }

    /** Changes the active playhead and routes the frame through the normal scene-update callback. */
    fun setActiveFrame(frame: Int, expectedStateId: String? = null): Boolean {
        val timeline = activeTimeline ?: return false
        if (expectedStateId != null && timeline.stateId != expectedStateId) return false
        timeline.setCurrentFrame(frame)
        return true
    }


    /** State IDs in their visible creation order, used by sequence playback. */
    fun orderedStateIds(): List<String> = timelinesByState.keys.toList()

    /** Activates a State and optionally moves its playhead to the supplied frame. */
    fun activateState(stateId: String, frame: Int? = null): TimelinePlaybackSnapshot? {
        val timeline = timelinesByState[stateId] ?: return null
        activeTimeline = timeline
        val targetFrame = (frame ?: timeline.getCurrentFrame())
            .coerceIn(timeline.getStartFrame(), timeline.getEndFrame())
        timeline.setCurrentFrame(targetFrame)
        onFrameChanged?.invoke(stateId, targetFrame)
        return activeTimelineSnapshot()
    }

    /** Returns the next State in creation order, or null at the final State. */
    fun nextStateId(stateId: String): String? {
        val ids = orderedStateIds()
        val index = ids.indexOf(stateId)
        return if (index >= 0) ids.getOrNull(index + 1) else null
    }

    fun firstStateId(): String? = timelinesByState.keys.firstOrNull()

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        isFillViewport = true
        clipChildren = true
        clipToPadding = true
        setBackgroundColor(Color.TRANSPARENT)

        stateContainer.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = true
            clipToPadding = true
        }
        addView(stateContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

        val addStateButton = AppCompatTextView(context).apply {
            text = "+ State"
            contentDescription = "Add state"
            textSize = 14f
            setTextColor(Color.rgb(215, 224, 238))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(10), 0, dp(10), 0)
            background = roundedOutlineBackground()
            minWidth = dp(76)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)
            ).apply { marginStart = dp(4) }
            setOnClickListener { addStateBadge() }
        }
        stateContainer.addView(addStateButton)
    }

    /** Applies the authoritative engine snapshot to the matching State timeline. */
    fun applyAnimationSnapshot(snapshot: com.crafts3d.ph.animation.AnimationStateSnapshot) {
        val timeline = timelinesByState[snapshot.stateId] ?: return
        timeline.setStartFrame(snapshot.frameRange.start)
        timeline.setEndFrame(snapshot.frameRange.end)
        timeline.replaceKeyframes(snapshot.tracks.flatMap { track -> track.keyframes.map { it.frame } }.distinct())
        timeline.refreshRange()
        if (activeTimeline === timeline) {
            onFrameRangeChanged?.invoke(snapshot.stateId, snapshot.frameRange.start, snapshot.frameRange.end)
            onFrameChanged?.invoke(snapshot.stateId, timeline.getCurrentFrame())
        }
    }

    /** Opens a numeric editor for the active State's Start or End frame. */
    fun promptFrameEdit(editStart: Boolean) {
        val timeline = activeTimeline
        if (timeline == null) {
            Toast.makeText(context, "Add or select a State first.", Toast.LENGTH_SHORT).show()
            return
        }

        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(
                if (editStart) timeline.getStartFrame().toString()
                else timeline.getEndFrame().toString()
            )
            selectAll()
        }
        AlertDialog.Builder(context)
            .setTitle(if (editStart) "Start Frame" else "End Frame")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val value = input.text.toString().toIntOrNull()
                if (value == null) {
                    Toast.makeText(context, "Enter a valid frame number.", Toast.LENGTH_SHORT).show()
                } else if (editStart) {
                    timeline.setStartFrame(value)
                    onFrameRangeChanged?.invoke(
                        timeline.stateId, timeline.getStartFrame(), timeline.getEndFrame()
                    )
                    onFrameChanged?.invoke(timeline.stateId, timeline.getCurrentFrame())
                } else {
                    timeline.setEndFrame(value)
                    onFrameRangeChanged?.invoke(
                        timeline.stateId, timeline.getStartFrame(), timeline.getEndFrame()
                    )
                    onFrameChanged?.invoke(timeline.stateId, timeline.getCurrentFrame())
                }
            }
            .show()
    }

    /** Adds a keyframe to the active State at its current progress-indicator frame. */
    fun addKeyframeToActiveTimeline() {
        val timeline = activeTimeline
        if (timeline == null) {
            Toast.makeText(context, "Add or select a State first.", Toast.LENGTH_SHORT).show()
            return
        }
        if (timeline.visibility != View.VISIBLE) {
            timeline.visibility = View.VISIBLE
            timeline.refreshRange()
            timeline.parent?.requestLayout()
            requestLayout()
        }
        val frame = timeline.getCurrentFrame()
        val accepted = onAddKeyframeRequested?.invoke(
            timeline.stateId, frame, timeline.getStartFrame(), timeline.getEndFrame()
        ) ?: true
        if (!accepted) {
            Toast.makeText(
                context,
                "Select an unlocked object or a bone in the active rig, and choose a frame without a keyframe for that track.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        // Timeline diamonds represent the union of all tracks. A frame may already
        // have a marker for another object/bone while this selected bone receives
        // its first keyframe there, so the marker's add result is not a track result.
        timeline.addKeyframe()
        Toast.makeText(context, "Keyframe recorded at frame " + frame, Toast.LENGTH_SHORT).show()
    }

    /** Deletes only the keyframe diamond selected in the active State. */
    fun deleteSelectedKeyframe() {
        val timeline = activeTimeline
        if (timeline == null) {
            Toast.makeText(context, "Select a State first.", Toast.LENGTH_SHORT).show()
            return
        }
        val selectedFrame = timeline.getSelectedKeyframe()
        if (selectedFrame == null) {
            AlertDialog.Builder(context)
                .setTitle("Delete State " + timeline.stateId + "?")
                .setMessage("This removes this State and all of its timeline keyframes. Other States will remain unchanged.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ ->
                    val removed = onDeleteStateRequested?.invoke(timeline.stateId) ?: false
                    if (removed) {
                        val item = timeline.parent as? View
                        if (item != null) stateContainer.removeView(item)
                        timelinesByState.remove(timeline.stateId)
                        activeTimeline = timelinesByState.values.firstOrNull()
                        activeTimeline?.let { next -> onFrameChanged?.invoke(next.stateId, next.getCurrentFrame()) }
                        stateContainer.requestLayout()
                        Toast.makeText(context, "State " + timeline.stateId + " deleted.", Toast.LENGTH_SHORT).show()
                    } else Toast.makeText(context, "State could not be deleted.", Toast.LENGTH_SHORT).show()
                }
                .show()
            return
        }
        val accepted = onDeleteKeyframeRequested?.invoke(timeline.stateId, selectedFrame) ?: true
        if (!accepted) {
            Toast.makeText(context, "No animation keyframe data exists at this frame.", Toast.LENGTH_SHORT).show()
            return
        }
        if (timeline.deleteSelectedKeyframe()) {
            Toast.makeText(context, "Keyframe deleted from frame " + selectedFrame, Toast.LENGTH_SHORT).show()
        }
    }

    private fun addStateBadge(restoredState: AnimationStateSnapshot? = null) {
        // Visible State IDs are derived from the States that still exist.
        // Reuse the first available letter after deletion instead of retaining a
        // monotonically increasing counter that can point at a deleted State.
        val label = restoredState?.stateId ?: run {
            var nextIndex = 0
            while (timelinesByState.containsKey(stateLabel(nextIndex))) {
                nextIndex++
            }
            stateCount = nextIndex + 1
            stateLabel(nextIndex)
        }
        stateCount = maxOf(stateCount, (timelinesByState.size + 1))
        if (importedAnimationStateId == null && importedAnimationKeyframes.isNotEmpty() &&
            timelinesByState.isEmpty()) {
            // Imported character data can load before State A is created; attach
            // its source diamonds to the first State created after the import.
            importedAnimationStateId = label
        }
        val item = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(60)
            ).apply { marginEnd = dp(4) }
        }

        val timeline = KeyframeTimeline(context).apply {
            stateId = label
            restoredState?.let { snapshot ->
                setStartFrame(snapshot.frameRange.start)
                setEndFrame(snapshot.frameRange.end)
                replaceKeyframes(snapshot.tracks.flatMap { track -> track.keyframes.map { it.frame } })
            }
            replaceImportedKeyframes(
                if (label == importedAnimationStateId) importedAnimationKeyframes else emptyList()
            )
            onFrameChanged = { state, frame -> this@TimelinePanel.onFrameChanged?.invoke(state, frame) }
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(60)
            ).apply { marginStart = dp(4) }
            onActivated = {
                activeTimeline = this
                onFrameChanged?.invoke(stateId, getCurrentFrame())
            }
        }

        val badge = AppCompatTextView(context).apply {
            text = label
            contentDescription = "State " + label + ". Tap to toggle its keyframe timeline; hold and drag horizontally to resize that timeline."
            textSize = 14f
            setTextColor(Color.rgb(215, 224, 238))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = circleOutlineBackground()
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener {
                activeTimeline = timeline
                onFrameChanged?.invoke(timeline.stateId, timeline.getCurrentFrame())
                timeline.visibility = if (timeline.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                if (timeline.visibility == View.VISIBLE) {
                    timeline.refreshRange()
                    item.requestLayout()
                    post { smoothScrollTo(item.left.coerceAtLeast(0), 0) }
                } else {
                    item.requestLayout()
                }
            }
        }

        item.addView(badge)
        item.addView(timeline)
        timelinesByState[label] = timeline
        installPressDrag(badge, item, timeline)
        val addButton = stateContainer.getChildAt(stateContainer.childCount - 1)
        stateContainer.addView(item, stateContainer.indexOfChild(addButton))
        activeTimeline = timeline
        onFrameRangeChanged?.invoke(
            timeline.stateId, timeline.getStartFrame(), timeline.getEndFrame()
        )
        stateContainer.requestLayout()
    }

    /**
     * A short tap toggles the timeline. After a long press, horizontal movement
     * resizes this State's timeline; no resize grip is placed inside the timeline.
     */
    private fun installPressDrag(
        badge: View,
        item: View,
        timeline: KeyframeTimeline
    ) {
        var downX = 0f
        var lastX = 0f
        var resizing = false

        badge.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    lastX = event.rawX
                    resizing = false
                    badge.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val x = event.rawX
                    val heldLongEnough = event.eventTime - event.downTime >= longPressTimeout
                    if (!resizing && heldLongEnough && abs(x - downX) > touchSlop) {
                        resizing = true
                        activeTimeline = timeline
                        if (timeline.visibility != View.VISIBLE) {
                            timeline.visibility = View.VISIBLE
                            timeline.refreshRange()
                            item.requestLayout()
                        }
                    }
                    if (resizing) {
                        val delta = (x - lastX).toInt()
                        if (delta != 0) {
                            timeline.resizeByFromState(delta)
                            lastX = x
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!resizing) badge.performClick()
                    badge.parent?.requestDisallowInterceptTouchEvent(false)
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    badge.parent?.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> true
            }
        }
    }

    private fun stateLabel(index: Int): String {
        var value = index + 1
        val result = StringBuilder()
        while (value > 0) {
            value -= 1
            result.insert(0, ('A'.code + value % 26).toChar())
            value /= 26
        }
        return result.toString()
    }

    private fun circleOutlineBackground() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.TRANSPARENT)
        setStroke(dp(1), Color.rgb(112, 132, 158))
    }

    private fun roundedOutlineBackground() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(6).toFloat()
        setColor(Color.TRANSPARENT)
        setStroke(dp(1), Color.rgb(82, 101, 126))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
