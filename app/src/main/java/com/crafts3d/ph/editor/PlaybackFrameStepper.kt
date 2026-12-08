package com.crafts3d.ph.editor

/** Pure playback boundary logic, separated for deterministic unit tests. */
internal object PlaybackFrameStepper {
    /** Returns null when playback should stop at the end frame. */
    fun nextFrame(currentFrame: Int, startFrame: Int, endFrame: Int, loopEnabled: Boolean): Int? {
        if (startFrame > endFrame) return null
        if (currentFrame < endFrame) return (currentFrame + 1).coerceAtLeast(startFrame)
        return if (loopEnabled) startFrame else null
    }
}