package com.crafts3d.ph.engine

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin


data class CameraSnapshot(
    val yaw: Float,
    val pitch: Float,
    val distance: Float,
    val targetX: Float,
    val targetY: Float,
    val targetZ: Float
)

class Camera3D {
    private var yaw = 35f
    private var pitch = 24f
    private var distance = 7f

    // The camera orbits this world-space focal point, not the camera's own position.
    // The current starter Cube is centered at the world origin.
    private var targetX = 0f
    private var targetY = 0f
    private var targetZ = 0f

    @Synchronized
    fun snapshot() = CameraSnapshot(yaw, pitch, distance, targetX, targetY, targetZ)

    @Synchronized
    fun orbit(deltaX: Float, deltaY: Float) {
        yaw += deltaX * ORBIT_DEGREES_PER_PIXEL
        pitch = (pitch - deltaY * ORBIT_DEGREES_PER_PIXEL).coerceIn(-80f, 80f)
    }

    /**
     * Sets the world-space point that remains at the center of camera orbit and zoom.
     * Call with the selected object's world-space center when object selection is added.
     */
    @Synchronized
    fun setOrbitTarget(x: Float, y: Float, z: Float) {
        targetX = x
        targetY = y
        targetZ = z
    }

    @Synchronized
    fun zoom(amount: Float) {
        if (!amount.isFinite()) return
        distance = (distance * exp(amount.toDouble()).toFloat()).coerceIn(MIN_DISTANCE, MAX_DISTANCE)
    }

    @Synchronized
    fun pan(deltaX: Float, deltaY: Float) {
        val scale = distance * PAN_SENSITIVITY
        val yawRadians = Math.toRadians(yaw.toDouble())
        val pitchRadians = Math.toRadians(pitch.toDouble())
        val rightX = cos(yawRadians).toFloat()
        val rightZ = -sin(yawRadians).toFloat()
        val verticalX = sin(pitchRadians).toFloat() * sin(yawRadians).toFloat()
        val verticalZ = -sin(pitchRadians).toFloat() * cos(yawRadians).toFloat()
        targetX += (-deltaX * rightX + deltaY * verticalX) * scale
        targetZ += (-deltaX * rightZ + deltaY * verticalZ) * scale
        targetY -= deltaY * cos(pitchRadians).toFloat() * scale
    }

    @Synchronized
    fun reset() {
        // Reset the viewing angle and distance while keeping the current focal point.
        yaw = 35f
        pitch = 24f
        distance = 7f
    }

    private companion object {
        const val ORBIT_DEGREES_PER_PIXEL = 0.07f
        const val PAN_SENSITIVITY = 0.00095f
        const val MIN_DISTANCE = 0.0001f
        const val MAX_DISTANCE = 1_000_000f
    }
}
