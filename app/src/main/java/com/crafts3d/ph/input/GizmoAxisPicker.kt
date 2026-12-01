package com.crafts3d.ph.input

import android.opengl.Matrix
import com.crafts3d.ph.engine.Camera3D
import kotlin.math.hypot

enum class GizmoAxis { X, Y, Z }

data class AxisHit(
    val axis: GizmoAxis,
    val screenUnitX: Float,
    val screenUnitY: Float,
    val worldUnitsPerPixel: Float
)

/** Projects the three world axes into screen space for touch-friendly gizmo picking. */
object GizmoAxisPicker {
    fun hitTest(camera: Camera3D, centerX: Float, centerY: Float, centerZ: Float, x: Float, y: Float, width: Int, height: Int): AxisHit? {
        if (width <= 0 || height <= 0) return null
        val s = camera.snapshot()
        val yaw = Math.toRadians(s.yaw.toDouble())
        val pitch = Math.toRadians(s.pitch.toDouble())
        val horizontal = s.distance * kotlin.math.cos(pitch).toFloat()
        val eyeX = s.targetX + horizontal * kotlin.math.sin(yaw).toFloat()
        val eyeY = s.targetY + s.distance * kotlin.math.sin(pitch).toFloat()
        val eyeZ = s.targetZ + horizontal * kotlin.math.cos(yaw).toFloat()
        val view = FloatArray(16)
        val projection = FloatArray(16)
        val vp = FloatArray(16)
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, s.targetX, s.targetY, s.targetZ, 0f, 1f, 0f)
        Matrix.perspectiveM(projection, 0, 45f, width.toFloat() / height, 0.1f, 100f)
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)

        // Keep the gizmo close to a constant on-screen size as camera distance changes.
        val length = (s.distance * 0.432f).coerceIn(1.26f, 10.8f)
        val origin = project(vp, centerX, centerY, centerZ, width, height) ?: return null
        val candidates = listOf(
            GizmoAxis.X to floatArrayOf(1f, 0f, 0f),
            GizmoAxis.Y to floatArrayOf(0f, 1f, 0f),
            GizmoAxis.Z to floatArrayOf(0f, 0f, 1f)
        )
        var best: AxisHit? = null
        var bestDistance = 32f
        for ((axis, direction) in candidates) {
            val end = project(
                vp,
                centerX + direction[0] * length,
                centerY + direction[1] * length,
                centerZ + direction[2] * length,
                width, height
            ) ?: continue
            val dx = end.first - origin.first
            val dy = end.second - origin.second
            val projectedLength = hypot(dx, dy).coerceAtLeast(0.001f)
            val ux = dx / projectedLength
            val uy = dy / projectedLength
            val along = ((x - origin.first) * ux + (y - origin.second) * uy)
            if (along < 18f || along > projectedLength + 22f) continue
            val nearestX = origin.first + ux * along
            val nearestY = origin.second + uy * along
            val distance = hypot(x - nearestX, y - nearestY)
            if (distance < bestDistance) {
                bestDistance = distance
                best = AxisHit(axis, ux, uy, length / projectedLength)
            }
        }
        return best
    }

    private fun project(
        vp: FloatArray, x: Float, y: Float, z: Float, width: Int, height: Int
    ): Pair<Float, Float>? {
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, vp, 0, floatArrayOf(x, y, z, 1f), 0)
        if (clip[3] <= 0.0001f) return null
        val nx = clip[0] / clip[3]
        val ny = clip[1] / clip[3]
        return ((nx + 1f) * 0.5f * width) to ((1f - ny) * 0.5f * height)
    }
}
