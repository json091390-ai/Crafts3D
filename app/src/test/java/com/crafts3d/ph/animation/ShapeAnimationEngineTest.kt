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
    fun perFrameFpsAndSmoothnessAreEditableAndPersistInShapeSnapshots() {
        val session = ShapeAnimationSession()
        assertTrue(session.createState("cube", "A", "State A", frames))
        assertTrue(session.selectShape("cube"))

        assertTrue(session.updateFrameSettings(
            "cube", "A", 1, FrameFpsSettings(FrameFpsMode.MANUAL, 30), 2f
        ))
        assertFalse(session.updateFrameSettings(
            "cube", "A", 2, FrameFpsSettings(FrameFpsMode.MANUAL, 241), 1f
        ))
        assertFalse(session.updateFrameSettings(
            "cube", "A", 2, FrameFpsSettings(), 2.1f
        ))

        val snapshot = session.statesForSelectedShape().first()
        assertEquals(FrameFpsMode.MANUAL, snapshot.frames[0].fps.mode)
        assertEquals(30, snapshot.frames[0].fps.manualFps)
        assertEquals(2f, snapshot.frames[0].smoothness, 0f)
        assertEquals(FrameFpsMode.INHERIT_GLOBAL, snapshot.frames[1].fps.mode)

        val restored = ShapeAnimationSession()
        assertTrue(restored.restore(session.projectData()))
        assertEquals(snapshot, restored.run {
            selectShape("cube")
            statesForSelectedShape().first()
        })
    }

    @Test
    fun shapeOwnedBezierInterpolationChangesOnlySelectedShapesKeyframeTrack() {
        val session = ShapeAnimationSession()
        val oneMinute = listOf(AnimationFrameSegment(1, 0L, 60_000L))
        assertTrue(session.createState("cube", "A", "State A", oneMinute))
        assertTrue(session.createState("sphere", "A", "State A", oneMinute))
        assertTrue(session.addKeyframe("cube", "A", 0L, Transform3D()))
        assertTrue(session.addKeyframe("cube", "A", 60_000L, Transform3D(position = Vector3(10f, 0f, 0f))))
        assertTrue(session.addKeyframe("sphere", "A", 0L, Transform3D()))
        assertTrue(session.addKeyframe("sphere", "A", 60_000L, Transform3D(position = Vector3(0f, 10f, 0f))))

        val custom = InterpolationSettings(
            InterpolationMode.CUSTOM,
            InterpolationCurve(0.2f, 0.0f, 0.8f, 1.0f)
        )
        assertTrue(session.setInterpolation("cube", "A", 0L, custom))
        assertEquals(custom, session.interpolationSettings("cube", "A", 0L))
        assertTrue(session.hasExplicitInterpolation("cube", "A", 0L))
        assertFalse(session.hasExplicitInterpolation("sphere", "A", 0L))
        assertFalse(session.setInterpolation("cube", "A", 1_000L, custom))
        assertFalse(session.setInterpolation("cube", "A", 0L, custom.copy(
            curve = InterpolationCurve(2f, 0f, 0.5f, 1f)
        )))
    }

    @Test
    fun frameSmoothnessShapesMotionTimingWithoutChangingFrameDuration() {
        val engine = ShapeAnimationEngine()
        val tunedFrames = listOf(
            AnimationFrameSegment(1, 0L, 30_000L, smoothness = 2f),
            AnimationFrameSegment(2, 30_000L, 60_000L)
        )
        assertTrue(engine.ensureState("cube", "A", "State A", tunedFrames))
        assertTrue(engine.addKeyframe("cube", "A", 0L, Transform3D()))
        assertTrue(engine.addKeyframe("cube", "A", 60_000L, Transform3D(position = Vector3(10f, 0f, 0f))))

        // At 15s, Frame 1's 2x smoothness bias maps its local 50% time to 25%.
        assertEquals(1.25f, engine.evaluate("cube", "A", 15_000L)!!.position.x, 0.001f)
        assertEquals(30_000L, engine.stateSnapshot("cube", "A")!!.frames[0].durationMs)
        assertEquals(60_000L, engine.stateSnapshot("cube", "A")!!.durationMs)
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


    @Test
    fun changingSelectedShapeKeepsEveryShapesActiveStateAndSceneTrack() {
        val session = ShapeAnimationSession()
        val oneMinute = listOf(AnimationFrameSegment(1, 0L, 60_000L))

        assertTrue(session.createState("cube", "A", "State A", oneMinute))
        assertTrue(session.createState("sphere", "A", "State A", oneMinute))
        assertTrue(session.addKeyframe("cube", "A", 0L, Transform3D()))
        assertTrue(session.addKeyframe(
            "cube", "A", 60_000L, Transform3D(position = Vector3(10f, 0f, 0f))
        ))
        assertTrue(session.addKeyframe("sphere", "A", 0L, Transform3D()))
        assertTrue(session.addKeyframe(
            "sphere", "A", 60_000L, Transform3D(position = Vector3(0f, 10f, 0f))
        ))

        assertTrue(session.selectShape("cube"))
        assertEquals(listOf("A"), session.statesForSelectedShape().map { it.stateId })
        assertTrue(session.selectShape("sphere"))
        assertEquals(listOf("A"), session.statesForSelectedShape().map { it.stateId })

        // Changing the editing target does not clear the Cube's active State.
        assertEquals(mapOf("cube" to "A", "sphere" to "A"), session.activeStatesSnapshot())
        val evaluated = session.evaluateScene(
            GlobalAnimationClockSnapshot(30_000L, 60_000L, true)
        )
        assertEquals(5f, evaluated.getValue("cube").position.x, 0.001f)
        assertEquals(5f, evaluated.getValue("sphere").position.y, 0.001f)
    }

    @Test
    fun sessionProjectRoundTripPreservesEveryShapesActiveState() {
        val source = ShapeAnimationSession()
        val oneMinute = listOf(AnimationFrameSegment(1, 0L, 60_000L))
        assertTrue(source.createState("cube", "A", "State A", oneMinute))
        assertTrue(source.createState("cube", "B", "State B", oneMinute))
        assertTrue(source.createState("sphere", "A", "State A", oneMinute))
        assertTrue(source.selectState("cube", "B"))
        assertTrue(source.selectShape("sphere"))

        val payload = source.projectData(globalFps = 60)
        val restored = ShapeAnimationSession()
        assertTrue(restored.canRestore(payload))
        assertTrue(restored.restore(payload))

        assertEquals(mapOf("cube" to "B", "sphere" to "A"), restored.activeStatesSnapshot())
        assertTrue(restored.selectShape("cube"))
        assertEquals(listOf("A", "B"), restored.statesForSelectedShape().map { it.stateId })
        assertEquals("B", restored.activeStateForShape("cube"))
        assertEquals("A", restored.activeStateForShape("sphere"))
    }

    @Test
    fun selectingAnotherStateChangesOnlyThatShapesAnimationContext() {
        val session = ShapeAnimationSession()
        val oneMinute = listOf(AnimationFrameSegment(1, 0L, 60_000L))
        assertTrue(session.createState("cube", "A", "State A", oneMinute))
        assertTrue(session.createState("cube", "B", "State B", oneMinute))
        assertTrue(session.createState("sphere", "A", "State A", oneMinute))

        assertTrue(session.selectState("cube", "B"))
        assertEquals("B", session.activeStateForShape("cube"))
        assertEquals("A", session.activeStateForShape("sphere"))
        assertEquals(mapOf("cube" to "B", "sphere" to "A"), session.activeStatesSnapshot())
    }

    @Test
    fun selectedShapeCreatesIndependentStateIdsAndRequestedFrameSegments() {
        val session = ShapeAnimationSession()

        assertNull(session.createNextState(frameCount = 2, durationMs = 60_000L))
        assertTrue(session.selectShape("cube"))
        val cubeA = session.createNextState(frameCount = 2, durationMs = 60_000L)!!
        assertEquals("A", cubeA.stateId)
        assertEquals(listOf(1, 2), cubeA.frames.map { it.frameNumber })
        assertEquals(listOf(0L to 30_000L, 30_000L to 60_000L), cubeA.frames.map { it.startTimeMs to it.endTimeMs })

        val cubeB = session.createNextState(frameCount = 3, durationMs = 90_000L)!!
        assertEquals("B", cubeB.stateId)
        assertEquals(listOf(30_000L, 30_000L, 30_000L), cubeB.frames.map { it.durationMs })

        assertTrue(session.selectShape("sphere"))
        val sphereA = session.createNextState(frameCount = 1, durationMs = 60_000L)!!
        assertEquals("A", sphereA.stateId)
        assertEquals("A", session.activeStateForShape("sphere"))
        assertEquals("B", session.activeStateForShape("cube"))
        assertFalse(session.createNextState(frameCount = 0, durationMs = 60_000L) != null)
        assertFalse(session.createNextState(frameCount = 2, durationMs = 1L) != null)
    }


    @Test
    fun shapeStatePathMotionOverridesOnlyPositionAndPreservesOtherShapes() {
        val session = ShapeAnimationSession()
        val oneMinute = listOf(AnimationFrameSegment(1, 0L, 60_000L))
        assertTrue(session.createState("cube", "A", "State A", oneMinute))
        assertTrue(session.createState("sphere", "A", "State A", oneMinute))
        assertTrue(session.addKeyframe("cube", "A", 0L, Transform3D(
            position = Vector3(100f, 0f, 0f),
            rotation = Vector3(0f, 45f, 0f),
            scale = Vector3(2f, 2f, 2f)
        )))
        assertTrue(session.addKeyframe("cube", "A", 60_000L, Transform3D(
            position = Vector3(200f, 0f, 0f),
            rotation = Vector3(0f, 90f, 0f),
            scale = Vector3(3f, 3f, 3f)
        )))
        assertTrue(session.addKeyframe("sphere", "A", 0L, Transform3D()))
        assertTrue(session.addKeyframe("sphere", "A", 60_000L, Transform3D(
            position = Vector3(0f, 10f, 0f)
        )))

        val path = BezierMotionPath(
            id = "cube-path",
            name = "Cube Path",
            points = listOf(
                BezierPathPoint(Vector3(0f, 0f, 0f), outgoingHandle = Vector3(3.33f, 0f, 0f)),
                BezierPathPoint(Vector3(10f, 0f, 0f), incomingHandle = Vector3(-3.33f, 0f, 0f))
            )
        )
        val track = ShapeStatePathMotionTrack(
            shapeId = "cube",
            stateId = "A",
            path = path,
            attachment = PathMotionAttachment("cube", path.id),
            settings = PathMotionTimelineSettings(60_000L),
            followOrientation = false
        )
        assertTrue(session.setPathMotionTrack(track))
        assertFalse(session.setPathMotionTrack(track.copy(shapeId = "sphere")))

        val evaluated = session.evaluateScene(GlobalAnimationClockSnapshot(30_000L, 60_000L, true))
        val cube = evaluated.getValue("cube")
        val sphere = evaluated.getValue("sphere")
        assertEquals(5f, cube.position.x, 0.08f)
        assertEquals(0f, cube.position.y, 0.001f)
        assertEquals(67.5f, cube.rotation.y, 0.01f)
        assertEquals(2.5f, cube.scale.x, 0.01f)
        assertEquals(0f, sphere.position.x, 0.001f)
        assertEquals(5f, sphere.position.y, 0.01f)
    }

    @Test
    fun projectSnapshotAndRestoreKeepIndependentShapeStatePathMotionTracks() {
        val session = ShapeAnimationSession()
        val oneMinute = listOf(AnimationFrameSegment(1, 0L, 60_000L))
        assertTrue(session.createState("cube", "A", "Cube A", oneMinute))
        assertTrue(session.createState("sphere", "A", "Sphere A", oneMinute))
        val cubePath = BezierMotionPath(
            "cube-path", "Cube Path",
            listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3(8f, 0f, 0f)))
        )
        val spherePath = BezierMotionPath(
            "sphere-path", "Sphere Path",
            listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3(0f, 6f, 0f)))
        )
        val cubeTrack = ShapeStatePathMotionTrack(
            "cube", "A", cubePath, PathMotionAttachment("cube", cubePath.id),
            PathMotionTimelineSettings(60_000L, FrameFpsSettings(FrameFpsMode.MANUAL, 30), 0.8f),
            followOrientation = false
        )
        val sphereTrack = ShapeStatePathMotionTrack(
            "sphere", "A", spherePath, PathMotionAttachment("sphere", spherePath.id),
            PathMotionTimelineSettings(45_000L, FrameFpsSettings(FrameFpsMode.MANUAL, 24), 1.2f),
            followOrientation = true
        )
        assertTrue(session.setPathMotionTrack(cubeTrack))
        assertTrue(session.setPathMotionTrack(sphereTrack))
        val saved = session.projectData(globalFps = 60)

        val restored = ShapeAnimationSession()
        assertTrue(restored.restore(saved))
        assertEquals(cubeTrack, restored.pathMotionTrack("cube", "A"))
        assertEquals(sphereTrack, restored.pathMotionTrack("sphere", "A"))
        assertEquals(mapOf("cube" to "A", "sphere" to "A"), restored.activeStatesSnapshot())
    }

    @Test
    fun synchronizedPlaybackBlendsIndependentShapePathsAndHoldsShorterState() {
        val session = ShapeAnimationSession()
        val cubeFrames = listOf(AnimationFrameSegment(1, 0L, 60_000L))
        val sphereFrames = listOf(AnimationFrameSegment(1, 0L, 30_000L))
        assertTrue(session.createState("cube", "A", "Cube State A", cubeFrames))
        assertTrue(session.createState("sphere", "A", "Sphere State A", sphereFrames))

        val cubeBase = Transform3D(rotation = Vector3(0f, 40f, 0f))
        val sphereBase = Transform3D()
        assertTrue(session.addKeyframe("cube", "A", 0L, cubeBase))
        assertTrue(session.addKeyframe("cube", "A", 60_000L, cubeBase))
        assertTrue(session.addKeyframe("sphere", "A", 0L, sphereBase))
        assertTrue(session.addKeyframe("sphere", "A", 30_000L, sphereBase))

        val cubePath = BezierMotionPath(
            "cube-path", "Cube Path",
            listOf(
                BezierPathPoint(Vector3(0f, 0f, 0f), outgoingHandle = Vector3(3.33f, 0f, 0f)),
                BezierPathPoint(Vector3(10f, 0f, 0f), incomingHandle = Vector3(-3.33f, 0f, 0f))
            )
        )
        val spherePath = BezierMotionPath(
            "sphere-path", "Sphere Path",
            listOf(
                BezierPathPoint(Vector3(0f, 0f, 0f), outgoingHandle = Vector3(0f, 0f, -2f)),
                BezierPathPoint(Vector3(0f, 0f, -6f), incomingHandle = Vector3(0f, 0f, 2f))
            )
        )
        val cubeTrack = ShapeStatePathMotionTrack(
            "cube", "A", cubePath,
            PathMotionAttachment("cube", cubePath.id, groundContactOffset = 0.5f),
            PathMotionTimelineSettings(60_000L),
            followOrientation = false
        )
        val sphereTrack = ShapeStatePathMotionTrack(
            "sphere", "A", spherePath,
            PathMotionAttachment(
                "sphere", spherePath.id,
                groundContactOffset = 1f,
                rotationOffset = Vector3(0f, 25f, 0f)
            ),
            PathMotionTimelineSettings(30_000L),
            followOrientation = true
        )
        assertTrue(session.setPathMotionTrack(cubeTrack))
        assertTrue(session.setPathMotionTrack(sphereTrack))

        val activeStates = mapOf("cube" to "A", "sphere" to "A")
        val halfway = session.evaluateScene(
            GlobalAnimationClockSnapshot(15_000L, 60_000L, true)
        )
        assertEquals(2.5f, halfway.getValue("cube").position.x, 0.08f)
        assertEquals(0.5f, halfway.getValue("cube").position.y, 0.001f)
        assertEquals(40f, halfway.getValue("cube").rotation.y, 0.001f)
        assertEquals(0f, halfway.getValue("sphere").position.x, 0.001f)
        assertEquals(1f, halfway.getValue("sphere").position.y, 0.001f)
        assertEquals(-3f, halfway.getValue("sphere").position.z, 0.08f)
        assertEquals(25f, halfway.getValue("sphere").rotation.y, 0.01f)

        val later = session.evaluateScene(
            GlobalAnimationClockSnapshot(45_000L, 60_000L, true)
        )
        assertEquals(7.5f, later.getValue("cube").position.x, 0.08f)
        assertEquals(0.5f, later.getValue("cube").position.y, 0.001f)
        // The shorter Sphere State remains at its own path endpoint while Cube continues.
        assertEquals(0f, later.getValue("sphere").position.x, 0.001f)
        assertEquals(1f, later.getValue("sphere").position.y, 0.001f)
        assertEquals(-6f, later.getValue("sphere").position.z, 0.08f)
        assertEquals(25f, later.getValue("sphere").rotation.y, 0.01f)
        assertEquals(activeStates, session.activeStatesSnapshot())
    }

    @Test
    fun pathMotionCanOutlastItsOwnerStateOnTheSharedSceneClock() {
        val session = ShapeAnimationSession()
        val shortState = listOf(AnimationFrameSegment(1, 0L, 10_000L))
        assertTrue(session.createState("cube", "A", "State A", shortState))
        assertTrue(session.addKeyframe("cube", "A", 0L, Transform3D()))
        assertTrue(session.addKeyframe(
            "cube", "A", 10_000L, Transform3D(position = Vector3(100f, 0f, 0f))
        ))

        val path = BezierMotionPath(
            id = "long-path",
            name = "Long Path",
            points = listOf(
                BezierPathPoint(Vector3(), outgoingHandle = Vector3(3.33f, 0f, 0f)),
                BezierPathPoint(Vector3(10f, 0f, 0f), incomingHandle = Vector3(-3.33f, 0f, 0f))
            )
        )
        assertTrue(session.setPathMotionTrack(ShapeStatePathMotionTrack(
            shapeId = "cube",
            stateId = "A",
            path = path,
            attachment = PathMotionAttachment("cube", path.id),
            settings = PathMotionTimelineSettings(30_000L),
            followOrientation = false
        )))

        val evaluated = session.evaluateScene(
            GlobalAnimationClockSnapshot(15_000L, 30_000L, true)
        )
        // Transform State is held at its final pose, while the independent Path Motion
        // continues at 50% of its own 30-second duration.
        assertEquals(5f, evaluated.getValue("cube").position.x, 0.08f)
    }

    @Test
    fun removingShapeStateAlsoRemovesItsPathMotionTrack() {
        val engine = ShapeAnimationEngine()
        val oneMinute = listOf(AnimationFrameSegment(1, 0L, 60_000L))
        assertTrue(engine.ensureState("cube", "A", "State A", oneMinute))
        val path = BezierMotionPath(
            id = "path",
            name = "Path",
            points = listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3(1f, 0f, 0f)))
        )
        val track = ShapeStatePathMotionTrack(
            "cube", "A", path, PathMotionAttachment("cube", "path"),
            PathMotionTimelineSettings(60_000L)
        )
        assertTrue(engine.setPathMotionTrack(track))
        assertTrue(engine.removeState("cube", "A"))
        assertNull(engine.pathMotionTrack("cube", "A"))
    }


}
