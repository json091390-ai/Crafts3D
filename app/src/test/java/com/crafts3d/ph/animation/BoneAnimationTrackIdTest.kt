package com.crafts3d.ph.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoneAnimationTrackIdTest {
    @Test fun encodesAndDecodesStableRigAndJointIds() {
        val encoded = BoneAnimationTrackId.encode("rig-123", "joint-456")!!
        assertEquals("rig-123" to "joint-456", BoneAnimationTrackId.decode(encoded))
    }

    @Test fun boneTrackUsesExistingAnimationEngineInterpolation() {
        val engine = AnimationEngine()
        val stateId = "walk"
        val trackId = BoneAnimationTrackId.encode("rig-a", "joint-b")!!
        assertTrue(engine.ensureState(stateId, AnimationFrameRange(0, 10)))
        assertTrue(engine.addKeyframe(
            stateId, trackId, 0,
            com.crafts3d.ph.scene.Transform3D(
                com.crafts3d.ph.scene.Vector3(0f, 0f, 0f),
                com.crafts3d.ph.scene.Vector3(0f, 0f, 0f),
                com.crafts3d.ph.scene.Vector3(1f, 1f, 1f)
            )
        ))
        assertTrue(engine.addKeyframe(
            stateId, trackId, 10,
            com.crafts3d.ph.scene.Transform3D(
                com.crafts3d.ph.scene.Vector3(10f, 0f, 0f),
                com.crafts3d.ph.scene.Vector3(0f, 0f, 90f),
                com.crafts3d.ph.scene.Vector3(1f, 1f, 1f)
            )
        ))

        val halfway = engine.evaluate(stateId, trackId, 5)!!
        assertEquals(5f, halfway.position.x, 0.0001f)
        // AnimationEngine solves the cubic-Bezier time curve numerically; allow its small solver tolerance.
        assertEquals(45f, halfway.rotation.z, 0.01f)
    }

    @Test fun rejectsMalformedOrUnrelatedTrackIds() {
        assertNull(BoneAnimationTrackId.encode("", "joint"))
        assertNull(BoneAnimationTrackId.encode("rig", "joint:extra"))
        assertNull(BoneAnimationTrackId.decode("scene-object-id"))
        assertNull(BoneAnimationTrackId.decode("__crafts3d_bone__:rig-only"))
    }
}
