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
}
