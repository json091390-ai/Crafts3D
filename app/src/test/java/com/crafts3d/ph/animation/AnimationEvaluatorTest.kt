package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationEvaluatorTest {

    @Test
    fun linearTrackInterpolatesPositionBetweenKeyframes() {
        val track = track(
            AnimationChannel.POSITION,
            key(1, Vector3(0f, 0f, 0f)),
            key(11, Vector3(10f, 20f, 30f))
        )

        assertVector(Vector3(5f, 10f, 15f), AnimationEvaluator.evaluate(track, 6.0))
    }

    @Test
    fun evaluatorHoldsFirstAndLastKeyframeOutsideTrackRange() {
        val first = Vector3(2f, 3f, 4f)
        val last = Vector3(8f, 9f, 10f)
        val track = track(AnimationChannel.POSITION, key(5, first), key(10, last))

        assertVector(first, AnimationEvaluator.evaluate(track, 1.0))
        assertVector(last, AnimationEvaluator.evaluate(track, 100.0))
    }

    @Test
    fun emptyTrackAndInvalidFrameReturnNull() {
        assertNull(AnimationEvaluator.evaluate(track(AnimationChannel.POSITION), 1.0))
        assertNull(AnimationEvaluator.evaluate(
            track(AnimationChannel.POSITION, key(1, Vector3())), Double.NaN
        ))
    }

    @Test
    fun clipEvaluationCombinesIndependentTransformChannelsByObject() {
        val clip = AnimationClip(tracks = listOf(
            track(AnimationChannel.POSITION, key(1, Vector3()), key(3, Vector3(2f, 0f, 0f))),
            track(AnimationChannel.ROTATION, key(1, Vector3()), key(3, Vector3(0f, 90f, 0f)))
        ))

        val pose = AnimationEvaluator.evaluate(clip, 2.0).getValue("cube-1")
        assertVector(Vector3(1f, 0f, 0f), pose.position)
        assertVector(Vector3(0f, 45f, 0f), pose.rotation)
        assertNull(pose.scale)
    }

    @Test
    fun easingFunctionsStartAndFinishAtTheirExpectedEndpoints() {
        AnimationInterpolation.values().forEach { easing ->
            assertEquals("$easing start", 0f, AnimationEvaluator.applyInterpolation(easing, 0f), 0.0001f)
            assertEquals("$easing end", 1f, AnimationEvaluator.applyInterpolation(easing, 1f), 0.0001f)
        }
    }

    @Test
    fun controllerAdvancesAtClipFrameRateAndStopsAtEndWhenNotLooping() {
        val controller = AnimationController(
            AnimationClip(framesPerSecond = 24, startFrame = 1, endFrame = 49),
            looping = false
        )

        assertTrue(controller.play())
        assertEquals(13, controller.advance(0.5))
        assertEquals(49, controller.advance(10.0))
        assertFalse(controller.isPlaying)
    }

    @Test
    fun loopingPlaybackWrapsInsideClipRange() {
        val controller = AnimationController(
            AnimationClip(framesPerSecond = 10, startFrame = 5, endFrame = 15),
            looping = true
        )

        assertTrue(controller.play())
        assertEquals(7, controller.advance(1.2))
    }

    @Test
    fun seekPauseStopAndClipReplacementResetPlaybackState() {
        val first = AnimationClip(startFrame = 3, endFrame = 30)
        val controller = AnimationController(first)

        assertEquals(20, controller.seek(20))
        controller.pause()
        assertEquals(20, controller.advance(1.0))
        controller.stop()
        assertEquals(3, controller.currentFrame)

        controller.setClip(AnimationClip(startFrame = 8, endFrame = 40))
        assertEquals(8, controller.currentFrame)
        assertFalse(controller.isPlaying)
    }

    private fun track(
        channel: AnimationChannel,
        vararg keyframes: AnimationKeyframe
    ) = AnimationTrack("cube-1", channel, keyframes.toList())

    private fun key(frame: Int, value: Vector3) = AnimationKeyframe(frame, value)

    private fun assertVector(expected: Vector3, actual: Vector3?) {
        requireNotNull(actual)
        assertEquals(expected.x, actual.x, 0.0001f)
        assertEquals(expected.y, actual.y, 0.0001f)
        assertEquals(expected.z, actual.z, 0.0001f)
    }

    @Test
    fun clipKeyframeInsertionCreatesTrackAndReplacesSameFrameInSortedOrder() {
        val original = AnimationClip(startFrame = 1, endFrame = 24)
        val first = original.withKeyframe(
            "cube-1",
            AnimationChannel.POSITION,
            AnimationKeyframe(12, Vector3(1f, 2f, 3f))
        )
        val updated = first.withKeyframe(
            "cube-1",
            AnimationChannel.POSITION,
            AnimationKeyframe(4, Vector3(4f, 5f, 6f))
        ).withKeyframe(
            "cube-1",
            AnimationChannel.POSITION,
            AnimationKeyframe(12, Vector3(7f, 8f, 9f))
        )

        assertTrue(original.tracks.isEmpty())
        val frames = updated.tracks.single().keyframes
        assertEquals(listOf(4, 12), frames.map { it.frame })
        assertEquals(Vector3(7f, 8f, 9f), frames.last().value)
    }

    @Test(expected = IllegalArgumentException::class)
    fun clipRejectsKeyframeOutsideItsFrameRange() {
        AnimationClip(startFrame = 1, endFrame = 24).withKeyframe(
            "cube-1",
            AnimationChannel.POSITION,
            AnimationKeyframe(25, Vector3())
        )
    }


    @Test
    fun deletingKeyframeRemovesOnlyRequestedFrameAndPreservesOtherTracks() {
        val clip = AnimationClip(startFrame = 1, endFrame = 24)
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(2, Vector3(2f, 0f, 0f)))
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(8, Vector3(8f, 0f, 0f)))
            .withKeyframe("cube-1", AnimationChannel.ROTATION, key(8, Vector3(0f, 45f, 0f)))
            .withKeyframe("cube-2", AnimationChannel.POSITION, key(8, Vector3(0f, 8f, 0f)))

        val updated = clip.withoutKeyframe("cube-1", AnimationChannel.POSITION, 2)

        assertEquals(listOf(8), updated.tracks.first {
            it.objectId == "cube-1" && it.channel == AnimationChannel.POSITION
        }.keyframes.map { it.frame })
        assertEquals(3, updated.tracks.size)
        assertEquals(listOf(2, 8), clip.tracks.first {
            it.objectId == "cube-1" && it.channel == AnimationChannel.POSITION
        }.keyframes.map { it.frame })
    }

    @Test
    fun deletingLastKeyframeRemovesEmptyTrack() {
        val clip = AnimationClip(startFrame = 1, endFrame = 24)
            .withKeyframe("cube-1", AnimationChannel.SCALE, key(5, Vector3(1f, 1f, 1f)))

        assertTrue(clip.withoutKeyframe("cube-1", AnimationChannel.SCALE, 5).tracks.isEmpty())
    }

    @Test
    fun deletingMissingKeyframeIsSafeNoOp() {
        val clip = AnimationClip(startFrame = 1, endFrame = 24)
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(5, Vector3(1f, 2f, 3f)))

        assertEquals(clip, clip.withoutKeyframe("cube-1", AnimationChannel.POSITION, 6))
        assertEquals(clip, clip.withoutKeyframe("cube-2", AnimationChannel.POSITION, 5))
    }

    @Test
    fun copyAndPasteKeyframesAtFramePreservesObjectChannelsValuesAndInterpolation() {
        val clip = AnimationClip(startFrame = 1, endFrame = 24)
            .withKeyframe("cube-1", AnimationChannel.POSITION,
                AnimationKeyframe(5, Vector3(1f, 2f, 3f), AnimationInterpolation.EASE_IN))
            .withKeyframe("cube-1", AnimationChannel.ROTATION,
                AnimationKeyframe(5, Vector3(0f, 45f, 0f)))
            .withKeyframe("cube-2", AnimationChannel.SCALE,
                AnimationKeyframe(5, Vector3(2f, 2f, 2f)))
        val clipboard = clip.copyKeyframesAtFrame(5)
        val pasted = clip.pasteKeyframesAtFrame(clipboard, 12)

        assertEquals(3, clipboard.entries.size)
        clipboard.entries.forEach { entry ->
            val pastedKey = pasted.tracks.single {
                it.objectId == entry.objectId && it.channel == entry.channel
            }.keyframes.single { it.frame == 12 }
            assertEquals(entry.keyframe.value, pastedKey.value)
            assertEquals(entry.keyframe.interpolation, pastedKey.interpolation)
        }
        assertEquals(listOf(5), clip.tracks.first().keyframes.map { it.frame })
    }

    @Test
    fun pasteReplacesDestinationKeyframesWithoutChangingOtherFrames() {
        val clip = AnimationClip(startFrame = 1, endFrame = 24)
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(4, Vector3(4f, 0f, 0f)))
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(10, Vector3(10f, 0f, 0f)))
        val pasted = clip.pasteKeyframesAtFrame(clip.copyKeyframesAtFrame(4), 10)
        val keys = pasted.tracks.single().keyframes

        assertEquals(listOf(4, 10), keys.map { it.frame })
        assertEquals(Vector3(4f, 0f, 0f), keys.last().value)
    }

    @Test
    fun moveKeyframesMovesAllChannelsAndObjectsAndLeavesSourceClipImmutable() {
        val clip = AnimationClip(startFrame = 1, endFrame = 24)
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(4, Vector3(4f, 0f, 0f)))
            .withKeyframe("cube-1", AnimationChannel.ROTATION, key(4, Vector3(0f, 40f, 0f)))
            .withKeyframe("cube-2", AnimationChannel.SCALE, key(4, Vector3(2f, 2f, 2f)))
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(8, Vector3(8f, 0f, 0f)))

        val moved = clip.moveKeyframesAtFrame(4, 12)

        assertTrue(moved.tracks.all { track -> track.keyframes.none { it.frame == 4 } })
        assertEquals(Vector3(4f, 0f, 0f), moved.tracks.single {
            it.objectId == "cube-1" && it.channel == AnimationChannel.POSITION
        }.keyframes.single { it.frame == 12 }.value)
        assertEquals(listOf(8, 12), moved.tracks.single {
            it.objectId == "cube-1" && it.channel == AnimationChannel.POSITION
        }.keyframes.map { it.frame })
        assertTrue(clip.tracks.any { track -> track.keyframes.any { it.frame == 4 } })
    }

    @Test
    fun movingOntoExistingFrameReplacesOnlyMatchingObjectAndChannelKeys() {
        val clip = AnimationClip(startFrame = 1, endFrame = 24)
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(4, Vector3(4f, 0f, 0f)))
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(9, Vector3(9f, 0f, 0f)))
            .withKeyframe("cube-2", AnimationChannel.POSITION, key(9, Vector3(0f, 9f, 0f)))

        val moved = clip.moveKeyframesAtFrame(4, 9)
        val firstObject = moved.tracks.single { it.objectId == "cube-1" }.keyframes

        assertEquals(listOf(9), firstObject.map { it.frame })
        assertEquals(Vector3(4f, 0f, 0f), firstObject.single().value)
        assertEquals(Vector3(0f, 9f, 0f), moved.tracks.single {
            it.objectId == "cube-2"
        }.keyframes.single().value)
    }

    @Test(expected = IllegalArgumentException::class)
    fun pasteRejectsTargetOutsideClipRange() {
        val clip = AnimationClip(startFrame = 1, endFrame = 24)
            .withKeyframe("cube-1", AnimationChannel.POSITION, key(4, Vector3()))
        clip.pasteKeyframesAtFrame(clip.copyKeyframesAtFrame(4), 25)
    }

}
