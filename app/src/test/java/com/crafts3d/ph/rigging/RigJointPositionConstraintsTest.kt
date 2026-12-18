package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RigJointPositionConstraintsTest {
    @Test
    fun disabledConstraintsLeaveRequestedPositionUnchanged() {
        val constraints = RigJointPositionConstraints()
        val requested = Vector3(4f, -3f, 8f)
        assertEquals(requested, constraints.clamp(requested, Vector3()))
    }

    @Test
    fun enabledConstraintsClampEachAxisAndPreserveLockedCoordinates() {
        val constraints = RigJointPositionConstraints(
            enabled = true,
            minimum = Vector3(-2f, -1f, 0f),
            maximum = Vector3(2f, 1f, 4f),
            lockY = true
        )
        val result = constraints.clamp(Vector3(9f, 7f, -5f), Vector3(0.5f, -0.25f, 2f))
        assertEquals(Vector3(2f, -0.25f, 0f), result)
    }

    @Test
    fun invalidRangesAreRejected() {
        assertFalse(RigJointPositionConstraints(
            enabled = true,
            minimum = Vector3(2f, 0f, 0f),
            maximum = Vector3(1f, 1f, 1f)
        ).isValid())
        assertFalse(RigJointPositionConstraints(
            minimum = Vector3(Float.NaN, 0f, 0f)
        ).isValid())
        assertTrue(RigJointPositionConstraints().isValid())
    }
}
