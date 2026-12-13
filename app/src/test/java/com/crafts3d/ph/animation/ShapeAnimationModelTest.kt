package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShapeAnimationModelTest {
    private fun state(
        shapeId: String,
        stateId: String = "A",
        frames: List<AnimationFrameSegment> = listOf(
            AnimationFrameSegment(1, 0L, 30_000L),
            AnimationFrameSegment(2, 30_000L, 60_000L)
        )
    ) = ShapeAnimationStateSnapshot(shapeId, stateId, "State $stateId", frames)

    @Test
    fun secondsAndMinutesConvertToTheSameCanonicalMilliseconds() {
        assertEquals(30_000L, AnimationDuration(30.0, AnimationTimeUnit.SECONDS).toMillis())
        assertEquals(60_000L, AnimationDuration(1.0, AnimationTimeUnit.MINUTES).toMillis())
        assertNull(AnimationDuration(0.0).toMillis())
        assertNull(AnimationDuration(Double.NaN).toMillis())
    }

    @Test
    fun twoDifferentShapesMayEachOwnTheirOwnStateA() {
        val cube = state("cube")
        val sphere = state("sphere", frames = listOf(
            AnimationFrameSegment(1, 0L, 20_000L),
            AnimationFrameSegment(2, 20_000L, 40_000L),
            AnimationFrameSegment(3, 40_000L, 60_000L)
        ))
        val project = ShapeAnimationProjectData(
            states = listOf(cube, sphere),
            activeStateByShape = mapOf("cube" to "A", "sphere" to "A")
        )

        assertTrue(project.isValid())
        assertEquals("A", project.activeState("cube")?.stateId)
        assertEquals(2, project.activeState("cube")?.frames?.size)
        assertEquals(3, project.activeState("sphere")?.frames?.size)
    }

    @Test
    fun activeSceneDurationIncludesLongerPathMotionTrack() {
        val ownerState = state(
            "cube",
            frames = listOf(AnimationFrameSegment(1, 0L, 10_000L))
        )
        val path = BezierMotionPath(
            id = "cube-path",
            name = "Cube Path",
            points = listOf(
                BezierPathPoint(Vector3()),
                BezierPathPoint(Vector3(10f, 0f, 0f))
            )
        )
        val pathTrack = ShapeStatePathMotionTrack(
            shapeId = "cube",
            stateId = "A",
            path = path,
            attachment = PathMotionAttachment("cube", path.id),
            settings = PathMotionTimelineSettings(30_000L)
        )
        val project = ShapeAnimationProjectData(
            states = listOf(ownerState),
            activeStateByShape = mapOf("cube" to "A"),
            pathMotionTracks = listOf(pathTrack)
        )

        assertTrue(project.isValid())
        assertEquals(30_000L, project.activeDurationMs())
        assertEquals(10_000L, project.copy(pathMotionTracks = emptyList()).activeDurationMs())
    }

    @Test
    fun frameSegmentsMustBeContiguousAndNumberedFromOne() {
        val gap = state("cube", frames = listOf(
            AnimationFrameSegment(1, 0L, 10_000L),
            AnimationFrameSegment(2, 11_000L, 20_000L)
        ))
        val wrongNumber = state("sphere", frames = listOf(
            AnimationFrameSegment(1, 0L, 10_000L),
            AnimationFrameSegment(3, 10_000L, 20_000L)
        ))

        assertFalse(gap.isValid())
        assertFalse(wrongNumber.isValid())
    }

    @Test
    fun keyframesCanBePlacedAtAnyTimeInsideTheCombinedFrameRange() {
        val value = state("cube").copy(
            keyframes = listOf(
                TimedTransformKeyframe(0L, Transform3D()),
                TimedTransformKeyframe(12_500L, Transform3D(position = Vector3(2f, 0f, 0f))),
                TimedTransformKeyframe(60_000L, Transform3D(position = Vector3(8f, 0f, 0f)))
            )
        )

        assertTrue(value.isValid())
        assertEquals(1, value.frameAt(12_500L)?.frameNumber)
        assertEquals(2, value.frameAt(30_000L)?.frameNumber)
    }

    @Test
    fun globalPlaybackFpsControlsViewportCadenceWithoutChangingDuration() {
        assertEquals(41L, PlaybackFrameRate.frameIntervalMs(24, 120f))
        assertEquals(16L, PlaybackFrameRate.frameIntervalMs(60, 120f))
        assertEquals(8L, PlaybackFrameRate.frameIntervalMs(120, 60f))
        assertEquals(8L, PlaybackFrameRate.frameIntervalMs(null, 120f))
        assertEquals(16L, PlaybackFrameRate.frameIntervalMs(null, 0f))
        assertEquals(4L, PlaybackFrameRate.frameIntervalMs(500, 60f))
        assertEquals(8L, PlaybackFrameRate.sceneFrameIntervalMs(listOf(60, 120), 60, 60f))
        assertEquals(33L, PlaybackFrameRate.sceneFrameIntervalMs(listOf(24, 30), 60, 120f))
        assertEquals(8L, PlaybackFrameRate.sceneFrameIntervalMs(emptyList(), null, 120f))

        val clock = GlobalAnimationClock()
        clock.setDuration(60_000L)
        assertTrue(clock.play(0L))
        assertEquals(10_000L, clock.snapshot(10_000L).currentTimeMs)
    }

    @Test
    fun frameFpsSupportsGlobalAutoAndManualOverrides() {
        assertEquals(60, FrameFpsSettings().resolve(60, 120f))
        assertEquals(120, FrameFpsSettings(FrameFpsMode.AUTO_DISPLAY).resolve(60, 120f))
        assertEquals(30, FrameFpsSettings(FrameFpsMode.MANUAL, 30).resolve(60, 120f))
        assertFalse(FrameFpsSettings(FrameFpsMode.MANUAL, null).isValid())
        assertFalse(FrameFpsSettings(FrameFpsMode.INHERIT_GLOBAL, 30).isValid())
    }

    @Test
    fun oneGlobalClockKeepsDifferentShapeTracksSynchronized() {
        val cube = state("cube")
        val sphere = state("sphere", frames = listOf(
            AnimationFrameSegment(1, 0L, 15_000L),
            AnimationFrameSegment(2, 15_000L, 30_000L)
        ))
        val clock = GlobalAnimationClockSnapshot(20_000L, 60_000L, true)

        assertEquals(20_000L, clock.timeFor(cube))
        assertEquals(20_000L, clock.timeFor(sphere))
        assertEquals(35_000L, clock.advance(15_000L).currentTimeMs)
        assertEquals(60_000L, clock.advance(50_000L).currentTimeMs)
        assertFalse(clock.advance(50_000L).isPlaying)
    }

    @Test
    fun globalLoopResetsAllTracksThroughOneClock() {
        val clock = GlobalAnimationClockSnapshot(55_000L, 60_000L, true, loopEnabled = true)
        assertEquals(5_000L, clock.advance(10_000L).currentTimeMs)
        assertTrue(clock.advance(10_000L).isPlaying)
    }

    @Test
    fun globalClockPlayPauseResumeAndStopUseMonotonicElapsedTime() {
        val clock = GlobalAnimationClock()
        clock.setDuration(60_000L)

        assertTrue(clock.play(1_000L))
        assertEquals(10_000L, clock.snapshot(11_000L).currentTimeMs)

        val paused = clock.pause(16_000L)
        assertEquals(15_000L, paused.currentTimeMs)
        assertFalse(paused.isPlaying)

        assertTrue(clock.play(50_000L))
        assertEquals(20_000L, clock.snapshot(55_000L).currentTimeMs)

        val stopped = clock.stop()
        assertEquals(0L, stopped.currentTimeMs)
        assertFalse(stopped.isPlaying)
    }

    @Test
    fun changingSceneDurationWhilePlayingPreservesElapsedTimeAndClampsWhenShortened() {
        val clock = GlobalAnimationClock()
        clock.setDuration(60_000L)
        assertTrue(clock.play(1_000L))

        // Extending the scene at 11 seconds must preserve the current 10-second playhead.
        clock.setDuration(120_000L, 11_000L)
        assertEquals(15_000L, clock.snapshot(16_000L).currentTimeMs)
        assertTrue(clock.snapshot(16_000L).isPlaying)

        // Shortening below the current playhead clamps to the new end and stops cleanly.
        clock.setDuration(12_000L, 16_000L)
        val shortened = clock.snapshot(20_000L)
        assertEquals(12_000L, shortened.currentTimeMs)
        assertFalse(shortened.isPlaying)
    }

    @Test
    fun globalClockFinishesAtLongestTrackDurationAndCanRestart() {
        val clock = GlobalAnimationClock()
        clock.setDuration(60_000L)
        assertTrue(clock.play(0L))

        val finished = clock.snapshot(60_000L)
        assertEquals(60_000L, finished.currentTimeMs)
        assertFalse(finished.isPlaying)

        assertTrue(clock.play(70_000L))
        assertEquals(0L, clock.snapshot(70_000L).currentTimeMs)
    }

    @Test
    fun globalClockSeekKeepsPlaybackAnchoredAndLoopWrapsWholeScene() {
        val clock = GlobalAnimationClock()
        clock.setDuration(60_000L)
        assertTrue(clock.play(1_000L))
        clock.seek(25_000L, 5_000L)
        assertEquals(30_000L, clock.snapshot(10_000L).currentTimeMs)

        clock.setLoopEnabled(true)
        assertTrue(clock.play(20_000L))
        assertEquals(35_000L, clock.snapshot(85_000L).currentTimeMs)
        assertTrue(clock.snapshot(85_000L).isPlaying)
    }

}
