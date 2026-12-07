package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationSceneBridgeTest {

    private val initial = Transform3D(
        position = Vector3(4f, 5f, 6f),
        rotation = Vector3(10f, 20f, 30f),
        scale = Vector3(2f, 2f, 2f)
    )

    private fun clip() = AnimationClip(
        startFrame = 1,
        endFrame = 3,
        framesPerSecond = 1,
        tracks = listOf(
            AnimationTrack(
                objectId = "cube",
                channel = AnimationChannel.POSITION,
                keyframes = listOf(
                    AnimationKeyframe(1, Vector3(0f, 0f, 0f)),
                    AnimationKeyframe(3, Vector3(10f, 0f, 0f))
                )
            )
        )
    )

    @Test
    fun playbackAppliesSamplesAndStopRestoresOriginalTransform() {
        var sceneTransform: Transform3D? = initial
        val controller = AnimationController()
        val bridge = AnimationSceneBridge(
            controller,
            readTransform = { if (it == "cube") sceneTransform else null },
            writeTransform = { id, value ->
                if (id != "cube") false else {
                    sceneTransform = value
                    true
                }
            }
        )
        bridge.setClip(clip())

        assertTrue(bridge.play())
        bridge.advance(1.0)
        assertEquals(Vector3(5f, 0f, 0f), sceneTransform?.position)
        assertEquals(initial.rotation, sceneTransform?.rotation)
        assertEquals(initial.scale, sceneTransform?.scale)

        bridge.stop()
        assertEquals(initial, sceneTransform)
        assertFalse(bridge.isPlaying)
    }

    @Test
    fun seekAppliesFrameAndPauseKeepsCurrentScenePose() {
        var sceneTransform: Transform3D? = initial
        val bridge = AnimationSceneBridge(
            AnimationController(),
            readTransform = { sceneTransform },
            writeTransform = { _, value -> sceneTransform = value; true }
        )
        bridge.setClip(clip())

        bridge.seek(2)
        assertEquals(Vector3(5f, 0f, 0f), sceneTransform?.position)
        bridge.play()
        bridge.pause()
        bridge.advance(1.0)
        assertEquals(Vector3(5f, 0f, 0f), sceneTransform?.position)

        bridge.stop()
        assertEquals(initial, sceneTransform)
    }

    @Test
    fun replacingClipRestoresPreviousClipTargetsBeforeCapture() {
        var sceneTransform: Transform3D? = initial
        val bridge = AnimationSceneBridge(
            AnimationController(),
            readTransform = { sceneTransform },
            writeTransform = { _, value -> sceneTransform = value; true }
        )
        bridge.setClip(clip())
        bridge.seek(3)
        assertEquals(Vector3(10f, 0f, 0f), sceneTransform?.position)

        bridge.setClip(null)
        assertEquals(initial, sceneTransform)
    }

    @Test
    fun replacingClipDuringPlaybackRestoresPrePlaybackTransform() {
        var sceneTransform: Transform3D? = initial
        val bridge = AnimationSceneBridge(
            AnimationController(),
            readTransform = { sceneTransform },
            writeTransform = { _, value -> sceneTransform = value; true }
        )
        bridge.setClip(clip())

        assertTrue(bridge.play())
        bridge.advance(1.0)
        assertEquals(Vector3(5f, 0f, 0f), sceneTransform?.position)

        bridge.setClip(null)

        assertEquals(initial, sceneTransform)
        assertFalse(bridge.isPlaying)
    }

    @Test
    fun missingTargetDuringPlaybackDoesNotCrashAdvanceOrStop() {
        var targetExists = true
        val bridge = AnimationSceneBridge(
            AnimationController(),
            readTransform = { if (targetExists) initial else null },
            writeTransform = { _, _ -> targetExists }
        )
        bridge.setClip(clip())
        assertTrue(bridge.play())

        targetExists = false
        bridge.advance(1.0)
        bridge.stop()

        assertFalse(bridge.isPlaying)
    }

    @Test
    fun replacingClipForKeyframeAuthoringPreservesCurrentScenePoseAndFrame() {
        var sceneTransform: Transform3D? = initial
        val controller = AnimationController()
        val bridge = AnimationSceneBridge(
            controller,
            readTransform = { sceneTransform },
            writeTransform = { _, value -> sceneTransform = value; true }
        )
        bridge.setClip(clip())
        bridge.seek(3)
        val authoredPose = initial.copy(position = Vector3(12f, 4f, 0f))
        sceneTransform = authoredPose

        bridge.replaceClipPreservingScene(clip().copy(name = "Edited"), frame = 3)

        assertEquals(authoredPose, sceneTransform)
        assertEquals(3, bridge.currentFrame)
        assertFalse(bridge.isPlaying)
    }

    @Test
    fun twoAuthoredPositionKeyframesInterpolateThroughSceneBridge() {
        var sceneTransform: Transform3D? = initial
        val controller = AnimationController()
        val bridge = AnimationSceneBridge(
            controller,
            readTransform = { sceneTransform },
            writeTransform = { _, value -> sceneTransform = value; true }
        )
        var authoredClip = AnimationClip(startFrame = 1, endFrame = 24, framesPerSecond = 24)
        authoredClip = authoredClip.withKeyframe(
            "cube", AnimationChannel.POSITION, AnimationKeyframe(1, Vector3(0f, 0f, 0f))
        )
        bridge.replaceClipPreservingScene(authoredClip, frame = 1)

        val endPose = initial.copy(position = Vector3(23f, 0f, 0f))
        sceneTransform = endPose
        authoredClip = authoredClip.withKeyframe(
            "cube", AnimationChannel.POSITION, AnimationKeyframe(24, endPose.position)
        )
        bridge.replaceClipPreservingScene(authoredClip, frame = 24)

        bridge.seek(13)
        assertEquals(Vector3(12f, 0f, 0f), sceneTransform?.position)
        assertEquals(initial.rotation, sceneTransform?.rotation)
        assertEquals(initial.scale, sceneTransform?.scale)
        assertEquals(13, bridge.currentFrame)
    }


    @Test
    fun switchingClipsDuringPlaybackRestoresOldTargetAndUsesNewTargetBaseline() {
        val originalCube = initial
        val originalSphere = Transform3D(
            position = Vector3(-3f, 2f, 1f),
            rotation = Vector3(0f, 45f, 0f),
            scale = Vector3(1.5f, 1.5f, 1.5f)
        )
        val sceneTransforms = mutableMapOf(
            "cube" to originalCube,
            "sphere" to originalSphere
        )
        val clipA = clip()
        val clipB = AnimationClip(
            name = "Clip B",
            startFrame = 1,
            endFrame = 3,
            framesPerSecond = 1,
            tracks = listOf(
                AnimationTrack(
                    objectId = "sphere",
                    channel = AnimationChannel.POSITION,
                    keyframes = listOf(
                        AnimationKeyframe(1, Vector3(0f, 0f, 0f)),
                        AnimationKeyframe(3, Vector3(8f, 0f, 0f))
                    )
                )
            )
        )
        val bridge = AnimationSceneBridge(
            AnimationController(),
            readTransform = { sceneTransforms[it] },
            writeTransform = { id, value ->
                if (id !in sceneTransforms) false else {
                    sceneTransforms[id] = value
                    true
                }
            }
        )

        bridge.setClip(clipA)
        assertTrue(bridge.play())
        bridge.advance(1.0)
        assertEquals(Vector3(5f, 0f, 0f), sceneTransforms["cube"]?.position)

        // Selecting another clip must end the previous playback session and restore its target.
        bridge.setClip(clipB)
        assertFalse(bridge.isPlaying)
        assertEquals(originalCube, sceneTransforms["cube"])
        assertEquals(originalSphere, sceneTransforms["sphere"])

        assertTrue(bridge.play())
        bridge.advance(1.0)
        assertEquals(Vector3(4f, 0f, 0f), sceneTransforms["sphere"]?.position)
        assertEquals(originalCube, sceneTransforms["cube"])

        bridge.stop()
        assertEquals(originalSphere, sceneTransforms["sphere"])
        assertEquals(originalCube, sceneTransforms["cube"])
    }

    @Test
    fun switchingClipsWithSharedTargetRestoresBaselineBeforeCapturingNextClip() {
        var sceneTransform: Transform3D? = initial
        val clipA = clip()
        val clipB = clip().copy(
            name = "Clip B",
            tracks = listOf(
                AnimationTrack(
                    objectId = "cube",
                    channel = AnimationChannel.POSITION,
                    keyframes = listOf(
                        AnimationKeyframe(1, Vector3(20f, 0f, 0f)),
                        AnimationKeyframe(3, Vector3(30f, 0f, 0f))
                    )
                )
            )
        )
        val bridge = AnimationSceneBridge(
            AnimationController(),
            readTransform = { sceneTransform },
            writeTransform = { _, value -> sceneTransform = value; true }
        )

        bridge.setClip(clipA)
        bridge.seek(3)
        assertEquals(Vector3(10f, 0f, 0f), sceneTransform?.position)

        bridge.setClip(clipB)
        assertEquals(initial, sceneTransform)
        bridge.seek(2)
        assertEquals(Vector3(25f, 0f, 0f), sceneTransform?.position)

        bridge.stop()
        assertEquals(initial, sceneTransform)
    }

}
