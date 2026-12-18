package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3

/**
 * Per-joint Euler rotation limits in degrees. Axis locks preserve the joint's
 * current value on that axis while the other axes remain editable.
 */
data class RigJointConstraints(
    val enabled: Boolean = false,
    val minimumDegrees: Vector3 = Vector3(-180f, -180f, -180f),
    val maximumDegrees: Vector3 = Vector3(180f, 180f, 180f),
    val lockX: Boolean = false,
    val lockY: Boolean = false,
    val lockZ: Boolean = false
) {
    fun isValid(): Boolean =
        minimumDegrees.isFinite() && maximumDegrees.isFinite() &&
            minimumDegrees.x <= maximumDegrees.x &&
            minimumDegrees.y <= maximumDegrees.y &&
            minimumDegrees.z <= maximumDegrees.z

    fun clamp(requested: Vector3, previous: Vector3): Vector3 {
        if (!enabled) return requested
        return Vector3(
            if (lockX) previous.x else requested.x.coerceIn(minimumDegrees.x, maximumDegrees.x),
            if (lockY) previous.y else requested.y.coerceIn(minimumDegrees.y, maximumDegrees.y),
            if (lockZ) previous.z else requested.z.coerceIn(minimumDegrees.z, maximumDegrees.z)
        )
    }

    companion object {
        fun unrestricted() = RigJointConstraints()
        fun hingeZ(minimum: Float = -90f, maximum: Float = 90f) =
            RigJointConstraints(
                enabled = true,
                minimumDegrees = Vector3(0f, 0f, minimum),
                maximumDegrees = Vector3(0f, 0f, maximum),
                lockX = true,
                lockY = true
            )
        fun ballJoint(limit: Float = 90f) =
            RigJointConstraints(
                enabled = true,
                minimumDegrees = Vector3(-limit, -limit, -limit),
                maximumDegrees = Vector3(limit, limit, limit)
            )
    }
}

private fun Vector3.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
