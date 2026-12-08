package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test

class AnimationEngineTest {
    @Test
    fun statesKeepIndependentTracksAndFrameRanges() {
        val engine = AnimationEngine()
        assertTrue(engine.ensureState("A", AnimationFrameRange(0, 20)))
        assertTrue(engine.ensureState("B", AnimationFrameRange(10, 30)))

        assertTrue(engine.addKeyframe("A", "cube-1", 5, Transform3D(position = Vector3(5f, 0f, 0f))))
        assertTrue(engine.addKeyframe("B", "cube-1", 15, Transform3D(position = Vector3(15f, 0f, 0f))))

        assertEquals(5f, engine.evaluate("A", "cube-1", 5)?.position?.x ?: -1f, 0.0001f)
        assertEquals(15f, engine.evaluate("B", "cube-1", 15)?.position?.x ?: -1f, 0.0001f)
        assertEquals(listOf("A", "B"), engine.stateIds())
    }

    @Test
    fun evaluatesPositionRotationAndScaleBetweenKeyframes() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        engine.addKeyframe(
            "A", "cube", 0,
            Transform3D(Vector3(0f, 2f, 4f), Vector3(0f, 350f, 0f), Vector3(1f, 1f, 1f))
        )
        engine.addKeyframe(
            "A", "cube", 10,
            Transform3D(Vector3(10f, 4f, 8f), Vector3(0f, 10f, 0f), Vector3(3f, 3f, 3f))
        )

