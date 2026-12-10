package com.crafts3d.ph.input

import android.opengl.Matrix
import com.crafts3d.ph.engine.Camera3D
import com.crafts3d.ph.scene.Vector3
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class GizmoAxis { X, Y, Z }
enum class GizmoHandleType { AXIS, ROTATION_RING, CENTER }

data class AxisHit(
    val axis: GizmoAxis?,
    val type: GizmoHandleType,
    val screenUnitX: Float,
    val screenUnitY: Float,
    val worldUnitsPerPixel: Float,
    val worldAxisX: Float = 0f,
    val worldAxisY: Float = 0f,
    val worldAxisZ: Float = 0f
)

/** Screen-space hit testing for XYZ shafts, rotation rings and the center handle. */
object GizmoAxisPicker {
    fun hitTest(
        camera: Camera3D, centerX: Float, centerY: Float, centerZ: Float,
        x: Float, y: Float, width: Int, height: Int, rotationMode: Boolean,
        scaleMode: Boolean = false,
        gizmoScaleOverride: Float? = null,
        objectRotation: Vector3 = Vector3(),
        globalAxis: Boolean = true,
        viewProjectionOverride: FloatArray? = null,
        preferredRotationAxis: GizmoAxis? = null
    ): AxisHit? {
        if (width <= 0 || height <= 0) return null
        val vp = viewProjectionOverride?.copyOf() ?: run {
            val s = camera.snapshot()
            val yaw = Math.toRadians(s.yaw.toDouble())
            val pitch = Math.toRadians(s.pitch.toDouble())
            val horizontal = s.distance * cos(pitch).toFloat()
            val eyeX = s.targetX + horizontal * kotlin.math.sin(yaw).toFloat()
            val eyeY = s.targetY + s.distance * sin(pitch).toFloat()
            val eyeZ = s.targetZ + horizontal * cos(yaw).toFloat()
            val view = FloatArray(16)
            val projection = FloatArray(16)
            val matrix = FloatArray(16)
            Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, s.targetX, s.targetY, s.targetZ, 0f, 1f, 0f)
            Matrix.perspectiveM(projection, 0, s.fieldOfView, width.toFloat() / height, 0.1f, 100f)
            Matrix.multiplyMM(matrix, 0, projection, 0, view, 0)
            matrix
        }

        val defaultDistance = camera.snapshot().distance
        val gizmoScale = gizmoScaleOverride ?: (defaultDistance * 0.24f).coerceIn(0.7f, 6f)
        val length = 1.8f * gizmoScale
        val origin = project(vp, centerX, centerY, centerZ, width, height) ?: return null

        // Center/free-transform handle has priority when the user taps its hub.
        val centerDistance = hypot(x - origin.first, y - origin.second)
        // In scale mode, axis grips must win over the center handle. At zoomed-out
        // distances the old 19px center hitbox swallowed the visible axis squares.
        val centerHandleHit = !rotationMode && !scaleMode && centerDistance <= 19f

        if (rotationMode) {
            val radius = 1.35f * gizmoScale
            val ringPlanes = listOf(
                GizmoAxis.X to { a: Double -> floatArrayOf(0f, (kotlin.math.sin(a) * radius).toFloat(), (kotlin.math.cos(a) * radius).toFloat()) },
                GizmoAxis.Y to { a: Double -> floatArrayOf((kotlin.math.cos(a) * radius).toFloat(), 0f, (kotlin.math.sin(a) * radius).toFloat()) },
                GizmoAxis.Z to { a: Double -> floatArrayOf((kotlin.math.cos(a) * radius).toFloat(), (kotlin.math.sin(a) * radius).toFloat(), 0f) }
            )
            var ringHit: AxisHit? = null
            var bestRingDistance = 17f
            for ((axis, pointAt) in ringPlanes) {
                if (preferredRotationAxis != null && axis != preferredRotationAxis) continue
                var previous = pointAt(0.0)
                val worldPrevious = if (globalAxis) previous else rotateLocal(previous, objectRotation)
                var previousScreen = project(vp, centerX + worldPrevious[0], centerY + worldPrevious[1], centerZ + worldPrevious[2], width, height)
                for (step in 1..64) {
                    val current = pointAt(step * 2.0 * Math.PI / 64.0)
                    val worldCurrent = if (globalAxis) current else rotateLocal(current, objectRotation)
                    val currentScreen = project(vp, centerX + worldCurrent[0], centerY + worldCurrent[1], centerZ + worldCurrent[2], width, height)
                    if (previousScreen != null && currentScreen != null) {
                        val dx = currentScreen.first - previousScreen.first
                        val dy = currentScreen.second - previousScreen.second
                        val segmentLength2 = dx * dx + dy * dy
                        val t = if (segmentLength2 > 0.001f)
                            (((x - previousScreen.first) * dx + (y - previousScreen.second) * dy) / segmentLength2).coerceIn(0f, 1f)
                        else 0f
                        val nearX = previousScreen.first + t * dx
                        val nearY = previousScreen.second + t * dy
                        val distance = hypot(x - nearX, y - nearY)
                        if (distance < bestRingDistance) {
                            bestRingDistance = distance
                            val segmentLength = hypot(dx, dy).coerceAtLeast(0.001f)
                            val localAxis = when (axis) {
                                GizmoAxis.X -> floatArrayOf(1f,0f,0f)
                                GizmoAxis.Y -> floatArrayOf(0f,1f,0f)
                                GizmoAxis.Z -> floatArrayOf(0f,0f,1f)
                            }
                            val worldAxis = if (globalAxis) localAxis else rotateLocal(localAxis, objectRotation)
                            ringHit = AxisHit(axis, GizmoHandleType.ROTATION_RING, dx / segmentLength, dy / segmentLength, 0f, worldAxis[0], worldAxis[1], worldAxis[2])
                        }
                    }
                    previous = current
                    previousScreen = currentScreen
                }
            }
            return ringHit
        }

