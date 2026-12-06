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
    val targetZ: Float,
    val fieldOfView: Float = 45f
)

/**
 * Shared orbit mathematics for the Internal PerspectiveView and Added Camera FPV.
 * Pitch uses the same convention as Camera3D: positive pitch places the eye above
 * the focal point. Added Camera world rotation converts this to rotation.x = -pitch.
 */
data class CameraOrbitAngles(val yaw: Float, val pitch: Float)

data class CameraDepthRange(val near: Float, val far: Float)

/** Shared depth-buffer range policy for Internal PerspectiveView and Added Camera FPV. */
object CameraDepthRangeMath {
    fun calculate(distance: Float, sceneExtent: Float): CameraDepthRange {
        val safeDistance = if (distance.isFinite()) distance.coerceAtLeast(0.0001f) else 0.0001f
        val safeExtent = if (sceneExtent.isFinite()) sceneExtent.coerceAtLeast(0f) else 1f
        val near = maxOf(0.00001f, safeDistance * 0.0005f)
        val far = maxOf(near * 10_000f, safeDistance + safeExtent + 10f)
        return CameraDepthRange(near, far)
    }
}

object CameraOrbitMath {
    const val DEGREES_PER_PIXEL = 0.07f
    private const val PAN_SENSITIVITY = 0.00095f

    fun orbit(yaw: Float, pitch: Float, deltaX: Float, deltaY: Float): CameraOrbitAngles {
        if (!yaw.isFinite() || !pitch.isFinite() || !deltaX.isFinite() || !deltaY.isFinite()) {
            return CameraOrbitAngles(yaw, pitch)
        }
        return CameraOrbitAngles(
            yaw = yaw + deltaX * DEGREES_PER_PIXEL,
            pitch = (pitch - deltaY * DEGREES_PER_PIXEL).coerceIn(-80f, 80f)
        )
    }

    fun position(target: com.crafts3d.ph.scene.Vector3, yaw: Float, pitch: Float, distance: Float)
        : com.crafts3d.ph.scene.Vector3 {
        val safeDistance = distance.coerceAtLeast(0.0001f)
        val yawRadians = Math.toRadians(yaw.toDouble())
        val pitchRadians = Math.toRadians(pitch.toDouble())
        val horizontal = safeDistance * cos(pitchRadians).toFloat()
        return com.crafts3d.ph.scene.Vector3(
            target.x + sin(yawRadians).toFloat() * horizontal,
            target.y + sin(pitchRadians).toFloat() * safeDistance,
            target.z + cos(yawRadians).toFloat() * horizontal
        )
    }

    /** Same screen-to-world focal-point translation used by Camera3D.pan(). */
    fun panOffset(yaw: Float, pitch: Float, deltaX: Float, deltaY: Float, distance: Float)
        : com.crafts3d.ph.scene.Vector3 {
        val scale = distance.coerceAtLeast(0.0001f) * PAN_SENSITIVITY
        val yawRadians = Math.toRadians(yaw.toDouble())
        val pitchRadians = Math.toRadians(pitch.toDouble())
        val rightX = cos(yawRadians).toFloat()
        val rightZ = -sin(yawRadians).toFloat()
        val verticalX = sin(pitchRadians).toFloat() * sin(yawRadians).toFloat()
        val verticalZ = -sin(pitchRadians).toFloat() * cos(yawRadians).toFloat()
        return com.crafts3d.ph.scene.Vector3(
            (-deltaX * rightX + deltaY * verticalX) * scale,
            -deltaY * cos(pitchRadians).toFloat() * scale,
            (-deltaX * rightZ + deltaY * verticalZ) * scale
        )
    }

    fun distance(position: com.crafts3d.ph.scene.Vector3, target: com.crafts3d.ph.scene.Vector3): Float {
        val x = position.x - target.x
        val y = position.y - target.y
        val z = position.z - target.z
        return kotlin.math.sqrt(x * x + y * y + z * z).coerceAtLeast(0.0001f)
    }
}

class Camera3D {
    private var yaw = 35f
    private var pitch = 24f
    private var distance = 7f

    // The camera orbits this world-space focal point, not the camera's own position.
    // The current starter Cube is centered at the world origin.
    private var targetX = 0f
    private var targetY = 0f
    private var targetZ = 0f
    private var fieldOfView = 45f

    @Synchronized
    fun snapshot() = CameraSnapshot(yaw, pitch, distance, targetX, targetY, targetZ, fieldOfView)

    /** Restore a previously persisted camera view without changing scene objects. */
    @Synchronized
    fun restore(snapshot: CameraSnapshot) {
        if (!snapshot.yaw.isFinite() || !snapshot.pitch.isFinite() ||
            !snapshot.distance.isFinite() || !snapshot.targetX.isFinite() ||
            !snapshot.targetY.isFinite() || !snapshot.targetZ.isFinite() ||
            !snapshot.fieldOfView.isFinite()
        ) return
        yaw = snapshot.yaw
        pitch = snapshot.pitch.coerceIn(-89f, 89f)
        distance = snapshot.distance.coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        targetX = snapshot.targetX
        targetY = snapshot.targetY
        targetZ = snapshot.targetZ
        fieldOfView = snapshot.fieldOfView.coerceIn(10f, 120f)
    }

    @Synchronized
    fun orbit(deltaX: Float, deltaY: Float) {
        val next = CameraOrbitMath.orbit(yaw, pitch, deltaX, deltaY)
        yaw = next.yaw
        pitch = next.pitch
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

    /** One-finger horizontal camera travel in the current view's right direction. */
    @Synchronized
    fun moveHorizontal(deltaPixels: Float) {
        if (!deltaPixels.isFinite()) return
        val scale = distance * PAN_SENSITIVITY
        val yawRadians = Math.toRadians(yaw.toDouble())
        targetX += cos(yawRadians).toFloat() * deltaPixels * scale
        targetZ -= sin(yawRadians).toFloat() * deltaPixels * scale
    }

    /** One-finger vertical look adjustment; swipe upward looks upward. */
    @Synchronized
    fun tilt(deltaPixels: Float) {
        if (!deltaPixels.isFinite()) return
        pitch = (pitch + deltaPixels * ORBIT_DEGREES_PER_PIXEL).coerceIn(-80f, 80f)
    }

    /** Two-finger vertical pan translates the camera and focal point in world Y. */
    @Synchronized
    fun moveVertical(deltaPixels: Float) {
        if (!deltaPixels.isFinite()) return
        targetY -= deltaPixels * distance * PAN_SENSITIVITY
    }

    @Synchronized
    fun zoom(amount: Float) {
        if (!amount.isFinite()) return
        distance = (distance * exp(amount.toDouble()).toFloat()).coerceIn(MIN_DISTANCE, MAX_DISTANCE)
    }

    @Synchronized
    fun pan(deltaX: Float, deltaY: Float) {
        val offset = CameraOrbitMath.panOffset(yaw, pitch, deltaX, deltaY, distance)
        targetX += offset.x
        targetY += offset.y
        targetZ += offset.z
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
