package com.crafts3d.ph.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoneAnimationTrackIdTest {
    @Test fun encodesAndDecodesStableRigAndJointIds() {
        val encoded = BoneAnimationTrackId.encode("rig-123", "joint-456")!!
        assertEquals("rig-123" to "joint-456", BoneAnimationTrackId.decode(encoded))
    }

    @Test fun rejectsMalformedOrUnrelatedTrackIds() {
        assertNull(BoneAnimationTrackId.encode("", "joint"))
        assertNull(BoneAnimationTrackId.encode("rig", "joint:extra"))
        assertNull(BoneAnimationTrackId.decode("scene-object-id"))
        assertNull(BoneAnimationTrackId.decode("__crafts3d_bone__:rig-only"))
    }
}
