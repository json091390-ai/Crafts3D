package com.crafts3d.ph.animation

/**
 * Per-attachment timing controls for the millisecond Shape Animation timeline.
 * FPS affects viewport sampling cadence only; it never changes path duration.
 */
data class PathMotionTimelineSettings(
    val durationMs: Long,
    val fps: FrameFpsSettings = FrameFpsSettings(),
    val smoothness: Float = 1f
) {
    fun isValid(): Boolean =
        durationMs in 1L..AnimationDuration.MAX_DURATION_MILLIS &&
            fps.isValid() &&
            smoothness.isFinite() && smoothness in 0f..2f

    fun resolveFps(globalFps: Int?, displayRefreshRate: Float): Int {
        require(isValid())
        return fps.resolve(globalFps, displayRefreshRate)
    }
}