        val candidates = listOf(
            GizmoAxis.X to floatArrayOf(1f, 0f, 0f),
            GizmoAxis.Y to floatArrayOf(0f, 1f, 0f),
            GizmoAxis.Z to floatArrayOf(0f, 0f, 1f)
        ).map { (axis, local) -> axis to if (globalAxis) local else rotateLocal(local, objectRotation) }
        var best: AxisHit? = null
        var bestDistance = 30f
        for ((axis, direction) in candidates) {
            val end = project(
                vp, centerX + direction[0] * length, centerY + direction[1] * length,
                centerZ + direction[2] * length, width, height
            ) ?: continue
            val dx = end.first - origin.first
            val dy = end.second - origin.second
            val projectedLength = hypot(dx, dy).coerceAtLeast(0.001f)
            val ux = dx / projectedLength
            val uy = dy / projectedLength
            // Square scale grips carry the projected axis direction so dragging follows
            // the visible X/Y/Z handle, regardless of camera angle.
            if (scaleMode) {
                val gripDistance = hypot(x - end.first, y - end.second)
                if (gripDistance <= 22f && (best == null || gripDistance < bestDistance)) {
                    bestDistance = gripDistance
                    best = AxisHit(axis, GizmoHandleType.AXIS, ux, uy, length / projectedLength, direction[0], direction[1], direction[2])
                    continue
                }
            }
            val along = (x - origin.first) * ux + (y - origin.second) * uy
            if (along < 18f || along > projectedLength + 22f) continue
            val distance = hypot(x - (origin.first + ux * along), y - (origin.second + uy * along))
            if (distance < bestDistance) {
                bestDistance = distance
                best = AxisHit(axis, GizmoHandleType.AXIS, ux, uy, length / projectedLength, direction[0], direction[1], direction[2])
            }
        }
        // Prefer an actual axis shaft over the overlapping center hit area. This is
        // especially important for the vertical Y handle, which begins at the hub.
        if (best != null) return best
        if (centerHandleHit || (scaleMode && centerDistance <= 10f)) {
            return AxisHit(null, GizmoHandleType.CENTER, 0f, 0f, 0f)
        }
        return null
    }

    private fun rotateLocal(v: FloatArray, rotation: Vector3): FloatArray {
        val rx = Math.toRadians(rotation.x.toDouble())
        val ry = Math.toRadians(rotation.y.toDouble())
        val rz = Math.toRadians(rotation.z.toDouble())
        val cz = cos(rz).toFloat(); val sz = sin(rz).toFloat()
        val x1 = v[0] * cz - v[1] * sz
        val y1 = v[0] * sz + v[1] * cz
        val cy = cos(ry).toFloat(); val sy = sin(ry).toFloat()
        val x2 = x1 * cy + v[2] * sy
        val z2 = -x1 * sy + v[2] * cy
        val cx = cos(rx).toFloat(); val sx = sin(rx).toFloat()
        return floatArrayOf(x2, y1 * cx - z2 * sx, y1 * sx + z2 * cx)
    }

    private fun project(vp: FloatArray, x: Float, y: Float, z: Float, width: Int, height: Int): Pair<Float, Float>? {
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, vp, 0, floatArrayOf(x, y, z, 1f), 0)
        if (clip[3] <= 0.0001f) return null
        return ((clip[0] / clip[3] + 1f) * 0.5f * width) to
            ((1f - clip[1] / clip[3]) * 0.5f * height)
    }
}