        val middle = engine.evaluate("A", "cube", 5)!!
        assertEquals(5f, middle.position.x, 0.0001f)
        assertEquals(3f, middle.position.y, 0.0001f)
        assertEquals(6f, middle.position.z, 0.0001f)
        assertEquals(0f, middle.rotation.y, 0.0001f)
        assertEquals(2f, middle.scale.x, 0.0001f)
    }

    @Test
    fun evaluationClampsToFirstAndLastKeyframes() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 20))
        val first = Transform3D(position = Vector3(1f, 0f, 0f))
        val last = Transform3D(position = Vector3(9f, 0f, 0f))
        engine.addKeyframe("A", "cube", 5, first)
        engine.addKeyframe("A", "cube", 15, last)

        assertEquals(first, engine.evaluate("A", "cube", 0))
        assertEquals(last, engine.evaluate("A", "cube", 20))
    }

    @Test
    fun duplicateKeyframesAreRejectedAndCanBeUpdatedExplicitly() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        val first = Transform3D()
        val updated = Transform3D(position = Vector3(2f, 0f, 0f))

        assertTrue(engine.addKeyframe("A", "cube", 3, first))
        assertFalse(engine.addKeyframe("A", "cube", 3, updated))
        assertTrue(engine.putKeyframe("A", "cube", 3, updated))
        assertEquals(updated, engine.evaluate("A", "cube", 3))
    }

    @Test
    fun invalidTransformsAndOutOfRangeFramesAreRejected() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))

        assertFalse(engine.addKeyframe("A", "cube", 11, Transform3D()))
        assertFalse(engine.addKeyframe("A", "cube", 1, Transform3D(scale = Vector3(0f, 1f, 1f))))
        assertFalse(engine.addKeyframe("A", " ", 1, Transform3D()))
    }

    @Test
    fun deletingKeyframeRemovesEmptyTrack() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        engine.addKeyframe("A", "cube", 4, Transform3D())

        assertNotNull(engine.deleteKeyframe("A", "cube", 4))
        assertTrue(engine.keyframes("A", "cube").isEmpty())
        assertNull(engine.evaluate("A", "cube", 4))
    }

    @Test
    fun undoAndRedoRestoreKeyframeSnapshots() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 20))
        val first = Transform3D(position = Vector3(1f, 0f, 0f))
        val second = Transform3D(position = Vector3(9f, 0f, 0f))

        assertTrue(engine.addKeyframe("A", "cube", 2, first))
        assertTrue(engine.addKeyframe("A", "cube", 18, second))
        assertTrue(engine.canUndo("A"))

        val undone = engine.undo("A")!!
        assertEquals(listOf(TransformKeyframe(2, first)), undone.tracks.single().keyframes)
        assertTrue(engine.canRedo("A"))

        val redone = engine.redo("A")!!
        assertEquals(listOf(TransformKeyframe(2, first), TransformKeyframe(18, second)), redone.tracks.single().keyframes)
    }

    @Test
    fun undoHistoryIsIndependentForEachState() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        engine.ensureState("B", AnimationFrameRange(0, 10))
        val transform = Transform3D(position = Vector3(3f, 0f, 0f))

        assertTrue(engine.addKeyframe("A", "cube", 3, transform))
        assertFalse(engine.canUndo("B"))
        assertNotNull(engine.undo("A"))
        assertTrue(engine.keyframes("A", "cube").isEmpty())
        assertTrue(engine.keyframes("B", "cube").isEmpty())
    }

    @Test
    fun newEditAfterUndoClearsRedoHistory() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        assertTrue(engine.addKeyframe("A", "cube", 2, Transform3D()))
        assertNotNull(engine.undo("A"))
        assertTrue(engine.addKeyframe("A", "cube", 4, Transform3D(position = Vector3(4f, 0f, 0f))))
        assertFalse(engine.canRedo("A"))
    }

    @Test
    fun changingRangeRemovesKeyframesOutsideNewBounds() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 20))
        engine.addKeyframe("A", "cube", 2, Transform3D())
        engine.addKeyframe("A", "cube", 18, Transform3D(position = Vector3(18f, 0f, 0f)))

        assertTrue(engine.setFrameRange("A", AnimationFrameRange(5, 15)))
        assertEquals(emptyList<TransformKeyframe>(), engine.keyframes("A", "cube"))
    }

    @Test
    fun copiesAllObjectKeyframesAtSelectedFrameToTargetFrame() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 20))
        val cube = Transform3D(position = Vector3(2f, 0f, 0f))
        val sphere = Transform3D(position = Vector3(0f, 5f, 0f))
        assertTrue(engine.addKeyframe("A", "cube", 4, cube))
        assertTrue(engine.addKeyframe("A", "sphere", 4, sphere))

        assertTrue(engine.copyKeyframesAtFrame("A", 4, 12))
        assertEquals(cube, engine.evaluate("A", "cube", 12))
        assertEquals(sphere, engine.evaluate("A", "sphere", 12))
        assertTrue(engine.canUndo("A"))

        val undone = engine.undo("A")!!
        assertTrue(undone.tracks.all { track -> track.keyframes.none { it.frame == 12 } })
        val redone = engine.redo("A")!!
        assertTrue(redone.tracks.all { track -> track.keyframes.any { it.frame == 12 } })
    }

    @Test
    fun copyRejectsInvalidFramesEmptySourceAndExistingTargetWithoutPartialChanges() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        assertTrue(engine.addKeyframe("A", "cube", 2, Transform3D()))
        assertTrue(engine.addKeyframe("A", "sphere", 2, Transform3D(position = Vector3(2f, 0f, 0f))))
        assertTrue(engine.addKeyframe("A", "cube", 8, Transform3D(position = Vector3(8f, 0f, 0f))))

        assertFalse(engine.copyKeyframesAtFrame("A", 2, 2))
        assertFalse(engine.copyKeyframesAtFrame("A", 2, 11))
        assertFalse(engine.copyKeyframesAtFrame("A", 7, 9))
        // A collision on one object rejects the entire copy; sphere must not be partially copied.
        assertFalse(engine.copyKeyframesAtFrame("A", 2, 8))
        assertTrue(engine.keyframes("A", "sphere").none { it.frame == 8 })
    }

    @Test
    fun deletingSceneObjectsPrunesTracksAndUndoRedoSnapshots() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        engine.ensureState("B", AnimationFrameRange(0, 10))
        engine.addKeyframe("A", "deleted-cube", 2, Transform3D())
        engine.addKeyframe("A", "kept-sphere", 3, Transform3D(position = Vector3(3f, 0f, 0f)))
        engine.addKeyframe("B", "deleted-cube", 4, Transform3D(position = Vector3(4f, 0f, 0f)))

        assertTrue(engine.removeTracksForMissingObjects(setOf("kept-sphere")))
        assertTrue(engine.snapshot("A")!!.tracks.none { it.objectId == "deleted-cube" })
        assertTrue(engine.snapshot("B")!!.tracks.isEmpty())

        // History must not reintroduce a track after the corresponding object is gone.
        val undone = engine.undo("A")!!
        assertTrue(undone.tracks.none { it.objectId == "deleted-cube" })
    }

    @Test
    fun projectValidationDoesNotMutateCurrentAnimationAndRejectsInvalidPayload() {
        val engine = AnimationEngine()
        engine.ensureState("Current", AnimationFrameRange(0, 10))
        val existing = Transform3D(position = Vector3(7f, 0f, 0f))
        engine.addKeyframe("Current", "cube", 7, existing)
        val before = engine.snapshot("Current")

        val invalid = AnimationStateSnapshot(
            "Invalid",
            AnimationFrameRange(0, 10),
            listOf(
                TransformAnimationTrack(
                    "cube",
                    listOf(TransformKeyframe(2, Transform3D(scale = Vector3(0f, 1f, 1f))))
                )
            )
        )

        assertFalse(engine.canRestoreSnapshots(listOf(invalid)))
        assertFalse(engine.restoreSnapshots(listOf(invalid)))
        assertEquals(before, engine.snapshot("Current"))
        assertEquals(listOf("Current"), engine.stateIds())
    }

    @Test
    fun validProjectCanBePrevalidatedWithoutReplacingCurrentAnimation() {
        val engine = AnimationEngine()
        engine.ensureState("Current", AnimationFrameRange(0, 10))
        engine.addKeyframe("Current", "cube", 5, Transform3D())
        val incoming = listOf(
            AnimationStateSnapshot(
                "Loaded",
                AnimationFrameRange(0, 20),
                listOf(
                    TransformAnimationTrack(
                        "sphere",
                        listOf(TransformKeyframe(12, Transform3D(position = Vector3(12f, 0f, 0f))))
                    )
                )
            )
        )

        assertTrue(engine.canRestoreSnapshots(incoming))
        assertEquals(listOf("Current"), engine.stateIds())
        assertNotNull(engine.snapshot("Current"))
    }

    @Test
    fun deletedObjectIsAlsoRemovedFromHistoryWhenItsLiveTrackWasAlreadyDeleted() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        engine.addKeyframe("A", "deleted-cube", 4, Transform3D())
        assertNotNull(engine.deleteKeyframe("A", "deleted-cube", 4))

        // The live track is empty, but undo still contains the deleted object's old track.
        assertTrue(engine.removeTracksForMissingObjects(emptySet()))
        val restoredByUndo = engine.undo("A")!!
        assertTrue(restoredByUndo.tracks.none { it.objectId == "deleted-cube" })
    }
    @Test
    fun interpolationModeShapesTheSegmentFromItsKeyframe() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        engine.addKeyframe("A", "cube", 0, Transform3D(position = Vector3(0f, 0f, 0f)))
        engine.addKeyframe("A", "cube", 10, Transform3D(position = Vector3(10f, 0f, 0f)))

        assertTrue(engine.setInterpolation("A", "cube", 0, InterpolationSettings(InterpolationMode.EASE_IN)))
        assertEquals(3.153568f, engine.evaluate("A", "cube", 5)!!.position.x, 0.001f)

        assertTrue(engine.setInterpolation("A", "cube", 0, InterpolationSettings(InterpolationMode.EASE_OUT)))
        assertEquals(6.846432f, engine.evaluate("A", "cube", 5)!!.position.x, 0.001f)

        assertTrue(engine.setInterpolation("A", "cube", 0, InterpolationSettings(InterpolationMode.LINEAR)))
        assertEquals(5f, engine.evaluate("A", "cube", 5)!!.position.x, 0.0001f)
    }

    @Test
    fun interpolationStatusDistinguishesDefaultFromExplicitlyAppliedSettings() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        engine.addKeyframe("A", "cube", 0, Transform3D())

        assertEquals(false, engine.hasExplicitInterpolation("A", "cube", 0))
        assertTrue(engine.setInterpolation("A", "cube", 0, InterpolationSettings(InterpolationMode.LINEAR)))
        assertEquals(true, engine.hasExplicitInterpolation("A", "cube", 0))
    }

    @Test
    fun interpolationProgressIsIndependentOfKeyframeRangeForEveryPreset() {
        val modes = listOf(
            InterpolationMode.LINEAR,
            InterpolationMode.EASE_IN,
            InterpolationMode.EASE_OUT,
            InterpolationMode.EASE_IN_OUT
        )
        val sampleFramesShort = listOf(2, 5, 8)
        val sampleFramesLong = listOf(24, 60, 96)

        modes.forEach { mode ->
            fun evaluateAt(endFrame: Int, sampleFrames: List<Int>): List<Float> {
                val engine = AnimationEngine()
                engine.ensureState("A", AnimationFrameRange(0, endFrame))
                engine.addKeyframe("A", "cube", 0, Transform3D(position = Vector3(0f, 0f, 0f)))
                engine.addKeyframe("A", "cube", endFrame, Transform3D(position = Vector3(100f, 0f, 0f)))
                assertTrue(engine.setInterpolation("A", "cube", 0, InterpolationSettings(mode)))
                return sampleFrames.map { frame -> engine.evaluate("A", "cube", frame)!!.position.x }
            }

            val shortProgress = evaluateAt(10, sampleFramesShort)
            val longProgress = evaluateAt(120, sampleFramesLong)
            shortProgress.zip(longProgress).forEach { (shortValue, longValue) ->
                assertEquals("Mode $mode must preserve normalized curve progress", shortValue, longValue, 0.0001f)
            }
        }
    }

    @Test
    fun presetModesUseTheSameBezierCurveShapeAsTheGraphPresets() {
        val presets = listOf(
            InterpolationMode.LINEAR to InterpolationCurve(0.33f, 0.33f, 0.67f, 0.67f),
            InterpolationMode.EASE_IN to InterpolationCurve(0.42f, 0f, 1f, 1f),
            InterpolationMode.EASE_OUT to InterpolationCurve(0f, 0f, 0.58f, 1f),
            InterpolationMode.EASE_IN_OUT to InterpolationCurve(0.42f, 0f, 0.58f, 1f)
        )
        presets.forEach { (mode, curve) ->
            val engine = AnimationEngine()
            engine.ensureState("A", AnimationFrameRange(0, 100))
            engine.addKeyframe("A", "cube", 0, Transform3D())
            engine.addKeyframe("A", "cube", 100, Transform3D(position = Vector3(100f, 0f, 0f)))
            assertTrue(engine.setInterpolation("A", "cube", 0, InterpolationSettings(mode)))
            val actual = engine.evaluate("A", "cube", 37)!!.position.x

            fun bezier(t: Float, p1: Float, p2: Float): Float {
                val u = 1f - t
                return 3f * u * u * t * p1 + 3f * u * t * t * p2 + t * t * t
            }
            var low = 0f
            var high = 1f
            repeat(18) {
                val mid = (low + high) * 0.5f
                if (bezier(mid, curve.x1, curve.x2) < 0.37f) low = mid else high = mid
            }
            val expected = bezier((low + high) * 0.5f, curve.y1, curve.y2) * 100f
            assertEquals("Mode $mode must match its displayed Bezier preset", expected, actual, 0.0001f)
        }
    }

    @Test
    fun customCurveIsKeptInSnapshotsAndUndoHistory() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        engine.addKeyframe("A", "cube", 0, Transform3D())
        engine.addKeyframe("A", "cube", 10, Transform3D(position = Vector3(10f, 0f, 0f)))
        val custom = InterpolationSettings(
            InterpolationMode.CUSTOM,
            InterpolationCurve(0.15f, 0.05f, 0.8f, 0.95f)
        )

        assertTrue(engine.setInterpolation("A", "cube", 0, custom))
        assertEquals(custom, engine.snapshot("A")!!.tracks.single().keyframes.first().interpolation)
        assertNotNull(engine.undo("A"))
        assertEquals(InterpolationSettings(), engine.interpolationSettings("A", "cube", 0))
        assertNotNull(engine.redo("A"))
        assertEquals(custom, engine.interpolationSettings("A", "cube", 0))
    }

}
