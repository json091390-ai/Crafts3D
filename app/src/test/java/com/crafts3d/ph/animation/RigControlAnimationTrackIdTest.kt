package com.crafts3d.ph.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RigControlAnimationTrackIdTest {
    @Test
    fun encodesAndDecodesEachRigControlKind() {
        listOf("bone", "ik", "pole").forEach { kind ->
            val id = RigControlAnimationTrackId.encode("rig-id", kind, "control-id")!!
            assertEquals(Triple("rig-id", kind, "control-id"), RigControlAnimationTrackId.decode(id))
        }
    }

    @Test
    fun rejectsInvalidControlTrackIds() {
        assertNull(RigControlAnimationTrackId.decode("scene-object"))
        assertNull(RigControlAnimationTrackId.decode("__crafts3d_rig_control__:rig:unknown:control"))
        assertNull(RigControlAnimationTrackId.encode("rig", "unknown", "control"))
    }
}
