package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Resolves a ray-hit point to its authoritative polygon face.
 *
 * Render meshes are triangulated, but editable faces remain quads. Resolving by
 * hit position avoids depending on triangle order or duplicated render vertices.
 */
object QuadFacePicker {
    private const val PLANE_EPSILON = 0.0002f
    private const val BARYCENTRIC_EPSILON = 0.0002f

    fun resolve(topology: MeshTopology, hit: Vector3): MeshFace? {
        if (!hit.x.isFinite() || !hit.y.isFinite() || !hit.z.isFinite()) return null
        for (face in topology.faces) {
            if (face.vertices.size != 4) continue
            val points = face.vertices.map { topology.vertices[it] }
            if (containsPoint(points, hit)) return face
        }
        return null
    }

    private fun containsPoint(points: List<Vector3>, hit: Vector3): Boolean {
        val a = points[0]
        val b = points[1]
        val c = points[2]
        val ab = subtract(b, a)
        val ac = subtract(c, a)
        val normal = cross(ab, ac)
        val normalLength = length(normal)
        if (normalLength <= 0.000001f) return false
        val scale = max(max(length(ab), length(ac)), 1f)
        val planeDistance = abs(dot(subtract(hit, a), normal)) / normalLength
        if (planeDistance > PLANE_EPSILON * scale) return false
        return insideTriangle(hit, a, b, c) || insideTriangle(hit, a, c, points[3])
    }

    private fun insideTriangle(p: Vector3, a: Vector3, b: Vector3, c: Vector3): Boolean {
        val v0 = subtract(c, a)
        val v1 = subtract(b, a)
        val v2 = subtract(p, a)
        val dot00 = dot(v0, v0)
        val dot01 = dot(v0, v1)
        val dot02 = dot(v0, v2)
        val dot11 = dot(v1, v1)
        val dot12 = dot(v1, v2)
        val denominator = dot00 * dot11 - dot01 * dot01
        if (abs(denominator) <= 0.0000001f) return false
        val u = (dot11 * dot02 - dot01 * dot12) / denominator
        val v = (dot00 * dot12 - dot01 * dot02) / denominator
        return u >= -BARYCENTRIC_EPSILON &&
            v >= -BARYCENTRIC_EPSILON &&
            u + v <= 1f + BARYCENTRIC_EPSILON
    }

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z

    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )

    private fun length(value: Vector3): Float =
        sqrt(value.x * value.x + value.y * value.y + value.z * value.z)
}
