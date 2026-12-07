package com.crafts3d.ph.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationStatePlaybackControllerTest {
    private fun state(id: String = "state-a", start: Int = 1, end: Int = 10) =
        AnimationState(id = id, name = id, startFrame = start, endFrame = end)

    @Test fun selectAndSeekClampToStateRange() {
        val controller = AnimationStatePlaybackController()
        controller.select(state(start = 5, end = 12))
        assertEquals("state-a", controller.activeStateId)
        assertEquals(5, controller.currentFrame)
        assertEquals(12, controller.seek(99))
        assertEquals(5, controller.seek(-1))
    }

    @Test fun playbackAdvancesUsingFramesPerSecond() {
        val controller = AnimationStatePlaybackController()
        controller.select(state(end = 20))
        assertTrue(controller.play())
        assertEquals(5, controller.advance(0.2, 20))
        assertTrue(controller.isPlaying)
    }

    @Test fun nonLoopingPlaybackStopsAtEnd() {
        val controller = AnimationStatePlaybackController()
        controller.select(state(start = 2, end = 5))
        controller.isLooping = false
        controller.play()
        assertEquals(5, controller.advance(1.0, 24))
        assertFalse(controller.isPlaying)
    }

    @Test fun loopingPlaybackWrapsWithinStateRange() {
        val controller = AnimationStatePlaybackController()
        controller.select(state(start = 2, end = 6))
        controller.play()
        assertEquals(4, controller.advance(0.2, 10))
        assertTrue(controller.isPlaying)
    }

    @Test fun pauseAndStopPreserveSelectionAndResetFrame() {
        val controller = AnimationStatePlaybackController()
        controller.select(state(start = 3, end = 8))
        controller.seek(7)
        controller.pause()
        assertEquals(7, controller.currentFrame)
        controller.stop()
        assertEquals("state-a", controller.activeStateId)
        assertEquals(3, controller.currentFrame)
        assertFalse(controller.isPlaying)
    }

    @Test fun switchingSelectionResetsPlaybackAndFrame() {
        val controller = AnimationStatePlaybackController()
        controller.select(state())
        controller.play()
        controller.select(state("state-b", 10, 18))
        assertEquals("state-b", controller.activeStateId)
        assertEquals(10, controller.currentFrame)
        assertFalse(controller.isPlaying)
    }
}
