package com.crafts3d.ph.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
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

        /**
         * High-density superellipsoid housing. Unlike a beveled box, its rounded
         * rectangular silhouette has continuously changing surface direction.
         */
        fun roundedBody(
            cx: Float, cy: Float, cz: Float,
            sx: Float, sy: Float, sz: Float,
            segments: Int = 64, rings: Int = 32, exponent: Float = 0.55f
        ) {
            fun signedPower(value: Float): Float =
                kotlin.math.sign(value) * abs(value).pow(exponent)
            fun point(latitude: Double, longitude: Double): Vector3 {
                val cl = cos(latitude).toFloat()
                val sl = sin(latitude).toFloat()
                val co = cos(longitude).toFloat()
                val so = sin(longitude).toFloat()
                return Vector3(
                    cx + sx * signedPower(cl) * signedPower(so),
                    cy + sy * signedPower(sl),
                    cz + sz * signedPower(cl) * signedPower(co)
                )
            }
            for (lat in 0 until rings) {
                val lat0 = -PI * 0.5 + PI * lat / rings
                val lat1 = -PI * 0.5 + PI * (lat + 1) / rings
                for (lon in 0 until segments) {
                    val lon0 = 2.0 * PI * lon / segments
                    val lon1 = 2.0 * PI * (lon + 1) / segments
                    val a = point(lat0, lon0)
                    val b = point(lat0, lon1)
                    val c = point(lat1, lon1)
                    val d = point(lat1, lon0)
                    val centerX = (a.x + b.x + c.x + d.x) * 0.25f - cx
                    val centerY = (a.y + b.y + c.y + d.y) * 0.25f - cy
                    val centerZ = (a.z + b.z + c.z + d.z) * 0.25f - cz
                    val normal = Vector3(
                        centerX / (sx * sx),
                        centerY / (sy * sy),
                        centerZ / (sz * sz)
                    )
                    triangle(a, b, c, normal)
                    triangle(a, c, d, normal)
                }
            }
        }

        /** Fine optical trim ring around the lens axis (local Z). */
        fun torusZ(
            cx: Float, cy: Float, cz: Float,
            majorRadius: Float, minorRadius: Float,
            segments: Int = 64, sides: Int = 10
        ) {
            fun point(u: Double, v: Double): Vector3 {
                val radial = majorRadius + minorRadius * cos(v).toFloat()
                return Vector3(
                    cx + radial * cos(u).toFloat(),
                    cy + radial * sin(u).toFloat(),
                    cz + minorRadius * sin(v).toFloat()
                )
            }
            for (i in 0 until segments) {
                val u0 = 2.0 * PI * i / segments
                val u1 = 2.0 * PI * (i + 1) / segments
                for (j in 0 until sides) {
                    val v0 = 2.0 * PI * j / sides
                    val v1 = 2.0 * PI * (j + 1) / sides
                    val a = point(u0, v0)
                    val b = point(u1, v0)
                    val c = point(u1, v1)
                    val d = point(u0, v1)
                    val midU = (u0 + u1) * 0.5
                    val midV = (v0 + v1) * 0.5
                    val normal = Vector3(
                        (cos(midV) * cos(midU)).toFloat(),
                        (cos(midV) * sin(midU)).toFloat(),
                        sin(midV).toFloat()
                    )
                    triangle(a, b, c, normal)
                    triangle(a, c, d, normal)
                }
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

        // Sculpted mirrorless housing: dense rounded surfaces replace the old cube-like body.
        mesh.roundedBody(0f, 0f, 0.075f, 0.79f, 0.47f, 0.39f, 72, 36, 0.48f)
        mesh.roundedBody(0f, 0.015f, -0.292f, 0.665f, 0.345f, 0.052f, 64, 28, 0.58f)
        // Raised rear LCD surround and soft-edged hand grip.
        mesh.roundedBody(-0.02f, -0.015f, 0.455f, 0.43f, 0.245f, 0.045f, 48, 24, 0.55f)
        mesh.roundedBody(0.73f, -0.025f, 0.12f, 0.145f, 0.35f, 0.29f, 48, 24, 0.48f)
        mesh.roundedBody(0.73f, -0.025f, -0.185f, 0.115f, 0.285f, 0.035f, 40, 20, 0.55f)

        // Centered mirrorless lens mount and stepped optical barrel.
        mesh.cylinder(0f, 0f, -0.365f, 0.355f, 0.14f, 2, 48)
        mesh.cylinder(0f, 0f, -0.53f, 0.315f, 0.28f, 2, 48)
        mesh.cylinder(0f, 0f, -0.705f, 0.292f, 0.105f, 2, 48)
        mesh.cylinder(0f, 0f, -0.805f, 0.265f, 0.095f, 2, 48)
        mesh.cylinder(0f, 0f, -0.87f, 0.225f, 0.055f, 2, 48)
        mesh.cylinder(0f, 0f, -0.906f, 0.175f, 0.025f, 2, 48)

        // Rounded viewfinder prism and raised hot-shoe rail.
        mesh.roundedBody(-0.02f, 0.57f, 0.10f, 0.26f, 0.11f, 0.21f, 48, 24, 0.55f)
        mesh.roundedBody(-0.02f, 0.705f, 0.10f, 0.16f, 0.027f, 0.125f, 40, 16, 0.55f)
        mesh.cylinder(0.53f, 0.505f, 0.16f, 0.105f, 0.10f, 1, 24)
        mesh.cylinder(0.68f, 0.485f, 0.18f, 0.075f, 0.08f, 1, 24)
        mesh.roundedBody(0.34f, 0.505f, 0.16f, 0.10f, 0.035f, 0.08f, 32, 16, 0.6f)

        // Subtle bottom plate and tripod socket housing.
        mesh.roundedBody(0f, -0.485f, 0.10f, 0.41f, 0.06f, 0.26f, 48, 20, 0.55f)
        mesh.cylinder(0f, -0.575f, 0.10f, 0.105f, 0.035f, 1, 24)

        return mesh.build()
    }
}
