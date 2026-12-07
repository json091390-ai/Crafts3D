package com.crafts3d.ph.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class AnimationControllerClipReplacementTest {
    @Test
    fun replacingClipMetadataPreservesPlaybackAndCurrentFrame() {
        val original = AnimationClip(name = "Walk", startFrame = 1, endFrame = 24, framesPerSecond = 24)
        val controller = AnimationController(initialClip = original)
        assertTrue(controller.play())
        controller.advance(0.5)
        val frameBeforeRename = controller.currentFrame

        controller.replaceClipPreservingPlayback(original.copy(name = "Jog"))

        assertEquals("Jog", controller.clip?.name)
        assertEquals(frameBeforeRename, controller.currentFrame)
        assertTrue(controller.isPlaying)
    }

    @Test
    fun replacingClipMetadataClampsFrameToNewRange() {
        val original = AnimationClip(name = "Walk", startFrame = 1, endFrame = 48, framesPerSecond = 24)
        val controller = AnimationController(initialClip = original)
        controller.seek(40)

        controller.replaceClipPreservingPlayback(original.copy(name = "Short", startFrame = 5, endFrame = 20))

        assertEquals(20, controller.currentFrame)
        assertFalse(controller.isPlaying)
    }

    @Test
    fun replacingClipWithNullStopsPlaybackAndResetsFrame() {
        val original = AnimationClip(name = "Walk", startFrame = 1, endFrame = 24)
        val controller = AnimationController(initialClip = original)
        assertTrue(controller.play())

        controller.replaceClipPreservingPlayback(null)

        assertEquals(null, controller.clip)
        assertEquals(1, controller.currentFrame)
        assertFalse(controller.isPlaying)
    }
}
