package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShapeAnimationEngineTest {
    private val frames = listOf(
        AnimationFrameSegment(1, 0L, 30_000L),
        AnimationFrameSegment(2, 30_000L, 60_000L)
    )

    @Test
    fun sameStateNameIsIndependentForDifferentShapes() {
        val engine = ShapeAnimationEngine()
        assertTrue(engine.ensureState("cube", "A", "State A", frames))
        assertTrue(engine.ensureState("sphere", "A", "State A", frames))
        assertTrue(engine.addKeyframe("cube", "A", 0L, Transform3D()))
        assertTrue(engine.addKeyframe("cube", "A", 60_000L, Transform3D(position = Vector3(10f, 0f, 0f))))
        assertTrue(engine.addKeyframe("sphere", "A", 0L, Transform3D()))
        assertTrue(engine.addKeyframe("sphere", "A", 60_000L, Transform3D(position = Vector3(0f, 10f, 0f))))

        assertEquals(5f, engine.evaluate("cube", "A", 30_000L)!!.position.x, 0.001f)
        assertEquals(5f, engine.evaluate("sphere", "A", 30_000L)!!.position.y, 0.001f)
        assertEquals(0f, engine.evaluate("sphere", "A", 30_000L)!!.position.x, 0.001f)
    }

    @Test
    fun keyframesMayBeAddedAtArbitraryTimesAndPlayheadEvaluationIsContinuous() {
        val engine = ShapeAnimationEngine()
        assertTrue(engine.ensureState("cube", "A", "State A", frames))
        assertTrue(engine.addKeyframe("cube", "A", 0L, Transform3D()))
        assertTrue(engine.addKeyframe("cube", "A", 12_500L, Transform3D(position = Vector3(2f, 0f, 0f))))
        assertTrue(engine.addKeyframe("cube", "A", 60_000L, Transform3D(position = Vector3(8f, 0f, 0f))))

        val before = engine.evaluate("cube", "A", 12_499L)!!.position.x
        val at = engine.evaluate("cube", "A", 12_500L)!!.position.x
        val after = engine.evaluate("cube", "A", 12_501L)!!.position.x
        assertTrue(before <= at && at <= after)
        assertEquals(2f, at, 0.0001f)
    }

    @Test
    fun snapshotAndRestorePreserveIndependentShapeTimelines() {
        val source = ShapeAnimationEngine()
        assertTrue(source.ensureState("cube", "A", "State A", frames))
        assertTrue(source.ensureState("sphere", "A", "State A", frames))
        assertTrue(source.addKeyframe("cube", "A", 0L, Transform3D()))
        assertTrue(source.addKeyframe("cube", "A", 60_000L, Transform3D(position = Vector3(5f, 0f, 0f))))
        assertTrue(source.addKeyframe("sphere", "A", 0L, Transform3D()))
        assertTrue(source.addKeyframe("sphere", "A", 60_000L, Transform3D(position = Vector3(0f, 5f, 0f))))
        val payload = source.projectData(mapOf("cube" to "A", "sphere" to "A"), 60)

        val restored = ShapeAnimationEngine()
        assertTrue(restored.restore(payload))
        assertEquals(payload.states, restored.snapshots())
        assertEquals(1, restored.statesForShape("cube").size)
        assertEquals(5f, restored.evaluate("sphere", "A", 60_000L)!!.position.y, 0.001f)
    }

    @Test
    fun sharedSceneClockEvaluatesIndependentTracksAndHoldsShorterTrack() {
        val engine = ShapeAnimationEngine()
        val shortFrames = listOf(AnimationFrameSegment(1, 0L, 30_000L))
        assertTrue(engine.ensureState("cube", "A", "State A", frames))
        assertTrue(engine.ensureState("sphere", "A", "State A", shortFrames))
        assertTrue(engine.addKeyframe("cube", "A", 0L, Transform3D()))
        assertTrue(engine.addKeyframe("cube", "A", 60_000L, Transform3D(position = Vector3(10f, 0f, 0f))))
        assertTrue(engine.addKeyframe("sphere", "A", 0L, Transform3D()))
        assertTrue(engine.addKeyframe("sphere", "A", 30_000L, Transform3D(position = Vector3(0f, 10f, 0f))))

        val active = mapOf("cube" to "A", "sphere" to "A")
        val halfway = engine.evaluateScene(
            GlobalAnimationClockSnapshot(15_000L, 60_000L, true), active
        )
        assertEquals(2.5f, halfway.getValue("cube").position.x, 0.01f)
        assertEquals(5f, halfway.getValue("sphere").position.y, 0.01f)

        val later = engine.evaluateScene(
            GlobalAnimationClockSnapshot(45_000L, 60_000L, true), active
        )
        assertEquals(7.5f, later.getValue("cube").position.x, 0.01f)
        assertEquals(10f, later.getValue("sphere").position.y, 0.01f)
    }

    @Test
    fun invalidRestoreDoesNotEraseExistingAnimation() {
        val engine = ShapeAnimationEngine()
        assertTrue(engine.ensureState("cube", "A", "State A", frames))
        assertTrue(engine.addKeyframe("cube", "A", 0L, Transform3D()))
        val before = engine.snapshots()
        val invalid = ShapeAnimationProjectData(
            states = listOf(ShapeAnimationStateSnapshot("cube", "A", "State A", listOf(
                AnimationFrameSegment(1, 0L, 10L),
                AnimationFrameSegment(3, 10L, 20L)
            )))
        )

        assertFalse(engine.restore(invalid))
        assertEquals(before, engine.snapshots())
    }
}
