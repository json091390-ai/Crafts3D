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
    val normals: FloatBuffer,
    val vertexCount: Int,
    /** Optional triangle-list UV coordinates, two floats per vertex. */
    val uvs: FloatBuffer? = null
)

object PrimitiveMeshFactory {
    /** Build a lit mesh from persisted editable triangle-list positions. */
    /**
     * Builds a triangle-list mesh with shared-position averaged normals.
     * Intended for dense procedural camera surfaces whose vertices are duplicated
     * between triangles but should shade as one continuous curved surface.
     */
    fun createFromSmoothPositions(values: List<Float>, uvs: List<Float>? = null): MeshData {
        require(values.size >= 9 && values.size % 9 == 0 && values.all { it.isFinite() })
        fun key(x: Float, y: Float, z: Float): Triple<Long, Long, Long> = Triple(
            (x * 100000f).toLong(), (y * 100000f).toLong(), (z * 100000f).toLong()
        )
        val accumulated = HashMap<Triple<Long, Long, Long>, FloatArray>()
        for (offset in values.indices step 9) {
            val ax = values[offset]; val ay = values[offset + 1]; val az = values[offset + 2]
            val bx = values[offset + 3]; val by = values[offset + 4]; val bz = values[offset + 5]
            val cx = values[offset + 6]; val cy = values[offset + 7]; val cz = values[offset + 8]
            val abx = bx - ax; val aby = by - ay; val abz = bz - az
            val acx = cx - ax; val acy = cy - ay; val acz = cz - az
            val nx = aby * acz - abz * acy
            val ny = abz * acx - abx * acz
            val nz = abx * acy - aby * acx
            for (vertex in 0..2) {
                val index = offset + vertex * 3
                val k = key(values[index], values[index + 1], values[index + 2])
                val normal = accumulated.getOrPut(k) { FloatArray(3) }
                normal[0] += nx
                normal[1] += ny
                normal[2] += nz
            }
        }
        val normals = FloatArray(values.size)
        for (index in values.indices step 3) {
            val normal = accumulated[key(values[index], values[index + 1], values[index + 2])]
                ?: floatArrayOf(0f, 1f, 0f)
            val length = kotlin.math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2])
            if (length > 0.000001f) {
                normals[index] = normal[0] / length
                normals[index + 1] = normal[1] / length
                normals[index + 2] = normal[2] / length
            } else {
                normals[index] = 0f
                normals[index + 1] = 1f
                normals[index + 2] = 0f
            }
        }
        val colors = FloatArray(values.size) { index ->
            when (index % 3) {
                0 -> 0.30f
                1 -> 0.62f
                else -> 0.90f
            }
        }
        val uvBuffer = validatedUvBuffer(uvs, values.size / 3)
        return MeshData(floatBuffer(values.toList()), floatBuffer(colors.toList()), floatBuffer(normals.toList()), values.size / 3, uvBuffer)
    }

    fun createFromPositions(
        primitive: PrimitiveMesh,
        values: List<Float>,
        sourceNormals: List<Float>? = null,
        uvs: List<Float>? = null
    ): MeshData {
        require(values.size >= 9 && values.size % 9 == 0 && values.all { it.isFinite() })
        val positions = values.toList()
        val colors = List(positions.size) { index ->
            when (index % 3) {
                0 -> 0.30f
                1 -> 0.62f
                else -> 0.90f
            }
        }
        val normals = sourceNormals?.takeIf { it.size == positions.size && it.all(Float::isFinite) }
            ?.let { normalizeNormals(it) } ?: buildNormals(primitive, positions)
        val uvBuffer = validatedUvBuffer(uvs, positions.size / 3)
        return MeshData(floatBuffer(positions), floatBuffer(colors), floatBuffer(normals), positions.size / 3, uvBuffer)
    }

    private fun validatedUvBuffer(uvs: List<Float>?, vertexCount: Int): FloatBuffer? {
        if (uvs == null) return null
        require(uvs.size == vertexCount * 2 && uvs.all(Float::isFinite)) {
            "Mesh UV data must contain two finite values per vertex"
        }
        return floatBuffer(uvs)
    }

    private fun normalizeNormals(values: List<Float>): List<Float> {
        require(values.size % 3 == 0)
        return values.chunked(3).flatMap { normal ->
            val length = kotlin.math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2])
            if (length > 0.000001f && length.isFinite()) {
                listOf(normal[0] / length, normal[1] / length, normal[2] / length)
            } else listOf(0f, 1f, 0f)
        }
    }

    /** Build indexed-topology triangles with area-weighted, shared vertex normals. */
    fun createFromTopology(topology: com.crafts3d.ph.scene.MeshTopology): MeshData {
        require(topology.isValid())
        val accumulated = Array(topology.vertices.size) { FloatArray(3) }

        // Triangulate each polygon as a fan and accumulate each triangle's
        // area-weighted normal only into the three vertices it actually uses.
        topology.faces.forEach { face ->
            val ids = face.vertices
            val origin = topology.vertices[ids[0]]
            for (index in 1 until ids.lastIndex) {
                val b = topology.vertices[ids[index]]
                val c = topology.vertices[ids[index + 1]]
                val abx = b.x - origin.x
                val aby = b.y - origin.y
                val abz = b.z - origin.z
                val acx = c.x - origin.x
                val acy = c.y - origin.y
                val acz = c.z - origin.z
                val nx = aby * acz - abz * acy
                val ny = abz * acx - abx * acz
                val nz = abx * acy - aby * acx
                listOf(ids[0], ids[index], ids[index + 1]).forEach { vertex ->
                    accumulated[vertex][0] += nx
                    accumulated[vertex][1] += ny
                    accumulated[vertex][2] += nz
                }
            }
        }

        val normals = accumulated.map { n ->
            val length = kotlin.math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (length > 0.000001f) {
                floatArrayOf(n[0] / length, n[1] / length, n[2] / length)
            } else {
                floatArrayOf(0f, 1f, 0f)
            }
        }
        val positions = ArrayList<Float>()
        val expandedNormals = ArrayList<Float>()
        topology.faces.forEach { face ->
            val ids = face.vertices
            for (index in 1 until ids.lastIndex) {
                listOf(ids[0], ids[index], ids[index + 1]).forEach { id ->
                    val p = topology.vertices[id]
                    positions.add(p.x); positions.add(p.y); positions.add(p.z)
                    val n = normals[id]
                    expandedNormals.add(n[0]); expandedNormals.add(n[1]); expandedNormals.add(n[2])
                }
            }
        }
        require(positions.isNotEmpty() && positions.size <= 900_000)
        val colors = FloatArray(positions.size) { index ->
            when (index % 3) { 0 -> 0.30f; 1 -> 0.62f; else -> 0.90f }
        }
        return MeshData(floatBuffer(positions), floatBuffer(colors.toList()), floatBuffer(expandedNormals), positions.size / 3)
    }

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
        val normals = buildNormals(primitive, positions)
        return MeshData(floatBuffer(positions), floatBuffer(colors), floatBuffer(normals), positions.size / 3)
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

    private fun buildNormals(primitive: PrimitiveMesh, positions: List<Float>): List<Float> {
        val result = ArrayList<Float>(positions.size)
        fun normalize(x: Float, y: Float, z: Float): FloatArray {
            val length = kotlin.math.sqrt(x * x + y * y + z * z).coerceAtLeast(0.000001f)
            return floatArrayOf(x / length, y / length, z / length)
        }
        var i = 0
        while (i < positions.size) {
            val x = positions[i]
            val y = positions[i + 1]
            val z = positions[i + 2]
            val n = when (primitive) {
                PrimitiveMesh.SPHERE -> normalize(x, y, z)
                PrimitiveMesh.PLANE -> floatArrayOf(0f, 1f, 0f)
                PrimitiveMesh.CYLINDER -> {
                    if (kotlin.math.abs(y) > 0.999f && kotlin.math.abs(x) < 0.0001f && kotlin.math.abs(z) < 0.0001f)
                        floatArrayOf(0f, if (y > 0f) 1f else -1f, 0f)
                    else if (kotlin.math.abs(y) > 0.999f && (i / 9) % 4 >= 2)
                        floatArrayOf(0f, if (y > 0f) 1f else -1f, 0f)
                    else normalize(x, 0f, z)
                }
                PrimitiveMesh.CONE -> {
                    if (y < -0.999f && kotlin.math.abs(x) < 0.0001f && kotlin.math.abs(z) < 0.0001f)
                        floatArrayOf(0f, -1f, 0f)
                    else if (y < -0.999f && (i / 9) % 2 == 1)
                        floatArrayOf(0f, -1f, 0f)
                    else normalize(x, 0.5f, z)
                }
                PrimitiveMesh.CUBE -> {
                    // Cube vertices are stored as non-indexed triangles (9 floats each).
                    // Use the current triangle's three vertices for every vertex normal.
                    // This avoids reading past the final triangle and keeps each face flat-shaded.
                    val triangleStart = (i / 9) * 9
                    val ax = positions[triangleStart + 3] - positions[triangleStart]
                    val ay = positions[triangleStart + 4] - positions[triangleStart + 1]
                    val az = positions[triangleStart + 5] - positions[triangleStart + 2]
                    val bx = positions[triangleStart + 6] - positions[triangleStart]
                    val by = positions[triangleStart + 7] - positions[triangleStart + 1]
                    val bz = positions[triangleStart + 8] - positions[triangleStart + 2]
                    normalize(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx)
                }
            }
            result.add(n[0]); result.add(n[1]); result.add(n[2])
            i += 3
        }
        return result
    }

    private fun floatBuffer(values: List<Float>): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply { put(values.toFloatArray()); position(0) }
}
