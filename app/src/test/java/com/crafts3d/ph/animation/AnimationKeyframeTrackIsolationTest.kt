package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationKeyframeTrackIsolationTest {
    private fun key(frame: Int, x: Float) =
        AnimationKeyframe(frame, Vector3(x, 0f, 0f))

    private fun sampleClip() = AnimationClip(
        id = "clip-isolation",
        startFrame = 1,
        endFrame = 20,
        tracks = listOf(
            AnimationTrack("cube", AnimationChannel.POSITION, listOf(key(1, 0f), key(10, 10f))),
            AnimationTrack("cube", AnimationChannel.ROTATION, listOf(key(1, 0f), key(10, 90f))),
            AnimationTrack("sphere", AnimationChannel.POSITION, listOf(key(5, 5f)))
        )
    )

    @Test
    fun replacingKeyframeChangesOnlyMatchingObjectAndChannel() {
        val original = sampleClip()
        val untouchedRotation = original.tracks[1]
        val untouchedSphere = original.tracks[2]

        val updated = original.withKeyframe("cube", AnimationChannel.POSITION, key(10, 42f))

        assertEquals(listOf(1, 10), updated.tracks[0].keyframes.map { it.frame })
        assertEquals(42f, updated.tracks[0].keyframes[1].value.x)
        assertEquals(untouchedRotation, updated.tracks[1])
        assertEquals(untouchedSphere, updated.tracks[2])
        assertEquals(10f, original.tracks[0].keyframes[1].value.x)
    }

    @Test
    fun addingNewObjectChannelTrackPreservesEveryExistingTrack() {
        val original = sampleClip()
        val updated = original.withKeyframe("cube", AnimationChannel.SCALE, key(3, 1f))

        assertEquals(4, updated.tracks.size)
        assertEquals("cube", updated.tracks.last().objectId)
        assertEquals(AnimationChannel.SCALE, updated.tracks.last().channel)
        assertEquals(original.tracks, updated.tracks.take(3))
    }

    @Test
    fun deletingKeyframeChangesOnlyMatchingObjectAndChannel() {
        val original = sampleClip()
        val updated = original.withoutKeyframe("cube", AnimationChannel.POSITION, 10)

        assertEquals(listOf(1), updated.tracks[0].keyframes.map { it.frame })
        assertEquals(original.tracks[1], updated.tracks[1])
        assertEquals(original.tracks[2], updated.tracks[2])
    }

    @Test
    fun deletingFinalKeyframeRemovesOnlyItsTrack() {
        val original = sampleClip()
        val updated = original.withoutKeyframe("sphere", AnimationChannel.POSITION, 5)

        assertEquals(2, updated.tracks.size)
        assertEquals(original.tracks.take(2), updated.tracks)
    }

    @Test
    fun deletingMissingKeyframeIsAReferencePreservingNoOp() {
        val original = sampleClip()
        val updated = original.withoutKeyframe("cube", AnimationChannel.POSITION, 99)

        assertSame(original, updated)
        assertTrue(updated.tracks.isNotEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun insertingKeyframeOutsideClipRangeIsRejected() {
        sampleClip().withKeyframe("cube", AnimationChannel.POSITION, key(21, 21f))
    }
}
