package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationBatchEvaluationTest {
    @Test
    fun evaluateAllMatchesSingleTrackEvaluationAtInterpolatedFrame() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 20))
        val first = Transform3D(position = Vector3(0f, 0f, 0f))
        val last = Transform3D(position = Vector3(10f, 4f, -2f))
        engine.addKeyframe("A", "cube", 0, first)
        engine.addKeyframe("A", "cube", 20, last)

        val batch = engine.evaluateAll("A", 10)

        assertEquals(setOf("cube"), batch.keys)
        assertEquals(engine.evaluate("A", "cube", 10), batch["cube"])
    }

    @Test
    fun evaluateAllReturnsEmptyForUnknownStateAndIncludesEveryTrack() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 5))
        engine.addKeyframe("A", "cube", 0, Transform3D())
        engine.addKeyframe("A", "sphere", 5, Transform3D(position = Vector3(2f, 0f, 0f)))

        assertTrue(engine.evaluateAll("missing", 2).isEmpty())
        assertEquals(setOf("cube", "sphere"), engine.evaluateAll("A", 2).keys)
    }
}
