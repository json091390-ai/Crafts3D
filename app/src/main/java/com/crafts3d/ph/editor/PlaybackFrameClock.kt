package com.crafts3d.ph.editor

/**
 * Monotonic elapsed-time clock for fixed-rate animation playback.
 *
 * It carries fractional frame time between callbacks, so delayed Handler callbacks
 * do not accumulate timing drift or permanently slow down the animation.
 */
internal class PlaybackFrameClock(
    private val frameDurationNanos: Long = NANOS_PER_SECOND / DEFAULT_FRAMES_PER_SECOND
) {
    private var lastTickNanos: Long? = null
    private var accumulatedNanos: Long = 0L

    init {
        require(frameDurationNanos > 0L) { "Frame duration must be positive." }
    }

    fun start(nowNanos: Long) {
        lastTickNanos = nowNanos
        accumulatedNanos = 0L
    }

    fun stop() {
        lastTickNanos = null
        accumulatedNanos = 0L
    }

    /** Returns how many whole animation frames elapsed since the previous tick. */
    fun consumeFrames(nowNanos: Long): Int {
        val previousTick = lastTickNanos ?: run {
            lastTickNanos = nowNanos
            return 0
        }
        val elapsedNanos = (nowNanos - previousTick).coerceAtLeast(0L)
        lastTickNanos = nowNanos
        accumulatedNanos = if (Long.MAX_VALUE - accumulatedNanos < elapsedNanos) {
            Long.MAX_VALUE
        } else {
            accumulatedNanos + elapsedNanos
        }

        val framesDue = accumulatedNanos / frameDurationNanos
        accumulatedNanos %= frameDurationNanos
        return framesDue.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** Milliseconds until the next frame deadline, rounded up for Handler scheduling. */
    fun delayUntilNextFrameMs(): Long {
        val remainingNanos = frameDurationNanos - accumulatedNanos
        val wholeMillis = remainingNanos / NANOS_PER_MILLI
        val hasFractionalMillis = remainingNanos % NANOS_PER_MILLI != 0L
        return (wholeMillis + if (hasFractionalMillis) 1L else 0L).coerceAtLeast(1L)
    }

    companion object {
        const val DEFAULT_FRAMES_PER_SECOND = 30L
        private const val NANOS_PER_SECOND = 1_000_000_000L
        private const val NANOS_PER_MILLI = 1_000_000L
    }
}
