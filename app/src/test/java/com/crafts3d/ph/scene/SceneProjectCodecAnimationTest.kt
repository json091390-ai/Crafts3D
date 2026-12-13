package com.crafts3d.ph.scene

import com.crafts3d.ph.animation.AnimationFrameRange
import com.crafts3d.ph.animation.AnimationProjectData
import com.crafts3d.ph.animation.AnimationStateSnapshot
import com.crafts3d.ph.animation.TransformAnimationTrack
import com.crafts3d.ph.animation.TransformKeyframe
import com.crafts3d.ph.animation.InterpolationMode
import com.crafts3d.ph.animation.InterpolationCurve
import com.crafts3d.ph.animation.InterpolationSettings
import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.BezierPathPoint
import com.crafts3d.ph.animation.PathMotionAttachment
import com.crafts3d.ph.animation.PathMotionProjectData
import com.crafts3d.ph.animation.AnimationFrameSegment
import com.crafts3d.ph.animation.ShapeAnimationStateSnapshot
import com.crafts3d.ph.animation.TimedTransformKeyframe
import com.crafts3d.ph.animation.ShapeAnimationProjectData
import com.crafts3d.ph.animation.ShapeAnimationSession
import com.crafts3d.ph.animation.PathMotionTimelineSettings
import com.crafts3d.ph.animation.FrameFpsSettings
import com.crafts3d.ph.animation.FrameFpsMode
import com.crafts3d.ph.animation.ShapeStatePathMotionTrack
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneProjectCodecAnimationTest {
    private fun sampleProject(): Triple<ProjectIdentity, SceneObject, AnimationProjectData> {
        val identity = ProjectIdentity.create("Animation Persistence")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val start = Transform3D(position = Vector3(0f, 0f, 0f))
        val end = Transform3D(
            position = Vector3(4f, 2f, -1f),
            rotation = Vector3(0f, 90f, 0f),
            scale = Vector3(2f, 2f, 2f)
        )
        val states = listOf(
            AnimationStateSnapshot(
                stateId = "A",
                frameRange = AnimationFrameRange(0, 24),
                tracks = listOf(
                    TransformAnimationTrack(
                        cube.id,
                        listOf(TransformKeyframe(0, start), TransformKeyframe(24, end))
                    )
                )
            ),
            AnimationStateSnapshot(
                stateId = "B",
                frameRange = AnimationFrameRange(10, 50),
                tracks = listOf(
                    TransformAnimationTrack(
                        cube.id,
                        listOf(TransformKeyframe(10, end))
                    )
                )
            )
        )
        return Triple(identity, cube, AnimationProjectData(states, "B", 18))
    }

    @Test
    fun roundTripsEveryStateRangeTrackKeyframeAndActivePlayhead() {
        val (identity, cube, animation) = sampleProject()
        val encoded = SceneProjectCodec.encode(identity, listOf(cube), animation = animation)
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(animation, decoded!!.animation)
        assertEquals(identity, decoded.identity)
        assertEquals(cube.id, decoded.objects.single().id)
        assertEquals(SceneProjectCodec.CURRENT_SCHEMA_VERSION, JSONObject(encoded).getInt("schemaVersion"))
    }


    @Test
    fun roundTripsIndependentShapeStatesAndFrameTiming() {
        val identity = ProjectIdentity.create("Shape Animation Persistence")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val sphere = SceneObject(name = "Sphere", type = SceneObjectType.SHAPE, projectId = identity.id)
        val framePair = listOf(
            AnimationFrameSegment(1, 0L, 30_000L),
            AnimationFrameSegment(2, 30_000L, 60_000L)
        )
        val cubeState = ShapeAnimationStateSnapshot(
            cube.id, "A", "State A", framePair,
            listOf(
                TimedTransformKeyframe(0L, Transform3D()),
                TimedTransformKeyframe(60_000L, Transform3D(position = Vector3(5f, 0f, 0f)))
            )
        )
        val sphereState = ShapeAnimationStateSnapshot(
            sphere.id, "A", "State A",
            listOf(
                AnimationFrameSegment(1, 0L, 20_000L),
                AnimationFrameSegment(2, 20_000L, 40_000L),
                AnimationFrameSegment(3, 40_000L, 60_000L)
            ),
            listOf(
                TimedTransformKeyframe(0L, Transform3D()),
                TimedTransformKeyframe(60_000L, Transform3D(position = Vector3(0f, 5f, 0f)))
            )
        )
        val shapeAnimation = ShapeAnimationProjectData(
            states = listOf(cubeState, sphereState),
            activeStateByShape = mapOf(cube.id to "A", sphere.id to "A"),
            globalFps = 60
        )

        val encoded = SceneProjectCodec.encode(
            identity, listOf(cube, sphere), shapeAnimation = shapeAnimation
        )
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(shapeAnimation, decoded!!.shapeAnimation)
        assertEquals(11, JSONObject(encoded).getInt("schemaVersion"))
    }

    @Test
    fun rejectsShapeAnimationStateOwnedByMissingSceneObject() {
        val identity = ProjectIdentity.create("Invalid Shape Animation")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val validState = ShapeAnimationStateSnapshot(
            cube.id, "A", "State A",
            listOf(AnimationFrameSegment(1, 0L, 1_000L))
        )
        val encoded = SceneProjectCodec.encode(
            identity, listOf(cube),
            shapeAnimation = ShapeAnimationProjectData(states = listOf(validState))
        )
        val malformed = JSONObject(encoded)
        malformed.getJSONObject("shapeAnimation")
            .getJSONArray("states")
            .getJSONObject(0)
            .put("shapeId", "missing-shape")

        assertNull(SceneProjectCodec.decode(malformed.toString()))
    }



    @Test
    fun rejectsFractionalManualFpsInShapeFramesAndPathMotion() {
        val identity = ProjectIdentity.create("Invalid Manual FPS")
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val state = ShapeAnimationStateSnapshot(
            shape.id, "A", "State A",
            listOf(AnimationFrameSegment(1, 0L, 1_000L))
        )
        val path = BezierMotionPath(
            id = "path-a", name = "Path A",
            points = listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3(1f, 0f, 0f)))
        )
        val track = ShapeStatePathMotionTrack(
            shape.id, "A", path,
            PathMotionAttachment(shape.id, path.id),
            PathMotionTimelineSettings(1_000L, FrameFpsSettings(FrameFpsMode.MANUAL, 60))
        )
        val encoded = SceneProjectCodec.encode(
            identity, listOf(shape),
            shapeAnimation = ShapeAnimationProjectData(
                states = listOf(state),
                pathMotionTracks = listOf(track)
            )
        )

        val malformedFrame = JSONObject(encoded)
        malformedFrame.getJSONObject("shapeAnimation")
            .getJSONArray("states").getJSONObject(0)
            .getJSONArray("frames").getJSONObject(0)
            .put("manualFps", 59.5)
            .put("fpsMode", "MANUAL")
        assertNull(SceneProjectCodec.decode(malformedFrame.toString()))

        val malformedPath = JSONObject(encoded)
        malformedPath.getJSONObject("shapeAnimation")
            .getJSONArray("pathMotionTracks").getJSONObject(0)
            .getJSONObject("settings")
            .put("manualFps", 59.5)
            .put("fpsMode", "MANUAL")
        assertNull(SceneProjectCodec.decode(malformedPath.toString()))
    }

    @Test
    fun rejectsShapeAnimationOwnedByNonShapeSceneObject() {
        val identity = ProjectIdentity.create("Invalid Shape Animation Owner")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val group = SceneObject(name = "Group", type = SceneObjectType.GROUP, projectId = identity.id)
        val state = ShapeAnimationStateSnapshot(
            cube.id, "A", "State A",
            listOf(AnimationFrameSegment(1, 0L, 1_000L))
        )
        val encoded = SceneProjectCodec.encode(
            identity, listOf(cube, group),
            shapeAnimation = ShapeAnimationProjectData(states = listOf(state))
        )
        val malformed = JSONObject(encoded)
        malformed.getJSONObject("shapeAnimation")
            .getJSONArray("states")
            .getJSONObject(0)
            .put("shapeId", group.id)

        assertNull(SceneProjectCodec.decode(malformed.toString()))
    }

    @Test
    fun roundTripsPathMotionAssignmentsForShapesAndCharacters() {
        val identity = ProjectIdentity.create("Generic Path Motion")
        val shape = SceneObject(name = "Shape", type = SceneObjectType.SHAPE, projectId = identity.id)
        val character = SceneObject(name = "Character", type = SceneObjectType.CHARACTER, projectId = identity.id)
        val shapePath = BezierMotionPath(
            id = "shape-path",
            name = "Shape Path",
            points = listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3(5f, 0f, 0f)))
        )
        val characterPath = BezierMotionPath(
            id = "character-path",
            name = "Character Path",
            points = listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3(0f, 0f, -5f)))
        )
        val pathMotion = PathMotionProjectData(
            paths = listOf(shapePath, characterPath),
            attachments = listOf(
                PathMotionAttachment(shape.id, shapePath.id),
                PathMotionAttachment(character.id, characterPath.id)
            )
        )
        val encoded = SceneProjectCodec.encode(identity, listOf(shape, character), pathMotion = pathMotion)
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(pathMotion, decoded!!.pathMotion)
    }

    @Test
    fun roundTripsIndependentShapeStatePathMotionTracksAndSettings() {
        val identity = ProjectIdentity.create("Shape State Path Motion")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val sphere = SceneObject(name = "Sphere", type = SceneObjectType.SHAPE, projectId = identity.id)
        val cubeState = ShapeAnimationStateSnapshot(cube.id, "A", "Cube State A", listOf(AnimationFrameSegment(1, 0L, 60_000L)))
        val sphereState = ShapeAnimationStateSnapshot(sphere.id, "A", "Sphere State A", listOf(AnimationFrameSegment(1, 0L, 30_000L)))
        fun track(shapeId: String, stateId: String, pathId: String, duration: Long, smoothness: Float) =
            ShapeStatePathMotionTrack(
                shapeId, stateId,
                BezierMotionPath(pathId, pathId, listOf(
                    BezierPathPoint(Vector3(), outgoingHandle = Vector3(1f, 0f, 0f)),
                    BezierPathPoint(Vector3(0f, 0f, -5f), incomingHandle = Vector3(-1f, 0f, 0f))
                )),
                PathMotionAttachment(shapeId, pathId, loop = true, groundContactOffset = 0.25f),
                PathMotionTimelineSettings(duration, FrameFpsSettings(FrameFpsMode.MANUAL, 30), smoothness),
                followOrientation = false
            )
        val cubeTrack = track(cube.id, "A", "cube-path", 60_000L, 0.8f)
        val sphereTrack = track(sphere.id, "A", "sphere-path", 30_000L, 1.2f)
        val payload = ShapeAnimationProjectData(
            states = listOf(cubeState, sphereState),
            activeStateByShape = mapOf(cube.id to "A", sphere.id to "A"),
            globalFps = 60,
            pathMotionTracks = listOf(cubeTrack, sphereTrack)
        )
        val encoded = SceneProjectCodec.encode(identity, listOf(cube, sphere), shapeAnimation = payload)
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(payload, decoded!!.shapeAnimation)
    }

    @Test
    fun legacyShapeAnimationWithoutPathMotionTracksLoadsWithEmptyTrackList() {
        val identity = ProjectIdentity.create("Legacy Shape Animation")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube)))
        root.getJSONObject("shapeAnimation").remove("pathMotionTracks")
        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        assertTrue(decoded!!.shapeAnimation.pathMotionTracks.isEmpty())
    }

    @Test
    fun rejectsPathMotionTrackWhoseStateDoesNotExist() {
        val identity = ProjectIdentity.create("Orphan Shape Path Track")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val state = ShapeAnimationStateSnapshot(cube.id, "A", "State A", listOf(AnimationFrameSegment(1, 0L, 1_000L)))
        val track = ShapeStatePathMotionTrack(
            cube.id, "A",
            BezierMotionPath("path", "Path", listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3(0f, 0f, -1f)))),
            PathMotionAttachment(cube.id, "path"),
            PathMotionTimelineSettings(1_000L)
        )
        val malformed = JSONObject(SceneProjectCodec.encode(
            identity, listOf(cube),
            shapeAnimation = ShapeAnimationProjectData(states = listOf(state), pathMotionTracks = listOf(track))
        ))
        malformed.getJSONObject("shapeAnimation")
            .getJSONArray("pathMotionTracks")
            .getJSONObject(0)
            .put("stateId", "missing-state")
        assertNull(SceneProjectCodec.decode(malformed.toString()))
    }

    @Test
    fun olderSceneProjectsWithoutAnimationDataStillLoad() {
        val (identity, cube, _) = sampleProject()
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube)))
        root.put("schemaVersion", 6)
        root.remove("animation")

        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        assertTrue(decoded!!.animation.states.isEmpty())
        assertNull(decoded.animation.activeStateId)
        assertNull(decoded.animation.activeFrame)
    }

    @Test
    fun rejectsKeyframesOutsideTheirStateFrameRange() {
        val (identity, cube, animation) = sampleProject()
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube), animation = animation))
        val states = root.getJSONObject("animation").getJSONArray("states")
        val keyframes = states.getJSONObject(0)
            .getJSONArray("tracks").getJSONObject(0).getJSONArray("keyframes")
        keyframes.getJSONObject(1).put("frame", 25)

        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test
    fun rejectsActiveFrameOutsideSelectedStateRange() {
        val (identity, cube, animation) = sampleProject()
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube), animation = animation))
        root.getJSONObject("animation").put("activeFrame", 51)

        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test
    fun rejectsDuplicateStateIds() {
        val (identity, cube, animation) = sampleProject()
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube), animation = animation))
        val states = root.getJSONObject("animation").getJSONArray("states")
        states.getJSONObject(1).put("stateId", "A")

        assertNull(SceneProjectCodec.decode(root.toString()))
    }
    @Test
    fun roundTripsCustomInterpolationSettingsAndDefaultsOldKeyframesToLinear() {
        val (identity, cube, animation) = sampleProject()
        val custom = InterpolationSettings(
            InterpolationMode.CUSTOM,
            InterpolationCurve(0.2f, 0.1f, 0.7f, 0.95f)
        )
        val changedStates = animation.states.mapIndexed { index, state ->
            if (index == 0) state.copy(
                tracks = state.tracks.map { track ->
                    track.copy(keyframes = track.keyframes.mapIndexed { keyIndex, keyframe ->
                        if (keyIndex == 0) keyframe.copy(interpolation = custom) else keyframe
                    })
                }
            ) else state
        }
        val source = animation.copy(states = changedStates)
        val encoded = SceneProjectCodec.encode(identity, listOf(cube), animation = source)
        val decoded = SceneProjectCodec.decode(encoded)!!

        assertEquals(custom, decoded.animation.states.first().tracks.first().keyframes.first().interpolation)
        assertEquals(InterpolationSettings(), decoded.animation.states.first().tracks.first().keyframes.last().interpolation)
    }


    @Test
    fun decodedProjectRestoresIndependentShapeStatesAndTheirPathMotionTracksIntoSession() {
        val identity = ProjectIdentity.create("Shape Animation Load Integration")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val sphere = SceneObject(name = "Sphere", type = SceneObjectType.SHAPE, projectId = identity.id)
        fun state(shapeId: String, stateId: String, duration: Long) =
            ShapeAnimationStateSnapshot(
                shapeId, stateId, "$shapeId State $stateId",
                listOf(AnimationFrameSegment(1, 0L, duration)),
                listOf(TimedTransformKeyframe(0L, Transform3D()))
            )
        fun track(shapeId: String, stateId: String, pathId: String, end: Vector3) =
            ShapeStatePathMotionTrack(
                shapeId, stateId,
                BezierMotionPath(pathId, pathId, listOf(
                    BezierPathPoint(Vector3(), outgoingHandle = Vector3(1f, 0f, 0f)),
                    BezierPathPoint(end, incomingHandle = Vector3(-1f, 0f, 0f))
                )),
                PathMotionAttachment(shapeId, pathId, reverse = shapeId == sphere.id),
                PathMotionTimelineSettings(30_000L, FrameFpsSettings(FrameFpsMode.MANUAL, 30), 1.25f),
                followOrientation = true
            )
        val cubeA = state(cube.id, "A", 60_000L)
        val cubeB = state(cube.id, "B", 45_000L)
        val sphereA = state(sphere.id, "A", 30_000L)
        val cubeTrack = track(cube.id, "B", "cube-path", Vector3(5f, 0f, 0f))
        val sphereTrack = track(sphere.id, "A", "sphere-path", Vector3(0f, 0f, -5f))
        val payload = ShapeAnimationProjectData(
            states = listOf(cubeA, cubeB, sphereA),
            activeStateByShape = mapOf(cube.id to "B", sphere.id to "A"),
            globalFps = 60,
            pathMotionTracks = listOf(cubeTrack, sphereTrack)
        )

        val encoded = SceneProjectCodec.encode(
            identity, listOf(cube, sphere), shapeAnimation = payload
        )
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)

        val restored = ShapeAnimationSession()
        assertTrue(restored.canRestore(decoded!!.shapeAnimation))
        assertTrue(restored.restore(decoded.shapeAnimation))
        assertEquals(mapOf(cube.id to "B", sphere.id to "A"), restored.activeStatesSnapshot())
        assertEquals(listOf("A", "B"), restored.run {
            selectShape(cube.id)
            statesForSelectedShape().map { it.stateId }
        })
        assertEquals(listOf("A"), restored.run {
            selectShape(sphere.id)
            statesForSelectedShape().map { it.stateId }
        })
        assertEquals(cubeTrack, restored.pathMotionTrack(cube.id, "B"))
        assertEquals(sphereTrack, restored.pathMotionTrack(sphere.id, "A"))
    }


    @Test
    fun globalFpsPersistsManualAndAutoModesAcrossProjectRoundTrip() {
        val (identity, cube, _) = sampleProject()

        val manual = SceneProjectCodec.decode(
            SceneProjectCodec.encode(
                identity, listOf(cube),
                shapeAnimation = ShapeAnimationProjectData(globalFps = 90)
            )
        )
        assertNotNull(manual)
        assertEquals(90, manual!!.shapeAnimation.globalFps)

        val automatic = SceneProjectCodec.decode(
            SceneProjectCodec.encode(
                identity, listOf(cube),
                shapeAnimation = ShapeAnimationProjectData(globalFps = null)
            )
        )
        assertNotNull(automatic)
        assertNull(automatic!!.shapeAnimation.globalFps)
    }


    @Test
    fun legacyShapeAnimationWithoutGlobalFpsDefaultsToSixty() {
        val identity = ProjectIdentity.create("Legacy Global FPS")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube)))
        root.put("schemaVersion", 10)
        root.getJSONObject("shapeAnimation").remove("globalFps")

        val decoded = SceneProjectCodec.decode(root.toString())

        assertNotNull(decoded)
        assertEquals(60, decoded!!.shapeAnimation.globalFps)
    }

    @Test
    fun legacySceneWithoutShapeAnimationLoadsWithDefaultAnimationData() {
        val identity = ProjectIdentity.create("Legacy Scene Without Shape Animation")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube)))
        root.put("schemaVersion", 6)
        root.remove("shapeAnimation")

        val decoded = SceneProjectCodec.decode(root.toString())

        assertNotNull(decoded)
        assertTrue(decoded!!.shapeAnimation.states.isEmpty())
        assertTrue(decoded.shapeAnimation.activeStateByShape.isEmpty())
        assertEquals(60, decoded.shapeAnimation.globalFps)
        assertTrue(decoded.shapeAnimation.pathMotionTracks.isEmpty())
    }


    @Test
    fun rejectsMalformedGlobalFpsValuesInsteadOfSilentlyCoercingThem() {
        val identity = ProjectIdentity.create("Invalid Global FPS")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val invalidValues = listOf<Any>(59.5, -1, 999, "60")

        invalidValues.forEach { invalidValue ->
            val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube)))
            root.getJSONObject("shapeAnimation").put("globalFps", invalidValue)
            assertNull("Expected invalid globalFps=$invalidValue to be rejected", SceneProjectCodec.decode(root.toString()))
        }
    }


    @Test
    fun rejectsFractionalFrameKeyframeAndPathTimelineIntegers() {
        val identity = ProjectIdentity.create("Invalid Fractional Timeline Integers")
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val state = ShapeAnimationStateSnapshot(
            shape.id, "A", "State A",
            listOf(AnimationFrameSegment(1, 0L, 1_000L)),
            listOf(TimedTransformKeyframe(0L, Transform3D()))
        )
        val path = BezierMotionPath(
            "path-a", "Path A",
            listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3(1f, 0f, 0f)))
        )
        val track = ShapeStatePathMotionTrack(
            shape.id, "A", path,
            PathMotionAttachment(shape.id, path.id),
            PathMotionTimelineSettings(1_000L)
        )
        val encoded = SceneProjectCodec.encode(
            identity, listOf(shape),
            shapeAnimation = ShapeAnimationProjectData(states = listOf(state), pathMotionTracks = listOf(track))
        )
        fun malformed(change: (JSONObject) -> Unit): String =
            JSONObject(encoded).also(change).toString()

        assertNull(SceneProjectCodec.decode(malformed { root ->
            root.getJSONObject("shapeAnimation").getJSONArray("states").getJSONObject(0)
                .getJSONArray("frames").getJSONObject(0).put("frameNumber", 1.5)
        }))
        assertNull(SceneProjectCodec.decode(malformed { root ->
            root.getJSONObject("shapeAnimation").getJSONArray("states").getJSONObject(0)
                .getJSONArray("frames").getJSONObject(0).put("startTimeMs", 0.5)
        }))
        assertNull(SceneProjectCodec.decode(malformed { root ->
            root.getJSONObject("shapeAnimation").getJSONArray("states").getJSONObject(0)
                .getJSONArray("frames").getJSONObject(0).put("endTimeMs", 1_000.5)
        }))
        assertNull(SceneProjectCodec.decode(malformed { root ->
            root.getJSONObject("shapeAnimation").getJSONArray("states").getJSONObject(0)
                .getJSONArray("keyframes").getJSONObject(0).put("timeMs", 0.5)
        }))
        assertNull(SceneProjectCodec.decode(malformed { root ->
            root.getJSONObject("shapeAnimation").getJSONArray("pathMotionTracks").getJSONObject(0)
                .getJSONObject("attachment").put("startFrame", 0.5)
        }))
        assertNull(SceneProjectCodec.decode(malformed { root ->
            root.getJSONObject("shapeAnimation").getJSONArray("pathMotionTracks").getJSONObject(0)
                .getJSONObject("attachment").put("endFrame", 1.5)
        }))
        assertNull(SceneProjectCodec.decode(malformed { root ->
            root.getJSONObject("shapeAnimation").getJSONArray("pathMotionTracks").getJSONObject(0)
                .getJSONObject("settings").put("durationMs", 1_000.5)
        }))
    }

}
