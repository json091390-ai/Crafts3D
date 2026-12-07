package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationStateKeyframeEditingTest {
    private fun state() = AnimationState(
        id = "state-a",
        name = "State A",
        startFrame = 1,
        endFrame = 24
    )

    @Test
    fun addKeyframeCreatesTrackAndKeepsFramesSorted() {
        val updated = state()
            .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(12, Vector3(1f, 2f, 3f)))
            .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(4, Vector3(4f, 5f, 6f)))

        assertEquals(1, updated.tracks.size)
        assertEquals(listOf(4, 12), updated.tracks.single().keyframes.map { it.frame })
    }

    @Test
    fun addingAtExistingFrameReplacesRatherThanDuplicates() {
        val updated = state()
            .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(8, Vector3(1f, 0f, 0f)))
            .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(8, Vector3(9f, 0f, 0f)))

        assertEquals(1, updated.tracks.single().keyframes.size)
        assertEquals(Vector3(9f, 0f, 0f), updated.tracks.single().keyframes.single().value)
    }

    @Test
    fun channelsForSameObjectRemainIndependent() {
        val updated = state()
            .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(8, Vector3(1f, 0f, 0f)))
            .withKeyframe("cube", AnimationChannel.SCALE, AnimationKeyframe(8, Vector3(2f, 2f, 2f)))

        assertEquals(2, updated.tracks.size)
        assertEquals(setOf(AnimationChannel.POSITION, AnimationChannel.SCALE), updated.tracks.map { it.channel }.toSet())
    }

    @Test
    fun keyframeOutsideStateRangeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            state().withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(25, Vector3(1f, 0f, 0f)))
        }
    }

    @Test
    fun removingFinalKeyframeAlsoRemovesItsTrack() {
        val keyed = state().withKeyframe(
            "cube", AnimationChannel.POSITION, AnimationKeyframe(8, Vector3(1f, 0f, 0f))
        )
        val updated = keyed.withoutKeyframe("cube", AnimationChannel.POSITION, 8)

        assertTrue(updated.tracks.isEmpty())
    }

    @Test
    fun removingOneKeyframePreservesOtherFramesAndMissingKeyIsNoOp() {
        val keyed = state()
            .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(4, Vector3(1f, 0f, 0f)))
            .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(8, Vector3(2f, 0f, 0f)))

        val updated = keyed.withoutKeyframe("cube", AnimationChannel.POSITION, 4)
        assertEquals(listOf(8), updated.tracks.single().keyframes.map { it.frame })
        assertEquals(updated, updated.withoutKeyframe("cube", AnimationChannel.POSITION, 99))
        assertSame(keyed, keyed.withoutKeyframe("missing", AnimationChannel.POSITION, 4))
    }
}
