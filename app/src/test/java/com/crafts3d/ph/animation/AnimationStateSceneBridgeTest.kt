package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Test

class AnimationStateSceneBridgeTest {
    private val original = Transform3D(position = Vector3(99f, 0f, 0f))

    private fun library(): AnimationStateLibrary {
        val initial = mapOf("cube" to Transform3D())
        val first = AnimationState(
            id = "state-a",
            name = "State A",
            mode = AnimationStateMode.INDEPENDENT,
            startFrame = 1,
            endFrame = 10,
            initialPose = initial,
            tracks = listOf(
                AnimationTrack(
                    "cube",
                    AnimationChannel.POSITION,
                    listOf(
                        AnimationKeyframe(1, Vector3(1f, 0f, 0f)),
                        AnimationKeyframe(10, Vector3(10f, 0f, 0f))
                    )
                )
            )
        )
        val second = AnimationState(
            id = "state-b",
            name = "State B",
            mode = AnimationStateMode.CONTINUE_POSE,
            startFrame = 1,
            endFrame = 10,
            initialPose = initial
        )
        return AnimationStateLibrary(listOf(first, second), first.id)
    }

    @Test
    fun applySamplesStateAndRestoreReturnsOriginalSceneTransform() {
        var sceneTransform = original
        val bridge = AnimationStateSceneBridge(
            readTransform = { if (it == "cube") sceneTransform else null },
            writeTransform = { id, transform ->
                if (id == "cube") sceneTransform = transform
                true
            }
        )

        bridge.apply(library(), "state-a", 5.0)
        assertEquals(Vector3(5f, 0f, 0f), sceneTransform.position)

        bridge.restore()
        assertEquals(original, sceneTransform)
    }

    @Test
    fun switchingStatesDoesNotAccumulatePreviousPreviewPose() {
        var sceneTransform = original
        val bridge = AnimationStateSceneBridge(
            readTransform = { if (it == "cube") sceneTransform else null },
            writeTransform = { id, transform ->
                if (id == "cube") sceneTransform = transform
                true
            }
        )
        val states = library()

        bridge.apply(states, "state-a", 5.0)
        assertEquals(Vector3(5f, 0f, 0f), sceneTransform.position)

        // State B continues from State A's completed frame, not its current preview frame.
        bridge.apply(states, "state-b", 1.0)
        assertEquals(Vector3(10f, 0f, 0f), sceneTransform.position)

        bridge.restore()
        assertEquals(original, sceneTransform)
    }
}
