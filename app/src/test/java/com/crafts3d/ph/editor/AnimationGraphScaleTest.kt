package com.crafts3d.ph.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class AnimationGraphScaleTest {
    @Test
    fun normalizesEachAxisAgainstItsOwnRange() {
        assertEquals(0.5f, AnimationGraphScale.normalize(5f, 0f, 10f), 0.0001f)
        assertEquals(0.5f, AnimationGraphScale.normalize(150f, 100f, 200f), 0.0001f)
        assertEquals(0.5f, AnimationGraphScale.normalize(-5f, -10f, 0f), 0.0001f)
    }

    @Test
    fun clampsValuesToLaneBounds() {
        assertEquals(0f, AnimationGraphScale.normalize(-1f, 0f, 10f), 0.0001f)
        assertEquals(1f, AnimationGraphScale.normalize(11f, 0f, 10f), 0.0001f)
    }

    @Test
    fun constantOrInvalidRangeUsesLaneCenter() {
        assertEquals(0.5f, AnimationGraphScale.normalize(4f, 4f, 4f), 0.0001f)
        assertEquals(0.5f, AnimationGraphScale.normalize(4f, Float.NaN, 4f), 0.0001f)
    }

    @Test
    fun boundsIncludeEasingOvershootAndExactKeyframeValues() {
        val (minimum, maximum) = AnimationGraphScale.bounds(listOf(0f, 10f, -2f, 12f))
        assertEquals(-2f, minimum, 0.0001f)
        assertEquals(12f, maximum, 0.0001f)
    }

    @Test
    fun boundsIgnoreNonFiniteSamples() {
        val (minimum, maximum) = AnimationGraphScale.bounds(listOf(Float.NaN, 2f, Float.POSITIVE_INFINITY, 8f))
        assertEquals(2f, minimum, 0.0001f)
        assertEquals(8f, maximum, 0.0001f)
    }

    @Test
    fun emptyBoundsUseConstantSafeRange() {
        val (minimum, maximum) = AnimationGraphScale.bounds(emptyList())
        assertEquals(0f, minimum, 0.0001f)
        assertEquals(0f, maximum, 0.0001f)
        assertEquals(0.5f, AnimationGraphScale.normalize(0f, minimum, maximum), 0.0001f)
    }

    @Test
    fun sampledAnticipationCurveBoundsIncludeRealEvaluatorUndershoot() {
        val values = sampledValues(com.crafts3d.ph.animation.AnimationInterpolation.ANTICIPATION)
        val (minimum, maximum) = AnimationGraphScale.bounds(values)

        assertEquals(true, minimum < 0f)
        assertEquals(10f, maximum, 0.0001f)
        assertEquals(0f, AnimationGraphScale.normalize(minimum, minimum, maximum), 0.0001f)
    }

    @Test
    fun sampledSpringCurveBoundsIncludeRealEvaluatorOvershoot() {
        val values = sampledValues(com.crafts3d.ph.animation.AnimationInterpolation.SPRING_DAMPING)
        val (minimum, maximum) = AnimationGraphScale.bounds(values)

        assertEquals(0f, minimum, 0.0001f)
        assertEquals(true, maximum > 10f)
        assertEquals(1f, AnimationGraphScale.normalize(maximum, minimum, maximum), 0.0001f)
    }

    private fun sampledValues(
        interpolation: com.crafts3d.ph.animation.AnimationInterpolation
    ): List<Float> {
        val track = com.crafts3d.ph.animation.AnimationTrack(
            objectId = "graph-test",
            channel = com.crafts3d.ph.animation.AnimationChannel.POSITION,
            keyframes = listOf(
                com.crafts3d.ph.animation.AnimationKeyframe(
                    1,
                    com.crafts3d.ph.scene.Vector3(0f, 0f, 0f),
                    interpolation
                ),
                com.crafts3d.ph.animation.AnimationKeyframe(
                    101,
                    com.crafts3d.ph.scene.Vector3(10f, 10f, 10f)
                )
            )
        )
        return (0..100).mapNotNull { sample ->
            com.crafts3d.ph.animation.AnimationEvaluator.evaluate(track, 1.0 + sample)
                ?.x
        }
    }

}
