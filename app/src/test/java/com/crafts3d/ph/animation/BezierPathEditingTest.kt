package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test

class BezierPathEditingTest {
    @Test
    fun splittingSegmentPreservesOriginalCurveAcrossItsEntireLength() {
        val start = BezierPathPoint(
            Vector3(0f, 0f, 0f),
            outgoingHandle = Vector3(2f, 8f, -1f)
        )
        val end = BezierPathPoint(
            Vector3(10f, 2f, 3f),
            incomingHandle = Vector3(-4f, 5f, -2f)
        )
        val split = BezierPathEditing.splitSegment(start, end, 0.37f)!!
        val original = BezierMotionPath(id = "original", name = "Original", points = listOf(start, end))
        val divided = BezierMotionPath(
            id = "divided",
            name = "Divided",
            points = listOf(split.first, split.second, split.third)
        )
        val originalAttachment = PathMotionAttachment("shape", original.id)
        val dividedAttachment = PathMotionAttachment("shape", divided.id)

        for (frame in 0..100 step 5) {
            val a = PathMotionEvaluator.evaluate(original, originalAttachment, frame)!!
            val b = PathMotionEvaluator.evaluate(divided, dividedAttachment, frame)!!
            assertEquals("x at frame $frame", a.position.x, b.position.x, 0.025f)
            assertEquals("y at frame $frame", a.position.y, b.position.y, 0.025f)
            assertEquals("z at frame $frame", a.position.z, b.position.z, 0.025f)
        }
    }

    @Test
    fun splitRejectsNonFiniteOrEndpointParameters() {
        val a = BezierPathPoint(Vector3())
        val b = BezierPathPoint(Vector3(1f, 0f, 0f))
        assertNull(BezierPathEditing.splitSegment(a, b, 0f))
        assertNull(BezierPathEditing.splitSegment(a, b, 1f))
        assertNull(BezierPathEditing.splitSegment(a, b, Float.NaN))
    }
}
