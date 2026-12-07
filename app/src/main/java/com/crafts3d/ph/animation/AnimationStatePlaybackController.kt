package com.crafts3d.ph.animation

/**
 * Deterministic transport state for one selected Animation State.
 * The renderer supplies elapsed time; this class owns no Android objects or clock.
 */
class AnimationStatePlaybackController {
    var activeStateId: String? = null
        private set
    var isPlaying: Boolean = false
        private set
    var isLooping: Boolean = true
    private var startFrame: Int = 1
    private var endFrame: Int = 24
    private var framePosition: Double = 1.0

    val currentFrame: Int
        get() = framePosition.toInt().coerceAtLeast(1)
    val currentFramePosition: Double
        get() = framePosition

    fun select(state: AnimationState?) {
        isPlaying = false
        activeStateId = state?.id
        startFrame = state?.startFrame ?: 1
        endFrame = state?.endFrame ?: 24
        framePosition = startFrame.toDouble()
    }

    fun play(): Boolean {
        if (activeStateId == null || endFrame <= startFrame) return false
        if (framePosition >= endFrame && !isLooping) framePosition = startFrame.toDouble()
        isPlaying = true
        return true
    }

    fun pause() {
        isPlaying = false
    }

    /** Stop returns to the selected State's first frame but keeps it selected for preview. */
    fun stop(): Int {
        isPlaying = false
        framePosition = startFrame.toDouble()
        return currentFrame
    }

    fun seek(frame: Int): Int {
        framePosition = frame.coerceIn(startFrame, endFrame).toDouble()
        return currentFrame
    }

    fun advance(deltaSeconds: Double, framesPerSecond: Int): Int {
        if (!isPlaying || !deltaSeconds.isFinite() || deltaSeconds <= 0.0 || framesPerSecond <= 0) {
            return currentFrame
        }
        framePosition += deltaSeconds * framesPerSecond
        val end = endFrame.toDouble()
        if (framePosition >= end) {
            if (isLooping) {
                val duration = (endFrame - startFrame).toDouble()
                framePosition = startFrame + ((framePosition - startFrame) % duration)
            } else {
                framePosition = end
                isPlaying = false
            }
        }
        return currentFrame
    }
}
