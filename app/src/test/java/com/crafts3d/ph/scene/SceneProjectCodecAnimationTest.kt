package com.crafts3d.ph.scene

import com.crafts3d.ph.animation.AnimationFrameRange
import com.crafts3d.ph.animation.AnimationProjectData
import com.crafts3d.ph.animation.AnimationStateSnapshot
import com.crafts3d.ph.animation.TransformAnimationTrack
import com.crafts3d.ph.animation.TransformKeyframe
import com.crafts3d.ph.animation.InterpolationMode
import com.crafts3d.ph.animation.InterpolationCurve
import com.crafts3d.ph.animation.InterpolationSettings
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
        assertEquals(8, JSONObject(encoded).getInt("schemaVersion"))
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

}
