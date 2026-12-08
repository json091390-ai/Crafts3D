package com.crafts3d.ph.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackFrameClockTest {
    @Test fun emitsNoFrameBeforeOneFrameDuration() {
        val clock = PlaybackFrameClock(frameDurationNanos = 10L)
        clock.start(100L)

        assertEquals(0, clock.consumeFrames(109L))
        assertEquals(1, clock.consumeFrames(110L))
    }

    @Test fun carriesFractionalTimeAcrossCallbacks() {
        val clock = PlaybackFrameClock(frameDurationNanos = 10L)
        clock.start(0L)

        assertEquals(2, clock.consumeFrames(25L))
        assertEquals(1, clock.consumeFrames(30L))
        assertEquals(0, clock.consumeFrames(39L))
        assertEquals(1, clock.consumeFrames(40L))
    }

    @Test fun catchesUpAfterDelayedCallbacksWithoutLosingElapsedFrames() {
        val clock = PlaybackFrameClock(frameDurationNanos = 10L)
        clock.start(0L)

        assertEquals(5, clock.consumeFrames(50L))
        assertEquals(2, clock.consumeFrames(70L))
    }

    @Test fun roundsHandlerDelayUpAndResetsOnStop() {
        val clock = PlaybackFrameClock(frameDurationNanos = 10_000_000L)
        clock.start(0L)

        assertEquals(10L, clock.delayUntilNextFrameMs())
        assertEquals(0, clock.consumeFrames(1_500_000L))
        assertEquals(9L, clock.delayUntilNextFrameMs())

        clock.stop()
        assertEquals(10L, clock.delayUntilNextFrameMs())
        assertEquals(0, clock.consumeFrames(50_000_000L))
    }
}
