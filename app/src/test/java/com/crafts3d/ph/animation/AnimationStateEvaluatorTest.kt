package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Test

class AnimationStateEvaluatorTest {
    private val initial = mapOf(
        "cube" to Transform3D(
            position = Vector3(1f, 2f, 3f),
            rotation = Vector3(0f, 0f, 0f),
            scale = Vector3(1f, 1f, 1f)
        )
    )

    private fun state(
        mode: AnimationStateMode,
        tracks: List<AnimationTrack> = emptyList()
    ) = AnimationState(
        id = "state-a",
        name = "State A",
        mode = mode,
        startFrame = 1,
        endFrame = 10,
        initialPose = initial,
        tracks = tracks
    )

    @Test
    fun continuePoseInheritsPreviousStateEndPose() {
        val previous = mapOf("cube" to Transform3D(position = Vector3(20f, 0f, 0f)))
        val result = AnimationStateEvaluator.evaluate(state(AnimationStateMode.CONTINUE_POSE), 1.0, previous)
        assertEquals(previous, result)
    }

    @Test
    fun independentStateIgnoresPreviousStatePose() {
        val previous = mapOf("cube" to Transform3D(position = Vector3(20f, 0f, 0f)))
        val result = AnimationStateEvaluator.evaluate(state(AnimationStateMode.INDEPENDENT), 1.0, previous)
        assertEquals(initial, result)
    }

    @Test
    fun continuePoseFallsBackToItsInitialPoseForFirstState() {
        assertEquals(
            initial,
            AnimationStateEvaluator.evaluate(state(AnimationStateMode.CONTINUE_POSE), 1.0)
        )
    }

    @Test
    fun stateKeyframesOverrideOnlyAuthoredChannels() {
        val previous = mapOf("cube" to Transform3D(
            position = Vector3(10f, 0f, 0f),
            rotation = Vector3(0f, 45f, 0f),
            scale = Vector3(2f, 2f, 2f)
        ))
        val track = AnimationTrack(
            "cube",
            AnimationChannel.POSITION,
            listOf(
                AnimationKeyframe(1, Vector3(4f, 0f, 0f)),
                AnimationKeyframe(10, Vector3(14f, 0f, 0f))
            )
        )
        val result = AnimationStateEvaluator.evaluate(
            state(AnimationStateMode.CONTINUE_POSE, listOf(track)),
            10.0,
            previous
        ).getValue("cube")

        assertEquals(Vector3(14f, 0f, 0f), result.position)
        assertEquals(previous.getValue("cube").rotation, result.rotation)
        assertEquals(previous.getValue("cube").scale, result.scale)
    }

    @Test
    fun endPoseCanBeUsedAsNextStateContinuationBaseline() {
        val first = state(AnimationStateMode.INDEPENDENT, listOf(
            AnimationTrack(
                "cube",
                AnimationChannel.POSITION,
                listOf(AnimationKeyframe(1, Vector3(1f, 2f, 3f)), AnimationKeyframe(10, Vector3(9f, 8f, 7f)))
            )
        ))
        val endPose = AnimationStateEvaluator.evaluateEndPose(first)
        val next = state(AnimationStateMode.CONTINUE_POSE)
        assertEquals(Vector3(9f, 8f, 7f), AnimationStateEvaluator.evaluate(next, 1.0, endPose).getValue("cube").position)
    }

    @Test(expected = IllegalArgumentException::class)
    fun stateRejectsKeyframesOutsideItsRange() {
        state(AnimationStateMode.INDEPENDENT, listOf(
            AnimationTrack("cube", AnimationChannel.POSITION, listOf(AnimationKeyframe(11, Vector3())))
        ))
    }
}
