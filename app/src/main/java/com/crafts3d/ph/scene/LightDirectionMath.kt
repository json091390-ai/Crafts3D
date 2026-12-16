package com.crafts3d.ph.scene

import kotlin.math.cos
import kotlin.math.sin

/**
 * Converts a directional light's editor rotation into its world-space ray direction.
 *
 * The light's unrotated rays travel down local -Y. Rotation follows the editor's
 * established yaw-then-pitch order (Y, then X), matching the scene-camera convention.
 */
object LightDirectionMath {
    fun directionalRayDirection(rotation: Vector3): Vector3 {
        val pitch = Math.toRadians(rotation.x.toDouble())
        val yaw = Math.toRadians(rotation.y.toDouble())
        val sinPitch = sin(pitch).toFloat()
        val cosPitch = cos(pitch).toFloat()
        val sinYaw = sin(yaw).toFloat()
        val cosYaw = cos(yaw).toFloat()

        return Vector3(
            x = -sinYaw * sinPitch,
            y = -cosPitch,
            z = -cosYaw * sinPitch
        )
    }

    /**
     * Converts a spotlight's local -Z forward axis into world space.
     * Uses the editor's yaw-then-pitch rotation convention.
     */
    fun spotForwardDirection(rotation: Vector3): Vector3 {
        val pitch = Math.toRadians(rotation.x.toDouble())
        val yaw = Math.toRadians(rotation.y.toDouble())
        val cosPitch = cos(pitch).toFloat()
        return Vector3(
            x = -sin(yaw).toFloat() * cosPitch,
            y = sin(pitch).toFloat(),
            z = -cos(yaw).toFloat() * cosPitch
        )
    }
}
