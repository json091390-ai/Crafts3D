package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test

class PathMotionEvaluatorTest {
    private fun straightPath(id: String = "path-a", y: Float = 0f) = BezierMotionPath(
        id = id,
        name = id,
        points = listOf(
            BezierPathPoint(Vector3(0f, y, 0f), outgoingHandle = Vector3(3.33f, 0f, 0f)),
            BezierPathPoint(Vector3(10f, y, 0f), incomingHandle = Vector3(-3.33f, 0f, 0f))
        )
    )

    private fun attachment(
        cameraId: String = "camera-a",
        pathId: String = "path-a",
        loop: Boolean = false,
        reverse: Boolean = false
    ) = PathMotionAttachment(
        cameraId = cameraId,
        pathId = pathId,
        startFrame = 0,
        endFrame = 100,
        loop = loop,
        reverse = reverse,
        lookAheadDistance = 2f
    )

    @Test
    fun evaluatesStartMiddleAndEndOfBezierPath() {
        val path = straightPath()
        val start = PathMotionEvaluator.evaluate(path, attachment(), 0)!!
        val middle = PathMotionEvaluator.evaluate(path, attachment(), 50)!!
        val end = PathMotionEvaluator.evaluate(path, attachment(), 100)!!

        assertEquals(0f, start.position.x, 0.03f)
        assertEquals(5f, middle.position.x, 0.08f)
        assertEquals(10f, end.position.x, 0.03f)
        assertEquals(1f, middle.direction.x, 0.001f)
    }

    @Test
    fun independentCamerasCanFollowDifferentPaths() {
        val first = straightPath("path-a", 0f)
        val second = straightPath("path-b", 20f)
        val a = PathMotionEvaluator.evaluate(first, attachment("camera-a", "path-a"), 50)!!
        val b = PathMotionEvaluator.evaluate(second, attachment("camera-b", "path-b"), 50)!!

        assertEquals(5f, a.position.x, 0.08f)
        assertEquals(0f, a.position.y, 0.001f)
        assertEquals(20f, b.position.y, 0.001f)
        assertNotEquals(a.position, b.position)
    }

    @Test
    fun reversePlaybackStartsAtEndAndMovesTowardBeginning() {
        val sample = PathMotionEvaluator.evaluate(straightPath(), attachment(reverse = true), 0)!!
        val middle = PathMotionEvaluator.evaluate(straightPath(), attachment(reverse = true), 50)!!

        assertEquals(10f, sample.position.x, 0.03f)
        assertEquals(5f, middle.position.x, 0.08f)
        assertTrue(sample.direction.x < 0f)
        assertTrue(sample.lookAtTarget.x < sample.position.x)
    }

    @Test
    fun loopWrapsToBeginningAfterDuration() {
        val path = straightPath()
        val settings = attachment(loop = true)
        val atEnd = PathMotionEvaluator.evaluate(path, settings, 100)!!
        val afterEnd = PathMotionEvaluator.evaluate(path, settings, 101)!!
        val afterTwoCycles = PathMotionEvaluator.evaluate(path, settings, 200)!!

        assertEquals(0f, atEnd.progress, 0.001f)
        assertTrue(afterEnd.position.x < 0.2f)
        assertEquals(0f, afterTwoCycles.position.x, 0.03f)
    }

    @Test
    fun speedChangesProgressAndLookAheadProducesForwardTarget() {
        val path = straightPath()
        val faster = attachment().copy(speed = 2f)
        val sample = PathMotionEvaluator.evaluate(path, faster, 25)!!

        assertEquals(5f, sample.position.x, 0.08f)
        assertTrue(sample.lookAtTarget.x > sample.position.x)
    }

