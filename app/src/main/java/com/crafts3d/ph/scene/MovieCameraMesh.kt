package com.crafts3d.ph.scene

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Procedural C3D mirrorless camera prop.
 *
 * The mesh is a single selectable camera object. Its optical axis points toward
 * local -Z, matching the independent Camera FPV view convention.
 */
object MovieCameraMesh {
    private class Builder {
        val triangles = ArrayList<Float>(18_000)

        fun triangle(a: Vector3, b: Vector3, c: Vector3, expectedNormal: Vector3) {
            val ab = Vector3(b.x - a.x, b.y - a.y, b.z - a.z)
            val ac = Vector3(c.x - a.x, c.y - a.y, c.z - a.z)
            val normal = Vector3(
                ab.y * ac.z - ab.z * ac.y,
                ab.z * ac.x - ab.x * ac.z,
                ab.x * ac.y - ab.y * ac.x
            )
            val dot = normal.x * expectedNormal.x + normal.y * expectedNormal.y + normal.z * expectedNormal.z
            val second = if (dot >= 0f) b else c
            val third = if (dot >= 0f) c else b
            triangles.add(a.x); triangles.add(a.y); triangles.add(a.z)
            triangles.add(second.x); triangles.add(second.y); triangles.add(second.z)
            triangles.add(third.x); triangles.add(third.y); triangles.add(third.z)
        }

        fun quad(a: Vector3, b: Vector3, c: Vector3, d: Vector3, normal: Vector3) {
            triangle(a, b, c, normal)
            triangle(a, c, d, normal)
        }

        fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
            val x0 = cx - sx / 2f; val x1 = cx + sx / 2f
            val y0 = cy - sy / 2f; val y1 = cy + sy / 2f
            val z0 = cz - sz / 2f; val z1 = cz + sz / 2f
            quad(Vector3(x0,y0,z1), Vector3(x1,y0,z1), Vector3(x1,y1,z1), Vector3(x0,y1,z1), Vector3(0f,0f,1f))
            quad(Vector3(x1,y0,z0), Vector3(x0,y0,z0), Vector3(x0,y1,z0), Vector3(x1,y1,z0), Vector3(0f,0f,-1f))
            quad(Vector3(x0,y1,z1), Vector3(x1,y1,z1), Vector3(x1,y1,z0), Vector3(x0,y1,z0), Vector3(0f,1f,0f))
            quad(Vector3(x0,y0,z0), Vector3(x1,y0,z0), Vector3(x1,y0,z1), Vector3(x0,y0,z1), Vector3(0f,-1f,0f))
            quad(Vector3(x1,y0,z1), Vector3(x1,y0,z0), Vector3(x1,y1,z0), Vector3(x1,y1,z1), Vector3(1f,0f,0f))
            quad(Vector3(x0,y0,z0), Vector3(x0,y0,z1), Vector3(x0,y1,z1), Vector3(x0,y1,z0), Vector3(-1f,0f,0f))
        }

