package com.crafts3d.ph.scene

import com.crafts3d.ph.animation.AnimationChannel
import com.crafts3d.ph.animation.AnimationClip
import com.crafts3d.ph.animation.AnimationInterpolation
import com.crafts3d.ph.animation.AnimationKeyframe
import com.crafts3d.ph.animation.AnimationTrack
import com.crafts3d.ph.animation.AnimationState
import com.crafts3d.ph.animation.AnimationStateMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SceneProjectAnimationCodecTest {
    private fun scene(): SceneManager = SceneManager().apply {
        check(addObject(SceneObject(id = "cube-1", name = "Cube", type = SceneObjectType.SHAPE)))
    }

    private fun clip(): AnimationClip = AnimationClip(
        id = "clip-1",
        name = "Move Cube",
        framesPerSecond = 30,
        startFrame = 1,
        endFrame = 24,
        tracks = listOf(
            AnimationTrack(
                objectId = "cube-1",
                channel = AnimationChannel.POSITION,
                keyframes = listOf(
                    AnimationKeyframe(1, Vector3(0f, 0f, 0f)),
                    AnimationKeyframe(24, Vector3(23f, 2f, -1f), AnimationInterpolation.EASE_IN_OUT)
                )
            ),
            AnimationTrack(
                objectId = "cube-1",
                channel = AnimationChannel.ROTATION,
                keyframes = listOf(
                    AnimationKeyframe(1, Vector3(0f, 0f, 0f)),
                    AnimationKeyframe(24, Vector3(0f, 180f, 0f), AnimationInterpolation.EASE_OUT)
                )
            ),
            AnimationTrack(
                objectId = "cube-1",
                channel = AnimationChannel.SCALE,
                keyframes = listOf(
                    AnimationKeyframe(1, Vector3(1f, 1f, 1f)),
                    AnimationKeyframe(24, Vector3(2f, 2f, 2f), AnimationInterpolation.BOUNCE)
                )
            )
        )
    )

    @Test
    fun animationClipAndKeyframesRoundTripWithScene() {
        val scene = scene()
        val encoded = SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(clip())
        )
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(8, JSONObject(encoded).getInt("schemaVersion"))
        assertEquals(listOf(clip()), decoded!!.animationClips)
    }

    @Test
    fun animationStatesAndTheirPoseDataRoundTripInSchemaV8() {
        val scene = scene()
        val state = AnimationState(
            id = "state-a",
            name = "State A",
            mode = AnimationStateMode.INDEPENDENT,
            startFrame = 1,
            endFrame = 24,
            initialPose = mapOf("cube-1" to Transform3D(
                position = Vector3(1f, 2f, 3f),
                rotation = Vector3(4f, 5f, 6f),
                scale = Vector3(1f, 2f, 1f)
            )),
            tracks = listOf(AnimationTrack(
                objectId = "cube-1",
                channel = AnimationChannel.POSITION,
                keyframes = listOf(
                    AnimationKeyframe(1, Vector3(1f, 2f, 3f)),
                    AnimationKeyframe(24, Vector3(9f, 8f, 7f), AnimationInterpolation.EASE_OUT)
                )
            ))
        )
        val encoded = SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationStates = listOf(state)
        )
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(listOf(state), decoded!!.animationStates)
    }

    @Test
    fun legacyProjectWithoutAnimationStatesLoadsWithEmptyStateList() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects()))
        root.put("schemaVersion", 7)
        root.remove("animationStates")
        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        assertEquals(emptyList<AnimationState>(), decoded!!.animationStates)
    }

    @Test
    fun malformedAnimationStatesFieldIsRejected() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects()))
        root.put("animationStates", "not-an-array")
        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test
    fun legacyProjectWithoutAnimationClipsLoadsWithEmptyAnimationList() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects()))
        root.put("schemaVersion", 6)
        root.remove("animationClips")

        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        assertEquals(emptyList<AnimationClip>(), decoded!!.animationClips)
    }



    @Test
    fun activeAnimationClipIdRoundTripsWithMultipleClips() {
        val scene = scene()
        val first = clip()
        val second = clip().copy(id = "clip-2", name = "Rotate Cube")
        val encoded = SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(),
            animationClips = listOf(first, second),
            activeAnimationClipId = second.id
        )
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(listOf(first, second), decoded!!.animationClips)
        assertEquals(second.id, decoded.activeAnimationClipId)
    }

    @Test
    fun olderProjectWithoutActiveClipIdDefaultsToFirstClip() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(clip())
        ))
        root.remove("activeAnimationClipId")
        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        assertEquals("clip-1", decoded!!.activeAnimationClipId)
    }

    @Test
    fun invalidActiveAnimationClipIdIsRejected() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(clip())
        ))
        root.put("activeAnimationClipId", "missing-clip")
        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test
    fun malformedAnimationClipsFieldIsRejectedInsteadOfSilentlyDiscarded() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(clip())
        ))
        root.put("animationClips", "not-an-array")

        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test
    fun explicitNullAnimationClipsFieldIsRejectedInsteadOfSilentlyDiscarded() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(clip())
        ))
        root.put("animationClips", JSONObject.NULL)

        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test
    fun animationTrackReferencingMissingSceneObjectIsRejected() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(clip())
        ))
        root.getJSONArray("animationClips").getJSONObject(0)
            .getJSONArray("tracks").getJSONObject(0).put("objectId", "missing-object")

        assertNull(SceneProjectCodec.decode(root.toString()))
    }
    @Test
    fun keyframeOutsideClipRangeIsRejectedDuringDecode() {
        val scene = scene()
        val root = JSONObject(SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(clip())
        ))
        root.getJSONArray("animationClips").getJSONObject(0)
            .getJSONArray("tracks").getJSONObject(0)
            .getJSONArray("keyframes").getJSONObject(1).put("frame", 25)

        assertNull(SceneProjectCodec.decode(root.toString()))
    }


    @Test
    fun encodingRejectsAnimationTracksWithMissingTargetsOrOutOfRangeFrames() {
        val scene = scene()
        val missingTarget = clip().copy(
            tracks = listOf(clip().tracks.first().copy(objectId = "missing-object"))
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects(), animationClips = listOf(missingTarget))
        }

        val outOfRange = clip().copy(
            tracks = listOf(clip().tracks.first().copy(
                keyframes = listOf(AnimationKeyframe(25, Vector3(1f, 2f, 3f)))
            ))
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects(), animationClips = listOf(outOfRange))
        }
    }

    @Test
    fun duplicateAnimationClipIdsAreRejectedOnEncodeAndDecode() {
        val scene = scene()
        val first = clip()
        val second = first.copy(name = "Duplicate ID")
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneProjectCodec.encode(
                scene.projectIdentity(), scene.allObjects(), animationClips = listOf(first, second)
            )
        }

        val root = JSONObject(SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(first)
        ))
        root.getJSONArray("animationClips").put(root.getJSONArray("animationClips").getJSONObject(0))
        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test
    fun animationTrackTargetingGroupIsRejectedDuringDecode() {
        val scene = scene()
        val group = scene.addGroup("Rig")!!
        // Inject a structurally valid animation record that points to a non-animatable Group.
        val sourceRoot = JSONObject(SceneProjectCodec.encode(
            scene.projectIdentity(), scene.allObjects(), animationClips = listOf(clip())
        ))
        val injected = sourceRoot.getJSONArray("animationClips").getJSONObject(0)
        injected.getJSONArray("tracks").getJSONObject(0).put("objectId", group.id)
        sourceRoot.put("animationClips", org.json.JSONArray().put(injected))
        assertNull(SceneProjectCodec.decode(sourceRoot.toString()))
        assertEquals("Rig", scene.getObject(group.id)!!.name)
    }

}