    @Test
    fun rejectsMismatchedPathIdsInvalidSettingsAndDegeneratePaths() {
        assertNull(PathMotionEvaluator.evaluate(straightPath(), attachment(pathId = "other"), 10))
        assertFalse(attachment().copy(speed = 0f).isValid())
        assertFalse(attachment().copy(endFrame = 0).isValid())

        val degenerate = BezierMotionPath(
            id = "flat",
            name = "Flat",
            points = listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3()))
        )
        assertNull(PathMotionEvaluator.evaluate(degenerate, attachment(pathId = "flat"), 10))
    }
    @Test
    fun millisecondTimelineEvaluatesStartMiddleAndEndWithoutFrameQuantization() {
        val path = straightPath()
        val config = PathMotionTimelineSettings(durationMs = 60_000L)
        val start = PathMotionEvaluator.evaluateAtTime(path, attachment(), 0L, config)!!
        val middle = PathMotionEvaluator.evaluateAtTime(path, attachment(), 30_000L, config)!!
        val end = PathMotionEvaluator.evaluateAtTime(path, attachment(), 60_000L, config)!!

        assertEquals(0f, start.position.x, 0.03f)
        assertEquals(5f, middle.position.x, 0.08f)
        assertEquals(10f, end.position.x, 0.03f)
    }

    @Test
    fun timelineSmoothnessChangesProgressButNotConfiguredDuration() {
        val path = straightPath()
        val linear = PathMotionTimelineSettings(durationMs = 10_000L, smoothness = 1f)
        val easeIn = linear.copy(smoothness = 2f)
        val easeOut = linear.copy(smoothness = 0f)
        val linearMid = PathMotionEvaluator.evaluateAtTime(path, attachment(), 5_000L, linear)!!
        val easeInMid = PathMotionEvaluator.evaluateAtTime(path, attachment(), 5_000L, easeIn)!!
        val easeOutMid = PathMotionEvaluator.evaluateAtTime(path, attachment(), 5_000L, easeOut)!!

        assertEquals(5f, linearMid.position.x, 0.08f)
        assertEquals(2.5f, easeInMid.position.x, 0.12f)
        assertTrue(easeOutMid.position.x > linearMid.position.x)
        assertEquals(10_000L, easeIn.durationMs)
    }

    @Test
    fun timelineLoopUsesElapsedMillisecondsAndManualFpsDoesNotChangeDuration() {
        val path = straightPath()
        val loop = attachment(loop = true)
        val settings = PathMotionTimelineSettings(
            durationMs = 2_000L,
            fps = FrameFpsSettings(FrameFpsMode.MANUAL, 120)
        )
        val beforeWrap = PathMotionEvaluator.evaluateAtTime(path, loop, 1_999L, settings)!!
        val afterWrap = PathMotionEvaluator.evaluateAtTime(path, loop, 2_001L, settings)!!

        assertTrue(beforeWrap.position.x > 9.5f)
        assertTrue(afterWrap.position.x < 0.2f)
        assertEquals(120, settings.resolveFps(60, 60f))
        assertEquals(2_000L, settings.durationMs)
    }

    @Test
    fun timelineRejectsInvalidDurationAndSmoothness() {
        assertFalse(PathMotionTimelineSettings(0L).isValid())
        assertFalse(PathMotionTimelineSettings(1_000L, smoothness = Float.NaN).isValid())
        assertFalse(PathMotionTimelineSettings(1_000L, smoothness = 2.1f).isValid())
    }


    @Test
    fun bezierHandlesShapeCurveAndRemainIndependentAtEachAnchor() {
        val path = BezierMotionPath(
            id = "handled-curve",
            name = "Handled Curve",
            points = listOf(
                BezierPathPoint(
                    Vector3(0f, 0f, 0f),
                    outgoingHandle = Vector3(0f, 10f, 0f)
                ),
                BezierPathPoint(
                    Vector3(10f, 0f, 0f),
                    incomingHandle = Vector3(0f, 10f, 0f)
                )
            )
        )
        val sample = PathMotionEvaluator.evaluate(path, attachment(pathId = path.id), 50)!!

        // At t=0.5, the two raised control handles produce a 7.5-unit arc.
        assertEquals(5f, sample.position.x, 0.08f)
        assertEquals(7.5f, sample.position.y, 0.12f)
        assertEquals(0f, PathMotionEvaluator.evaluate(path, attachment(pathId = path.id), 0)!!.position.y, 0.001f)
        assertEquals(0f, PathMotionEvaluator.evaluate(path, attachment(pathId = path.id), 100)!!.position.y, 0.001f)

        val asymmetric = path.copy(points = path.points.mapIndexed { index, point ->
            if (index == 0) point.copy(outgoingHandle = Vector3(0f, 2f, 0f)) else point
        })
        val asymmetricSample = PathMotionEvaluator.evaluate(
            asymmetric,
            attachment(pathId = asymmetric.id),
            50
        )!!
        assertTrue(asymmetricSample.position.y < sample.position.y)
    }


    @Test
    fun millisecondPlaybackAppliesSpeedAndReverseWithoutChangingConfiguredDuration() {
        val path = straightPath()
        val settings = PathMotionTimelineSettings(durationMs = 10_000L)
        val faster = attachment().copy(speed = 2f)
        val start = PathMotionEvaluator.evaluateAtTime(path, faster, 0L, settings)!!
        val quarter = PathMotionEvaluator.evaluateAtTime(path, faster, 2_500L, settings)!!
        val halfway = PathMotionEvaluator.evaluateAtTime(path, faster, 5_000L, settings)!!

        assertEquals(0f, start.position.x, 0.03f)
        assertEquals(5f, quarter.position.x, 0.08f)
        assertEquals(10f, halfway.position.x, 0.03f)
        assertEquals(10_000L, settings.durationMs)

        val reversed = faster.copy(reverse = true)
        val reverseStart = PathMotionEvaluator.evaluateAtTime(path, reversed, 0L, settings)!!
        val reverseQuarter = PathMotionEvaluator.evaluateAtTime(path, reversed, 2_500L, settings)!!
        assertEquals(10f, reverseStart.position.x, 0.03f)
        assertEquals(5f, reverseQuarter.position.x, 0.08f)
    }

}
