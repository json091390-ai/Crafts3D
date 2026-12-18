package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3

/**
 * Optional per-axis world-space translation limits for a Bone.
 *
 * Axis locks preserve the previous coordinate. Enabled ranges clamp direct
 * Move Gizmo and Transform Inspector edits without changing the rig hierarchy.
 */
data class RigJointPositionConstraints(
    val enabled: Boolean = false,
    val minimum: Vector3 = Vector3(-1000000f, -1000000f, -1000000f),
    val maximum: Vector3 = Vector3(1000000f, 1000000f, 1000000f),
    val lockX: Boolean = false,
    val lockY: Boolean = false,
    val lockZ: Boolean = false
) {
    fun isValid(): Boolean =
        minimum.isFinite() && maximum.isFinite() &&
            minimum.x <= maximum.x &&
            minimum.y <= maximum.y &&
            minimum.z <= maximum.z

    fun clamp(requested: Vector3, previous: Vector3): Vector3 {
        if (!enabled) return requested
        return Vector3(
            if (lockX) previous.x else requested.x.coerceIn(minimum.x, maximum.x),
            if (lockY) previous.y else requested.y.coerceIn(minimum.y, maximum.y),
            if (lockZ) previous.z else requested.z.coerceIn(minimum.z, maximum.z)
        )
    }

    companion object {
        fun unrestricted() = RigJointPositionConstraints()
    }
}

private fun Vector3.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
