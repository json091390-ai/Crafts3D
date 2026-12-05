package com.crafts3d.ph.scene

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Procedural, reusable movie-camera prop mesh.
 *
 * Geometry is generated as a triangle list in camera-local space. It is deliberately
 * separate from CameraPerspectiveState: this mesh is only the visible scene model;
 * the camera perspective remains the independent viewport/view controller.
 */
object MovieCameraMesh {
    private class Builder {
        val triangles = ArrayList<Float>(12_000)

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

        /** Adds a capped cylinder whose axis is X (0), Y (1), or Z (2). */
        fun cylinder(cx: Float, cy: Float, cz: Float, radius: Float, depth: Float, axis: Int, segments: Int = 20) {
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
                val centerNegative = point(0.0, -half).let {
                    when (axis) {
                        0 -> Vector3(cx - half, cy, cz)
                        1 -> Vector3(cx, cy - half, cz)
                        else -> Vector3(cx, cy, cz - half)
                    }
                }
                val centerPositive = when (axis) {
                    0 -> Vector3(cx + half, cy, cz)
                    1 -> Vector3(cx, cy + half, cz)
                    else -> Vector3(cx, cy, cz + half)
                }
                triangle(centerNegative, p1, p0, Vector3(-positive.x, -positive.y, -positive.z))
                triangle(centerPositive, p3, p2, positive)
            }
        }

        fun build(): List<Float> = triangles.toList()
    }

    /**
     * Returns a fresh triangle-list mesh for a classic twin-reel movie camera.
     * Lens points toward local -Z; camera body is centered at the origin.
     */
    fun create(): List<Float> {
        val mesh = Builder()
        // Main camera body and rear housing.
        mesh.box(0f, 0f, 0.08f, 1.55f, 0.92f, 0.78f)
        mesh.box(0f, -0.02f, 0.50f, 1.18f, 0.68f, 0.12f)
        // Lens barrel, stepped rings, and front glass bezel.
        mesh.cylinder(0f, 0f, -0.48f, 0.30f, 0.70f, 2)
        mesh.cylinder(0f, 0f, -0.86f, 0. thirtyf, 0.12f, 2)
        mesh.cylinder(0f, 0f, -0.94f, 0.20f, 0.08f, 2)
        mesh.cylinder(0f, 0f, -0.99f, 0.14f, 0.035f, 2)
        // Twin film reels on top with visible hubs and short supports.
        mesh.box(-0.43f, 0.55f, 0.12f, 0.16f, 0.20f, 0.16f)
        mesh.box(0.43f, 0.55f, 0.12f, 0.16f, 0.20f, 0.16f)
        mesh.cylinder(-0.43f, 0.78f, 0.12f, 0.32f, 0.16f, 1, 24)
        mesh.cylinder(0.43f, 0.78f, 0.12f, 0.32f, 0.16f, 1, 24)
        mesh.cylinder(-0.43f, 0.875f, 0.12f, 0.105f, 0.035f, 1, 20)
        mesh.cylinder(0.43f, 0.875f, 0.12f, 0.105f, 0.035f, 1, 20)
        // Viewfinder, side grip, and bottom mounting shoe.
        mesh.box(0.58f, 0.38f, 0.34f, 0.34f, 0.24f, 0.42f)
        mesh.box(0.82f, -0.02f, 0.12f, 0.20f, 0.58f, 0.46f)
        mesh.box(0f, -0.56f, 0.10f, 0.68f, 0.16f, 0.48f)
        mesh.box(0f, -0.68f, 0.10f, 0.34f, 0.10f, 0.30f)
        return mesh.build()
    }
}
