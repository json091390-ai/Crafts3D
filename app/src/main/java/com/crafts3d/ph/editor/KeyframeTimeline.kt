package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Per-State frame ruler. Its width is controlled by the owning State letter.
 * Keyframes and current-frame progress are stored independently for each State.
 */
class KeyframeTimeline(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val frameSpacing = 28f * density
    private var startFrame = 0
    private var endFrame = 0
    private var currentFrame = 0
    private var resizedWidth: Int? = null
    private val keyframes = linkedSetOf<Int>()
    private val importedKeyframes = linkedSetOf<Int>()
    private var selectedKeyframe: Int? = null
    var onActivated: (() -> Unit)? = null
    var stateId: String = ""
    var onFrameChanged: ((String, Int) -> Unit)? = null

    private val frameLayer = FrameLayout(context)
    private val ruler = FrameRuler(context)
    private val progressIndicator = TimelineProgressIndicator(
        context,
        frameSpacing,
        onFrameChanged = { frame ->
            currentFrame = frame
            onActivated?.invoke()
            onFrameChanged?.invoke(stateId, frame)
            refreshVisuals()
        },
        onKeyframeSelected = { frame ->
            currentFrame = frame
            selectedKeyframe = frame
            onActivated?.invoke()
            onFrameChanged?.invoke(stateId, frame)
            refreshVisuals()
        }
    )

    init {
        orientation = HORIZONTAL
        setPadding(dp(4), dp(3), dp(4), dp(3))
        background = GradientDrawable().apply {
            setColor(Color.argb(178, 10, 16, 27))
            cornerRadius = dp(5).toFloat()
            setStroke(dp(1), Color.argb(100, 112, 139, 172))
        }
        clipChildren = true
        clipToPadding = true
        contentDescription = "Keyframe frame ruler. Drag the horizontal progress line to change frame; tap a pink diamond to select its keyframe."

        frameLayer.addView(
            ruler,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        frameLayer.addView(
            progressIndicator,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        addView(frameLayer, LayoutParams(dp(28), LayoutParams.MATCH_PARENT))
        updateExpansion()
    }

    fun getStartFrame(): Int = startFrame

    fun getEndFrame(): Int = endFrame

    fun getCurrentFrame(): Int = currentFrame

    fun getSelectedKeyframe(): Int? = selectedKeyframe

    fun isImportedKeyframe(frame: Int): Boolean = frame in importedKeyframes

    /** Replaces visible keyframe markers from the authoritative AnimationEngine snapshot. */
    fun replaceKeyframes(frames: Collection<Int>) {
        keyframes.clear()
        keyframes.addAll(frames.filter { it in startFrame..endFrame }.sorted())
        if (selectedKeyframe !in keyframes) selectedKeyframe = null
        refreshVisuals()
    }

    /** Replaces read-only diamonds sourced from the imported glTF animation clip. */
    fun replaceImportedKeyframes(frames: Collection<Int>) {
        importedKeyframes.clear()
        importedKeyframes.addAll(frames.filter { it >= startFrame }.sorted())
        if (importedKeyframes.isNotEmpty() && importedKeyframes.max() > endFrame) {
            endFrame = importedKeyframes.max()
            resizedWidth = null
            updateExpansion()
        } else {
            refreshVisuals()
        }
    }

    /** Sets the playhead from playback controls or timeline scrubbing. */
    fun setCurrentFrame(value: Int) {
        currentFrame = value.coerceIn(startFrame, endFrame)
        if (selectedKeyframe != currentFrame) selectedKeyframe = null
        refreshVisuals()
        onActivated?.invoke()
        onFrameChanged?.invoke(stateId, currentFrame)
    }

    fun setStartFrame(value: Int) {
        startFrame = value.coerceAtLeast(0)
        if (endFrame < startFrame) endFrame = startFrame
        currentFrame = currentFrame.coerceIn(startFrame, endFrame)
        selectedKeyframe?.let { if (it !in startFrame..endFrame) selectedKeyframe = null }
        resizedWidth = null
        updateExpansion()
    }

    fun setEndFrame(value: Int) {
        endFrame = value.coerceAtLeast(startFrame)
        currentFrame = currentFrame.coerceIn(startFrame, endFrame)
        selectedKeyframe?.let { if (it !in startFrame..endFrame) selectedKeyframe = null }
        resizedWidth = null
        updateExpansion()
    }

    fun refreshRange() = updateExpansion()

    /** Adds a keyframe at the currently selected frame; returns false for a duplicate. */
    fun addKeyframe(): Boolean {
        currentFrame = currentFrame.coerceIn(startFrame, endFrame)
        val added = keyframes.add(currentFrame)
        selectedKeyframe = currentFrame
        refreshVisuals()
        return added
    }

    /** Removes only the currently selected keyframe. */
    fun deleteSelectedKeyframe(): Boolean {
        val frame = selectedKeyframe ?: return false
        // Imported source diamonds and editable local overrides share one visible
        // frame marker; the owner callback deletes the corresponding source data.
        val removedLocal = keyframes.remove(frame)
        val removedImported = importedKeyframes.remove(frame)
        val removed = removedLocal || removedImported
        selectedKeyframe = null
        refreshVisuals()
        return removed
    }

    /** Called only by the corresponding State letter's hold-and-drag gesture. */
    fun resizeByFromState(deltaPx: Int) {
        if (deltaPx == 0) return
        val current = resizedWidth ?: width.takeIf { it > 0 } ?: naturalWidth()
        resizedWidth = (current + deltaPx).coerceAtLeast(dp(48))
        updateExpansion()
    }

    private fun naturalWidth(): Int {
        val frameCount = (endFrame - startFrame + 1).coerceAtLeast(1)
        return (frameCount * frameSpacing).toInt().coerceAtLeast(dp(28)) + dp(8)
    }

    private fun updateExpansion() {
        val totalWidth = (resizedWidth ?: naturalWidth()).coerceAtLeast(dp(48))
        val rulerWidth = (totalWidth - dp(8)).coerceAtLeast(dp(20))
        frameLayer.layoutParams = frameLayer.layoutParams?.apply { width = rulerWidth }
            ?: LayoutParams(rulerWidth, LayoutParams.MATCH_PARENT)
        layoutParams = layoutParams?.apply {
            width = totalWidth
            height = dp(60)
        } ?: LayoutParams(totalWidth, dp(60))
        refreshVisuals()
        requestLayout()
    }

    private fun refreshVisuals() {
        progressIndicator.updateTimeline(
            startFrame = startFrame,
            endFrame = endFrame,
            currentFrame = currentFrame,
            keyframes = (keyframes + importedKeyframes).toSet(),
            selectedKeyframe = selectedKeyframe
        )
        ruler.invalidate()
    }

    private inner class FrameRuler(context: Context) : View(context) {
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(132, 158, 190)
            strokeWidth = 1.2f * density
        }
        private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(225, 233, 245)
            textSize = 11f * density
            textAlign = Paint.Align.CENTER
        }
        private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(100, 112, 139, 172)
            strokeWidth = density
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val tickTop = dp(5).toFloat()
            val labelY = height - dp(7).toFloat()
            canvas.drawLine(0f, tickTop, width.toFloat(), tickTop, guidePaint)
            val first = startFrame
            var x = frameSpacing / 2f
            var frame = first
            while (x <= width && frame <= endFrame) {
                if (x >= 0f) {
                    canvas.drawLine(x, tickTop, x, dp(17).toFloat(), tickPaint)
                    canvas.drawText(frame.toString(), x, labelY, numberPaint)
                }
                x += frameSpacing
                frame += 1
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
