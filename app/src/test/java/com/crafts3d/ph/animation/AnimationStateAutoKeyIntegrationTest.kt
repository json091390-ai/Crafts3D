package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression coverage for the State Auto Key transaction used by FullscreenEditor:
 * commit keyed transform channels, preview the committed State, then restore previews
 * when Undo/Redo swaps immutable State-library snapshots.
 */
class AnimationStateAutoKeyIntegrationTest {
    @Test
    fun autoKeyCanCommitPositionRotationAndScaleAtOneStateFrame() {
        val state = AnimationState(
            id = "state-multi-channel",
            name = "Multi Channel",
            mode = AnimationStateMode.INDEPENDENT,
            startFrame = 1,
            endFrame = 12,
            initialPose = mapOf("cube" to Transform3D())
        )
        val edited = state
            .withKeyframe("cube", AnimationChannel.POSITION, AnimationKeyframe(6, Vector3(3f, 4f, 5f)))
            .withKeyframe("cube", AnimationChannel.ROTATION, AnimationKeyframe(6, Vector3(0f, 45f, 0f)))
            .withKeyframe("cube", AnimationChannel.SCALE, AnimationKeyframe(6, Vector3(2f, 2f, 2f)))
        val library = AnimationStateLibrary(listOf(edited), edited.id)
        val pose = library.evaluate(edited.id, 6.0).getValue("cube")

        assertEquals(setOf(AnimationChannel.POSITION, AnimationChannel.ROTATION, AnimationChannel.SCALE),
            edited.tracks.map { it.channel }.toSet())
        assertEquals(Vector3(3f, 4f, 5f), pose.position)
        assertEquals(Vector3(0f, 45f, 0f), pose.rotation)
        assertEquals(Vector3(2f, 2f, 2f), pose.scale)
    }

    @Test
    fun autoKeyPreviewUndoRedoAndRestoreKeepSceneAndHistorySynchronized() {
        val originalSceneTransform = Transform3D(position = Vector3(99f, 0f, 0f))
        val stateBaseline = Transform3D()
        var sceneTransform = originalSceneTransform
        val initialState = AnimationState(
            id = "state-auto-key",
            name = "Auto Key State",
            mode = AnimationStateMode.INDEPENDENT,
            startFrame = 1,
            endFrame = 12,
            initialPose = mapOf("cube" to stateBaseline)
        )
        val initialLibrary = AnimationStateLibrary(listOf(initialState), initialState.id)
        val history = AnimationStateUndoHistory(initialLibrary)
        val bridge = AnimationStateSceneBridge(
            readTransform = { id -> if (id == "cube") sceneTransform else null },
            writeTransform = { id, transform ->
                if (id == "cube") sceneTransform = transform
                true
            }
        )

        // The editor records the changed transform channel in the selected State.
        val editedState = initialState.withKeyframe(
            objectId = "cube",
            channel = AnimationChannel.POSITION,
            keyframe = AnimationKeyframe(5, Vector3(7f, 2f, 1f))
        )
        val keyedLibrary = initialLibrary.update(initialState.id) { editedState }

        assertTrue(history.record(keyedLibrary))
        bridge.apply(keyedLibrary, initialState.id, 5.0)
        assertEquals(Vector3(7f, 2f, 1f), sceneTransform.position)
        assertEquals(5, history.currentLibrary.activeState!!.tracks.single().keyframes.single().frame)

        // Undo removes the newly recorded key and reapplies the State baseline.
        val undoneLibrary = history.undo()!!
        assertTrue(undoneLibrary.activeState!!.tracks.isEmpty())
        bridge.apply(undoneLibrary, initialState.id, 5.0)
        assertEquals(stateBaseline, sceneTransform)

        // Redo restores both the key data and its evaluated scene pose.
        val redoneLibrary = history.redo()!!
        assertEquals(keyedLibrary.states, redoneLibrary.states)
        bridge.apply(redoneLibrary, initialState.id, 5.0)
        assertEquals(Vector3(7f, 2f, 1f), sceneTransform.position)

        bridge.restore()
        assertEquals(originalSceneTransform, sceneTransform)
        assertFalse(history.canRedo)
    }
}
