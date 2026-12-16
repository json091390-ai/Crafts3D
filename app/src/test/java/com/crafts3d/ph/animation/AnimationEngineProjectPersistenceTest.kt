package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationEngineProjectPersistenceTest {
    @Test
    fun restoresAllStatesAndKeyframesWithoutRestoringUndoHistory() {
        val firstTransform = Transform3D(position = Vector3(1f, 2f, 3f))
        val secondTransform = Transform3D(position = Vector3(4f, 5f, 6f))
        val snapshots = listOf(
            AnimationStateSnapshot(
                "A",
                AnimationFrameRange(0, 20),
                listOf(TransformAnimationTrack("cube", listOf(TransformKeyframe(0, firstTransform))))
            ),
            AnimationStateSnapshot(
                "B",
                AnimationFrameRange(10, 40),
                listOf(TransformAnimationTrack("sphere", listOf(TransformKeyframe(30, secondTransform))))
            )
        )
        val engine = AnimationEngine()

        assertTrue(engine.restoreSnapshots(snapshots))
        assertEquals(listOf("A", "B"), engine.stateIds())
        assertEquals(snapshots, engine.snapshots())
        assertFalse(engine.canUndo("A"))
        assertFalse(engine.canRedo("B"))
    }

    @Test
    fun invalidRestoreLeavesExistingAnimationDataUntouched() {
        val engine = AnimationEngine()
        engine.ensureState("Existing", AnimationFrameRange(0, 5))
        val existing = Transform3D(position = Vector3(9f, 0f, 0f))
        engine.addKeyframe("Existing", "cube", 2, existing)
        val before = engine.snapshots()
        val invalid = AnimationStateSnapshot(
            "Broken",
            AnimationFrameRange(0, 5),
            listOf(
                TransformAnimationTrack(
                    "cube",
                    listOf(
                        TransformKeyframe(2, Transform3D()),
                        TransformKeyframe(2, Transform3D(position = Vector3(1f, 0f, 0f)))
                    )
                )
            )
        )

        assertFalse(engine.restoreSnapshots(listOf(invalid)))
        assertEquals(before, engine.snapshots())
        assertTrue(engine.canUndo("Existing"))
    }
}
