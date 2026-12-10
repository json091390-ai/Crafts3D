package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.tan

/**
 * Builds the six 90-degree view-projection matrices required by an omnidirectional
 * point-light shadow cubemap. Matrix arrays are column-major OpenGL matrices.
 */
object PointShadowMath {
    data class Settings(
        val position: Vector3,
        val nearPlane: Float = 0.05f,
        val farPlane: Float = 25f
    )

    private val directions = arrayOf(
        Vector3(1f, 0f, 0f), Vector3(-1f, 0f, 0f),
        Vector3(0f, 1f, 0f), Vector3(0f, -1f, 0f),
        Vector3(0f, 0f, 1f), Vector3(0f, 0f, -1f)
    )
    // Cubemap face orientation follows the OpenGL convention.
    private val upVectors = arrayOf(
        Vector3(0f, -1f, 0f), Vector3(0f, -1f, 0f),
        Vector3(0f, 0f, 1f), Vector3(0f, 0f, -1f),
        Vector3(0f, -1f, 0f), Vector3(0f, -1f, 0f)
    )

    fun viewProjections(settings: Settings): List<FloatArray>? {
        val p = settings.position
        if (listOf(p.x, p.y, p.z, settings.nearPlane, settings.farPlane).any { !it.isFinite() } ||
            settings.nearPlane <= 0f || settings.farPlane <= settings.nearPlane) return null
        val projection = perspective90(settings.nearPlane, settings.farPlane) ?: return null
        return directions.indices.map { index ->
            multiply(projection, lookAt(p, add(p, directions[index]), upVectors[index]))
        }.takeIf { matrices -> matrices.all { matrix -> matrix.size == 16 && matrix.all { value -> value.isFinite() } } }
    }

    private fun perspective90(near: Float, far: Float): FloatArray? {
        val f = 1f / tan(Math.toRadians(45.0)).toFloat()
        val range = far - near
        if (!f.isFinite() || !range.isFinite() || range <= 0f) return null
        return floatArrayOf(
            f, 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, -(far + near) / range, -1f,
            0f, 0f, -(2f * far * near) / range, 0f
        )
    }

    private fun lookAt(eye: Vector3, center: Vector3, upHint: Vector3): FloatArray {
        val forward = normalize(subtract(center, eye))!!
        val side = normalize(cross(forward, upHint))!!
        val up = cross(side, forward)
        return floatArrayOf(
            side.x, up.x, -forward.x, 0f,
            side.y, up.y, -forward.y, 0f,
            side.z, up.z, -forward.z, 0f,
            -dot(side, eye), -dot(up, eye), dot(forward, eye), 1f
        )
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
        val maximum = maxOf(abs(v.x), abs(v.y), abs(v.z))
        if (!maximum.isFinite() || maximum < 0.000001f) return null
        val x = v.x / maximum; val y = v.y / maximum; val z = v.z / maximum
        val length = kotlin.math.sqrt(x * x + y * y + z * z)
        if (!length.isFinite() || length <= 0f) return null
        return Vector3(x / length, y / length, z / length)
    }

    private fun add(a: Vector3, b: Vector3) = Vector3(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun subtract(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )
}
