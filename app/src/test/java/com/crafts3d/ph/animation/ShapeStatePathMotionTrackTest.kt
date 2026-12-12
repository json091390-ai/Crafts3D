package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShapeStatePathMotionTrackTest {
    private fun path(id: String = "cube-path") = BezierMotionPath(
        id = id,
        name = id,
        points = listOf(
            BezierPathPoint(Vector3(0f, 0f, 0f), outgoingHandle = Vector3(3.33f, 0f, 0f)),
            BezierPathPoint(Vector3(10f, 0f, 0f), incomingHandle = Vector3(-3.33f, 0f, 0f))
        )
    )

    private fun state(shapeId: String, stateId: String = "A") =
        ShapeAnimationStateSnapshot(
            shapeId = shapeId,
            stateId = stateId,
            displayName = "State $stateId",
            frames = listOf(AnimationFrameSegment(1, 0L, 60_000L))
        )

    private fun track(shapeId: String, stateId: String = "A", pathId: String = "$shapeId-path") : ShapeStatePathMotionTrack {
        val path = path(pathId)
        return ShapeStatePathMotionTrack(
            shapeId = shapeId,
            stateId = stateId,
            path = path,
            attachment = PathMotionAttachment(
                cameraId = shapeId,
                pathId = path.id,
                startFrame = 0,
                endFrame = 100
            ),
            settings = PathMotionTimelineSettings(durationMs = 60_000L)
        )
    }

    @Test
    fun pathTrackEvaluatesAgainstSharedClockAndItsOwnShapeState() {
        val cubeState = state("cube")
        val cubeTrack = track("cube")
        val clock = GlobalAnimationClockSnapshot(30_000L, 60_000L, true)

        val sample = cubeTrack.evaluate(cubeState, clock)

        assertNotNull(sample)
        assertEquals(5f, sample!!.position.x, 0.08f)
        assertNull(cubeTrack.evaluate(state("sphere"), clock))
        assertNull(cubeTrack.evaluate(state("cube", "B"), clock))
    }

    @Test
    fun differentShapesCanOwnIndependentPathTracksAtSameClockTime() {
        val cubeTrack = track("cube")
        val sphereTrack = track("sphere", pathId = "sphere-path")
        val clock = GlobalAnimationClockSnapshot(15_000L, 60_000L, true)

        val cube = cubeTrack.evaluate(state("cube"), clock)!!
        val sphere = sphereTrack.evaluate(state("sphere"), clock)!!

        assertEquals(2.5f, cube.position.x, 0.08f)
        assertEquals(2.5f, sphere.position.x, 0.08f)
        assertNotEquals(cubeTrack.path.id, sphereTrack.path.id)
    }

    @Test
    fun trackRejectsAttachmentOwnedByAnotherShapeOrPath() {
        val valid = track("cube")
        assertTrue(valid.isValid())
        assertFalse(valid.copy(attachment = valid.attachment.copy(cameraId = "sphere")).isValid())
        assertFalse(valid.copy(attachment = valid.attachment.copy(pathId = "other")).isValid())
        assertFalse(valid.copy(settings = valid.settings.copy(durationMs = 0L)).isValid())
    }
}
