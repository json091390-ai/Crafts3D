package com.crafts3d.ph.engine

import kotlin.math.cos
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
    private var targetX = 0f
    private var targetY = 0f
    private var targetZ = 0f

    @Synchronized
    fun snapshot() = CameraSnapshot(yaw, pitch, distance, targetX, targetY, targetZ)

    @Synchronized
    fun orbit(deltaX: Float, deltaY: Float) {
        yaw += deltaX * 0.45f
        pitch = (pitch - deltaY * 0.45f).coerceIn(-80f, 80f)
    }

    @Synchronized
    fun zoom(amount: Float) {
        distance = (distance + amount).coerceIn(2.5f, 24f)
    }

    @Synchronized
    fun pan(deltaX: Float, deltaY: Float) {
        val scale = distance * 0.0018f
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
        yaw = 35f
        pitch = 24f
        distance = 7f
        targetX = 0f
        targetY = 0f
        targetZ = 0f
    }
}
