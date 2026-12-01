package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class MeshData(
    val positions: FloatBuffer,
    val colors: FloatBuffer,
    val vertexCount: Int
)

object PrimitiveMeshFactory {
    fun create(primitive: PrimitiveMesh): MeshData {
        val positions = ArrayList<Float>()
        val colors = ArrayList<Float>()
        when (primitive) {
            PrimitiveMesh.CUBE -> addCube(positions, colors)
            PrimitiveMesh.SPHERE -> addSphere(positions, colors)
            PrimitiveMesh.CYLINDER -> addCylinder(positions, colors)
            PrimitiveMesh.PLANE -> addPlane(positions, colors)
            PrimitiveMesh.CONE -> addCone(positions, colors)
        }
        return MeshData(floatBuffer(positions), floatBuffer(colors), positions.size / 3)
    }

    private fun addCube(p: MutableList<Float>, c: MutableList<Float>) {
        val faces = arrayOf(
            floatArrayOf(-1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,-1f,1f, 1f,1f,1f, -1f,1f,1f),
            floatArrayOf(1f,-1f,-1f, -1f,-1f,-1f, -1f,1f,-1f, 1f,-1f,-1f, -1f,1f,-1f, 1f,1f,-1f),
            floatArrayOf(-1f,-1f,-1f, -1f,-1f,1f, -1f,1f,1f, -1f,-1f,-1f, -1f,1f,1f, -1f,1f,-1f),
            floatArrayOf(1f,-1f,1f, 1f,-1f,-1f, 1f,1f,-1f, 1f,-1f,1f, 1f,1f,-1f, 1f,1f,1f),
            floatArrayOf(-1f,1f,1f, 1f,1f,1f, 1f,1f,-1f, -1f,1f,1f, 1f,1f,-1f, -1f,1f,-1f),
            floatArrayOf(-1f,-1f,-1f, 1f,-1f,-1f, 1f,-1f,1f, -1f,-1f,-1f, 1f,-1f,1f, -1f,-1f,1f)
        )
        faces.forEachIndexed { index, face ->
            val shade = 0.25f + index * 0.035f
            p.addAll(face.toList())
            repeat(6) { c.addAll(listOf(shade, 0.52f + index * 0.025f, 0.78f + index * 0.02f)) }
        }
    }

    private fun addSphere(p: MutableList<Float>, c: MutableList<Float>) {
        val rings = 48
        val segments = 72
        for (r in 0 until rings) {
            val lat0 = -PI / 2.0 + PI * r / rings
            val lat1 = -PI / 2.0 + PI * (r + 1) / rings
            for (s in 0 until segments) {
                val lon0 = 2.0 * PI * s / segments
                val lon1 = 2.0 * PI * (s + 1) / segments
                val a = spherePoint(lat0, lon0)
                val b = spherePoint(lat1, lon0)
                val d = spherePoint(lat0, lon1)
                val e = spherePoint(lat1, lon1)
                triangle(p, c, a, b, e, 0.30f, 0.62f, 0.92f)
                triangle(p, c, a, e, d, 0.30f, 0.62f, 0.92f)
            }
        }
    }

    private fun spherePoint(lat: Double, lon: Double) = floatArrayOf(
        cos(lat).toFloat() * cos(lon).toFloat(),
        sin(lat).toFloat(),
        cos(lat).toFloat() * sin(lon).toFloat()
    )

    private fun addCylinder(p: MutableList<Float>, c: MutableList<Float>) {
        val segments = 96
        for (i in 0 until segments) {
            val a = 2.0 * PI * i / segments
            val b = 2.0 * PI * (i + 1) / segments
            val ax = cos(a).toFloat(); val az = sin(a).toFloat()
            val bx = cos(b).toFloat(); val bz = sin(b).toFloat()
            triangle(p, c, floatArrayOf(ax,-1f,az), floatArrayOf(ax,1f,az), floatArrayOf(bx,1f,bz), 0.28f,0.60f,0.88f)
            triangle(p, c, floatArrayOf(ax,-1f,az), floatArrayOf(bx,1f,bz), floatArrayOf(bx,-1f,bz), 0.28f,0.60f,0.88f)
            triangle(p, c, floatArrayOf(0f,1f,0f), floatArrayOf(bx,1f,bz), floatArrayOf(ax,1f,az), 0.38f,0.70f,0.98f)
            triangle(p, c, floatArrayOf(0f,-1f,0f), floatArrayOf(ax,-1f,az), floatArrayOf(bx,-1f,bz), 0.18f,0.42f,0.70f)
        }
    }

    private fun addPlane(p: MutableList<Float>, c: MutableList<Float>) {
        // A single four-vertex triangle strip removes the duplicated diagonal edge.
        // Vertex order produces upward-facing triangles; Renderer3D disables culling
        // for this primitive so the reverse face remains visible during orbit.
        val vertices = arrayOf(
            floatArrayOf(-1f, 0f, -1f),
            floatArrayOf(-1f, 0f, 1f),
            floatArrayOf(1f, 0f, -1f),
            floatArrayOf(1f, 0f, 1f)
        )
        vertices.forEach { p.addAll(it.toList()) }
        repeat(4) { c.addAll(listOf(0.32f, 0.62f, 0.90f)) }
    }

    private fun addCone(p: MutableList<Float>, c: MutableList<Float>) {
        val segments = 32
        val tip = floatArrayOf(0f, 1f, 0f)
        for (i in 0 until segments) {
            val a = 2.0 * PI * i / segments
            val b = 2.0 * PI * (i + 1) / segments
            val pa = floatArrayOf(cos(a).toFloat(), -1f, sin(a).toFloat())
            val pb = floatArrayOf(cos(b).toFloat(), -1f, sin(b).toFloat())
            triangle(p, c, pa, tip, pb, 0.28f,0.60f,0.90f)
            triangle(p, c, floatArrayOf(0f,-1f,0f), pa, pb, 0.18f,0.42f,0.70f)
        }
    }

    private fun triangle(
        p: MutableList<Float>, c: MutableList<Float>,
        a: FloatArray, b: FloatArray, d: FloatArray,
        red: Float, green: Float, blue: Float
    ) {
        p.addAll(a.toList()); p.addAll(b.toList()); p.addAll(d.toList())
        repeat(3) { c.addAll(listOf(red, green, blue)) }
    }

    private fun floatBuffer(values: List<Float>): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply { put(values.toFloatArray()); position(0) }
}
