package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Builds a directional-light view-projection matrix for a shadow depth pass.
 * Matrices are column-major and compatible with OpenGL ES uniform mat4 uploads.
 *
 * The direction is the direction light rays travel (not the direction toward the light).
 * The caller supplies a world-space center and a conservative half-extent covering
 * the casters and receivers that should appear in the shadow map.
 */
object DirectionalShadowMath {
    data class Settings(
        val center: Vector3,
        val direction: Vector3,
        val halfExtent: Float = 20f,
        val depthDistance: Float = 60f
    )

    fun viewProjection(settings: Settings): FloatArray? {
        val values = listOf(
            settings.center.x, settings.center.y, settings.center.z,
            settings.direction.x, settings.direction.y, settings.direction.z,
            settings.halfExtent, settings.depthDistance
        )
        if (values.any { !it.isFinite() } ||
            settings.halfExtent <= 0f || settings.depthDistance <= 0.1f) return null

        val forward = normalize(settings.direction) ?: return null
        val upHint = if (abs(dot(forward, Vector3(0f, 1f, 0f))) > 0.98f) {
            Vector3(0f, 0f, 1f)
        } else {
            Vector3(0f, 1f, 0f)
        }
        val side = normalize(cross(forward, upHint)) ?: return null
        val up = cross(side, forward)
        val eye = subtract(settings.center, scale(forward, settings.depthDistance))

        val view = floatArrayOf(
            side.x, up.x, -forward.x, 0f,
            side.y, up.y, -forward.y, 0f,
            side.z, up.z, -forward.z, 0f,
            -dot(side, eye), -dot(up, eye), dot(forward, eye), 1f
        )
        val e = settings.halfExtent
        val n = 0.1f
        val f = settings.depthDistance * 2f
        val projection = floatArrayOf(
            1f / e, 0f, 0f, 0f,
            0f, 1f / e, 0f, 0f,
            0f, 0f, -2f / (f - n), 0f,
            0f, 0f, -(f + n) / (f - n), 1f
        )
        return multiply(projection, view).takeIf { matrix -> matrix.all { it.isFinite() } }
    }

    private fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (column in 0..3) for (row in 0..3) {
            var value = 0f
            for (k in 0..3) value += a[k * 4 + row] * b[column * 4 + k]
            out[column * 4 + row] = value
        }
        return out
    }

    private fun normalize(v: Vector3): Vector3? {
        // Scale before measuring length so large finite vectors do not overflow
        // and very small vectors do not underflow during the squared-length sum.
        val maxComponent = maxOf(abs(v.x), abs(v.y), abs(v.z))
        if (!maxComponent.isFinite() || maxComponent < 0.000001f) return null
        val sx = v.x / maxComponent
        val sy = v.y / maxComponent
        val sz = v.z / maxComponent
        val scaledLength = sqrt(sx * sx + sy * sy + sz * sz)
        if (!scaledLength.isFinite() || scaledLength <= 0f) return null
        return Vector3(sx / scaledLength, sy / scaledLength, sz / scaledLength)
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )
    private fun scale(v: Vector3, s: Float) = Vector3(v.x * s, v.y * s, v.z * s)
    private fun subtract(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)
}
