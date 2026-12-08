package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test

class AnimationRecorderTest {
    @Test
    fun recordingOffIgnoresTransformChanges() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        val recorder = AnimationRecorder(engine)

        assertFalse(recorder.record("A", 2, "cube", Transform3D()))
        assertTrue(engine.keyframes("A", "cube").isEmpty())
    }

    @Test
    fun recordingOnCapturesCommittedTransformAtCurrentFrame() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        val recorder = AnimationRecorder(engine)
        val transform = Transform3D(position = Vector3(3f, 4f, 5f))
        recorder.setRecording(true)

        assertTrue(recorder.record("A", 4, "cube", transform))
        assertEquals(listOf(TransformKeyframe(4, transform)), engine.keyframes("A", "cube"))
    }

    @Test
    fun recordingCapturesMultipleObjectsIndependently() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        val recorder = AnimationRecorder(engine)
        recorder.setRecording(true)
        val cube = Transform3D(position = Vector3(1f, 0f, 0f))
        val sphere = Transform3D(position = Vector3(0f, 2f, 0f))

        assertTrue(recorder.record("A", 5, "cube", cube))
        assertTrue(recorder.record("A", 5, "sphere", sphere))
        assertEquals(cube, engine.keyframes("A", "cube").single().transform)
        assertEquals(sphere, engine.keyframes("A", "sphere").single().transform)
    }

    @Test
    fun repeatedSameTransformDoesNotCreateExtraUndoEntries() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        val recorder = AnimationRecorder(engine)
        val transform = Transform3D(position = Vector3(2f, 0f, 0f))
        recorder.setRecording(true)

        assertTrue(recorder.record("A", 3, "cube", transform))
        assertTrue(recorder.record("A", 3, "cube", transform))
        assertNotNull(engine.undo("A"))
        assertFalse(engine.canUndo("A"))
    }

    @Test
    fun changedTransformAtSameFrameUpdatesExistingRecordedKeyframe() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        val recorder = AnimationRecorder(engine)
        recorder.setRecording(true)
        val first = Transform3D(position = Vector3(1f, 0f, 0f))
        val second = Transform3D(position = Vector3(9f, 0f, 0f))

        assertTrue(recorder.record("A", 6, "cube", first))
        assertTrue(recorder.record("A", 6, "cube", second))
        assertEquals(listOf(TransformKeyframe(6, second)), engine.keyframes("A", "cube"))
        assertEquals(first, engine.undo("A")!!.tracks.single().keyframes.single().transform)
    }

    @Test
    fun disablingRecordingStopsFurtherCapture() {
        val engine = AnimationEngine()
        engine.ensureState("A", AnimationFrameRange(0, 10))
        val recorder = AnimationRecorder(engine)
        recorder.setRecording(true)
        val transform = Transform3D(position = Vector3(1f, 0f, 0f))
        assertTrue(recorder.record("A", 1, "cube", transform))
        recorder.setRecording(false)

        assertFalse(recorder.record("A", 2, "cube", Transform3D(position = Vector3(2f, 0f, 0f))))
        assertTrue(engine.keyframes("A", "cube").none { it.frame == 2 })
    }
}
