package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationStateKeyframeClipboardTest {
    private fun state() = AnimationState(id = "state-a", name = "State A", startFrame = 1, endFrame = 24)
        .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(4, Vector3(1f, 2f, 3f)))
        .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(8, Vector3(4f, 5f, 6f)))
        .withKeyframe("cube", AnimationChannel.SCALE, AnimationKeyframe(4, Vector3(2f, 2f, 2f)))

    @Test
    fun copyCollectsAllChannelsAtFrame() {
        val copied = state().copyKeyframesAtFrame(4)
        assertEquals(2, copied.entries.size)
        assertEquals(setOf(AnimationChannel.POSITION, AnimationChannel.SCALE), copied.entries.map { it.channel }.toSet())
        assertEquals(setOf(4), copied.entries.map { it.keyframe.frame }.toSet())
    }

    @Test
    fun pastePreservesSourceAndReplacesDestinationKeys() {
        val original = state()
        val copied = original.copyKeyframesAtFrame(4)
        val updated = original.pasteKeyframesAtFrame(copied, 12)
        assertEquals(listOf(4, 8, 12), updated.tracks.first { it.channel == AnimationChannel.POSITION }.keyframes.map { it.frame })
        assertEquals(Vector3(1f, 2f, 3f), updated.tracks.first { it.channel == AnimationChannel.POSITION }.keyframes.last().value)
        assertEquals(listOf(4, 12), updated.tracks.first { it.channel == AnimationChannel.SCALE }.keyframes.map { it.frame })
        assertEquals(2, original.tracks.first { it.channel == AnimationChannel.POSITION }.keyframes.size)
    }

    @Test
    fun pasteReplacesExistingDestinationKey() {
        val original = state()
        val updated = original.pasteKeyframesAtFrame(original.copyKeyframesAtFrame(4), 8)
        val position = updated.tracks.first { it.channel == AnimationChannel.POSITION }.keyframes
        assertEquals(listOf(4, 8), position.map { it.frame })
        assertEquals(Vector3(1f, 2f, 3f), position.last().value)
    }

    @Test
    fun moveRemovesSourceAndReplacesDestinationAtomically() {
        val original = state()
        val updated = original.moveKeyframesAtFrame(4, 8)
        assertEquals(listOf(8), updated.tracks.first { it.channel == AnimationChannel.POSITION }.keyframes.map { it.frame })
        assertEquals(Vector3(1f, 2f, 3f), updated.tracks.first { it.channel == AnimationChannel.POSITION }.keyframes.single().value)
        assertEquals(listOf(8), updated.tracks.first { it.channel == AnimationChannel.SCALE }.keyframes.map { it.frame })
        assertEquals(2, original.tracks.first { it.channel == AnimationChannel.POSITION }.keyframes.size)
    }

    @Test
    fun copyAndMoveRejectFramesOutsideStateRange() {
        assertThrows(IllegalArgumentException::class.java) { state().copyKeyframesAtFrame(25) }
        assertThrows(IllegalArgumentException::class.java) { state().moveKeyframesAtFrame(4, 25) }
    }

    @Test
    fun emptyMoveAndSameFrameMoveAreNoOps() {
        val original = state()
        assertSame(original, original.moveKeyframesAtFrame(12, 12))
        assertSame(original, original.moveKeyframesAtFrame(12, 14))
        assertTrue(original.copyKeyframesAtFrame(12).isEmpty)
    }
}
