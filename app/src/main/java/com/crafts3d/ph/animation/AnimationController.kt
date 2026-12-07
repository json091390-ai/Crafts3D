package com.crafts3d.ph.animation

/**
 * Deterministic playback state. The editor supplies elapsed seconds from its frame loop;
 * this controller never owns a Handler, timer, thread, or Android UI object.
 */
class AnimationController(
    initialClip: AnimationClip? = null,
    looping: Boolean = true
) {
    var clip: AnimationClip? = initialClip
        private set

    var isPlaying: Boolean = false
        private set

    var isLooping: Boolean = looping

    private var framePosition: Double = initialClip?.startFrame?.toDouble() ?: 1.0

    val currentFrame: Int
        get() = framePosition.toInt().coerceAtLeast(1)

    val currentFramePosition: Double
        get() = framePosition

    /** Updates clip data without restarting playback or discarding the current frame. */
    fun replaceClipPreservingPlayback(nextClip: AnimationClip?) {
        val wasPlaying = isPlaying
        val previousPosition = framePosition
        clip = nextClip
        framePosition = nextClip?.let { previousPosition.coerceIn(it.startFrame.toDouble(), it.endFrame.toDouble()) } ?: 1.0
        isPlaying = wasPlaying && nextClip != null && nextClip.endFrame > nextClip.startFrame
    }

    fun setClip(nextClip: AnimationClip?) {
        isPlaying = false
        clip = nextClip
        framePosition = nextClip?.startFrame?.toDouble() ?: 1.0
    }

    fun play(): Boolean {
        val active = clip ?: return false
        if (framePosition >= active.endFrame && !isLooping) {
            framePosition = active.startFrame.toDouble()
        }
        isPlaying = active.endFrame > active.startFrame
        return isPlaying
    }

    fun pause() {
        isPlaying = false
    }

    fun stop() {
        isPlaying = false
        framePosition = clip?.startFrame?.toDouble() ?: 1.0
    }

    fun seek(frame: Int): Int {
        val active = clip ?: return 1
        framePosition = frame.coerceIn(active.startFrame, active.endFrame).toDouble()
        return currentFrame
    }

    /** Advances playback by elapsed wall-clock seconds and returns the resulting frame. */
    fun advance(deltaSeconds: Double): Int {
        val active = clip ?: return 1
        if (!isPlaying || !deltaSeconds.isFinite() || deltaSeconds <= 0.0) return currentFrame

        framePosition += deltaSeconds * active.framesPerSecond
        val end = active.endFrame.toDouble()
        if (framePosition >= end) {
            if (isLooping) {
                val duration = (active.endFrame - active.startFrame).toDouble()
                framePosition = active.startFrame + ((framePosition - active.startFrame) % duration)
            } else {
                framePosition = end
                isPlaying = false
            }
        }
        return currentFrame
    }

    fun sample(): Map<String, AnimatedTransform> {
        val active = clip ?: return emptyMap()
        return AnimationEvaluator.evaluate(active, framePosition)
    }
}
