package com.crafts3d.ph.engine

import android.opengl.Matrix
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs

/** Perspective view-projection math for one Spot Light shadow map. */
internal object SpotShadowMath {
    data class Settings(
        val position: Vector3,
        val direction: Vector3,
        val outerConeDegrees: Float,
        val nearPlane: Float,
        val farPlane: Float
    )

    fun viewProjection(settings: Settings): FloatArray? {
        val p = settings.position
        val d = settings.direction
        val values = listOf(p.x, p.y, p.z, d.x, d.y, d.z,
            settings.outerConeDegrees, settings.nearPlane, settings.farPlane)
        if (values.any { !it.isFinite() } ||
            settings.nearPlane <= 0f || settings.farPlane <= settings.nearPlane) return null
        val maxComponent = maxOf(abs(d.x), abs(d.y), abs(d.z))
        if (maxComponent < 0.000001f) return null
        val sx = d.x / maxComponent
        val sy = d.y / maxComponent
        val sz = d.z / maxComponent
        val length = kotlin.math.sqrt(sx * sx + sy * sy + sz * sz)
        if (!length.isFinite() || length <= 0f) return null
        val forward = floatArrayOf(sx / length, sy / length, sz / length)
        val up = if (abs(forward[1]) > 0.98f) floatArrayOf(0f, 0f, 1f)
            else floatArrayOf(0f, 1f, 0f)
        val fov = (settings.outerConeDegrees * 2f).coerceIn(2f, 178f)
        val projection = FloatArray(16)
        val view = FloatArray(16)
        val result = FloatArray(16)
        Matrix.perspectiveM(projection, 0, fov, 1f, settings.nearPlane, settings.farPlane)
        Matrix.setLookAtM(
            view, 0,
            p.x, p.y, p.z,
            p.x + forward[0], p.y + forward[1], p.z + forward[2],
            up[0], up[1], up[2]
        )
        Matrix.multiplyMM(result, 0, projection, 0, view, 0)
        return result.takeIf { it.all(Float::isFinite) }
    }
}