        /** Rectangular camera housing with clipped corners instead of sharp cube edges. */
        fun beveledBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, bevel: Float) {
            val x0 = cx - sx / 2f; val x1 = cx + sx / 2f
            val y0 = cy - sy / 2f; val y1 = cy + sy / 2f
            val z0 = cz - sz / 2f; val z1 = cz + sz / 2f
            val b = bevel.coerceAtMost(minOf(sx, sy) * 0.22f)
            val outline = listOf(
                (x0 + b) to y0, (x1 - b) to y0,
                x1 to (y0 + b), x1 to (y1 - b),
                (x1 - b) to y1, (x0 + b) to y1,
                x0 to (y1 - b), x0 to (y0 + b)
            )
            val front = outline.map { Vector3(it.first, it.second, z0) }
            val back = outline.map { Vector3(it.first, it.second, z1) }
            val frontCenter = Vector3(cx, cy, z0)
            val backCenter = Vector3(cx, cy, z1)
            for (i in outline.indices) {
                val next = (i + 1) % outline.size
                triangle(frontCenter, front[next], front[i], Vector3(0f, 0f, -1f))
                triangle(backCenter, back[i], back[next], Vector3(0f, 0f, 1f))
                val dx = outline[next].first - outline[i].first
                val dy = outline[next].second - outline[i].second
                quad(front[i], front[next], back[next], back[i], Vector3(dy, -dx, 0f))
            }
        }

        /** Capped cylinder with its axis along X (0), Y (1), or Z (2). */
        fun cylinder(cx: Float, cy: Float, cz: Float, radius: Float, depth: Float, axis: Int, segments: Int = 32) {
            val half = depth / 2f
            fun point(angle: Double, axial: Float): Vector3 {
                val u = (radius * cos(angle)).toFloat()
                val v = (radius * sin(angle)).toFloat()
                return when (axis) {
                    0 -> Vector3(cx + axial, cy + u, cz + v)
                    1 -> Vector3(cx + u, cy + axial, cz + v)
                    else -> Vector3(cx + u, cy + v, cz + axial)
                }
            }
            val positive = when (axis) {
                0 -> Vector3(1f,0f,0f)
                1 -> Vector3(0f,1f,0f)
                else -> Vector3(0f,0f,1f)
            }
            for (i in 0 until segments) {
                val a0 = 2.0 * PI * i / segments
                val a1 = 2.0 * PI * (i + 1) / segments
                val p0 = point(a0, -half); val p1 = point(a1, -half)
                val p2 = point(a1, half); val p3 = point(a0, half)
                val mid = (a0 + a1) * 0.5
                val radial = when (axis) {
                    0 -> Vector3(0f, cos(mid).toFloat(), sin(mid).toFloat())
                    1 -> Vector3(cos(mid).toFloat(), 0f, sin(mid).toFloat())
                    else -> Vector3(cos(mid).toFloat(), sin(mid).toFloat(), 0f)
                }
                quad(p0, p1, p2, p3, radial)
                val negativeCenter = when (axis) {
                    0 -> Vector3(cx - half, cy, cz)
                    1 -> Vector3(cx, cy - half, cz)
                    else -> Vector3(cx, cy, cz - half)
                }
                val positiveCenter = when (axis) {
                    0 -> Vector3(cx + half, cy, cz)
                    1 -> Vector3(cx, cy + half, cz)
                    else -> Vector3(cx, cy, cz + half)
                }
                triangle(negativeCenter, p1, p0, Vector3(-positive.x, -positive.y, -positive.z))
                triangle(positiveCenter, p3, p2, positive)
            }
        }

        fun build(): List<Float> = triangles.toList()
    }

    /** Returns a fresh mirrorless camera body/lens mesh; the lens points local -Z. */
    fun create(): List<Float> {
        val mesh = Builder()

        // Compact camera body with a shallow front fascia and rear LCD housing.
        mesh.beveledBox(0f, 0f, 0.075f, 1.58f, 0.94f, 0.78f, 0.095f)
        mesh.beveledBox(0f, 0.015f, -0.265f, 1.34f, 0.70f, 0.10f, 0.055f)
        mesh.box(-0.02f, -0.015f, 0.535f, 0.82f, 0.48f, 0.045f)

        // Raised right-hand grip with a sculpted-looking stepped front panel.
        mesh.beveledBox(0.78f, -0.025f, 0.12f, 0.23f, 0.70f, 0.58f, 0.065f)
        mesh.box(0.78f, -0.025f, -0.19f, 0.19f, 0.57f, 0.055f)

        // Centered mirrorless lens mount and stepped optical barrel.
        mesh.cylinder(0f, 0f, -0.365f, 0.355f, 0.14f, 2, 48)
        mesh.cylinder(0f, 0f, -0.53f, 0.315f, 0.28f, 2, 48)
        mesh.cylinder(0f, 0f, -0.705f, 0.292f, 0.105f, 2, 48)
        mesh.cylinder(0f, 0f, -0.805f, 0.265f, 0.095f, 2, 48)
        mesh.cylinder(0f, 0f, -0.87f, 0.225f, 0.055f, 2, 48)
        mesh.cylinder(0f, 0f, -0.906f, 0.175f, 0.025f, 2, 48)

        // Top viewfinder prism, hot shoe, shutter and control dial.
        mesh.box(-0.02f, 0.57f, 0.10f, 0.52f, 0.22f, 0.42f)
        mesh.box(-0.02f, 0.705f, 0.10f, 0.32f, 0.055f, 0.25f)
        mesh.cylinder(0.53f, 0.505f, 0.16f, 0.105f, 0.10f, 1, 24)
        mesh.cylinder(0.68f, 0.485f, 0.18f, 0.075f, 0.08f, 1, 24)
        mesh.box(0.34f, 0.505f, 0.16f, 0.20f, 0.07f, 0.16f)

        // Subtle bottom plate and tripod socket housing.
        mesh.box(0f, -0.505f, 0.10f, 0.82f, 0.12f, 0.52f)
        mesh.cylinder(0f, -0.575f, 0.10f, 0.105f, 0.035f, 1, 24)

        return mesh.build()
    }
}
