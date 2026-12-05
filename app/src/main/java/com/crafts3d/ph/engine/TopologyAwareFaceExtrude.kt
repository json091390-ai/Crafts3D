package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Face extrusion with a retained perimeter ring and a separately editable inset center face.
 * The center face is the only movable/scalable cap; the surrounding ring remains on the source
 * surface while four walls connect the inset loop to the raised center cap.
 */
object TopologyAwareFaceExtrude {
    data class Result(val positions: FloatArray, val topology: MeshTopology, val extrudedFace: FloatArray)

    private data class PointKey(val x: Int, val y: Int, val z: Int)
    private fun key(x: Float, y: Float, z: Float) = PointKey(
        kotlin.math.round(x * 100000f).toInt(),
        kotlin.math.round(y * 100000f).toInt(),
        kotlin.math.round(z * 100000f).toInt()
    )
    private fun key(values: FloatArray, index: Int) = key(values[index], values[index + 1], values[index + 2])
    private fun key(v: Vector3) = key(v.x, v.y, v.z)

    /**
     * Insets the selected convex quad to 82% of its original dimensions, then extrudes only that
     * center quad. The inset ratio is deliberately bounded so a degenerate/ambiguous ring fails
     * closed rather than producing overlapping topology.
     */
    fun extrude(
        source: FloatArray,
        topology: MeshTopology,
        selectedFace: FloatArray,
        distance: Float,
        insetScale: Float = DEFAULT_INSET_SCALE
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } || selectedFace.size != 12 ||
            selectedFace.any { !it.isFinite() } || !distance.isFinite() || distance <= 0f ||
            !insetScale.isFinite() || insetScale !in MIN_INSET_SCALE..MAX_INSET_SCALE
        ) return null

        val selectedKeys = (0 until 12 step 3).map { key(selectedFace, it) }
        if (selectedKeys.distinct().size != 4) return null
        val faceIndex = topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 && face.vertices.map { key(topology.vertices[it]) }.toSet() == selectedKeys.toSet()
        }
        if (faceIndex < 0) return null

        val face = topology.faces[faceIndex]
        val outer = face.vertices.map { topology.vertices[it] }
        val a = outer[0]
        val b = outer[1]
        val c = outer[2]
        val ux = b.x - a.x
        val uy = b.y - a.y
        val uz = b.z - a.z
        val vx = c.x - a.x
        val vy = c.y - a.y
        val vz = c.z - a.z
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (!length.isFinite() || length <= EPSILON) return null
        val normal = floatArrayOf(nx / length, ny / length, nz / length)

        // Verify that the selected render cap is exactly the two triangles of this quad.
        val selectedSet = selectedKeys.toSet()
        val capTriangles = mutableListOf<Int>()
        for (i in source.indices step 9) {
            val keys = listOf(key(source, i), key(source, i + 3), key(source, i + 6))
            if (keys.all { it in selectedSet }) capTriangles += i
        }
        if (capTriangles.size != 2) return null
        val covered = capTriangles.flatMap { i ->
            listOf(key(source, i), key(source, i + 3), key(source, i + 6))
        }.toSet()
        if (covered != selectedSet) return null

        val center = Vector3(
            outer.sumOf { it.x.toDouble() }.toFloat() / 4f,
            outer.sumOf { it.y.toDouble() }.toFloat() / 4f,
            outer.sumOf { it.z.toDouble() }.toFloat() / 4f
        )
        val inset = outer.map { point ->
            Vector3(
                center.x + (point.x - center.x) * insetScale,
                center.y + (point.y - center.y) * insetScale,
                center.z + (point.z - center.z) * insetScale
            )
        }
        if (inset.indices.any { i ->
                val p = inset[i]
                val q = inset[(i + 1) % 4]
                val dx = p.x - q.x
                val dy = p.y - q.y
                val dz = p.z - q.z
                dx * dx + dy * dy + dz * dz <= EPSILON * EPSILON
            }) return null

        val moved = inset.map { p ->
            Vector3(
                p.x + normal[0] * distance,
                p.y + normal[1] * distance,
                p.z + normal[2] * distance
            )
        }

        val firstInsetId = topology.vertices.size
        val firstCapId = firstInsetId + 4
        val vertices = topology.vertices + inset + moved
        val insetIds = (0..3).map { firstInsetId + it }
        val capIds = (0..3).map { firstCapId + it }

        val faces = topology.faces.toMutableList().also { it.removeAt(faceIndex) }
        // Four quads form the stationary surrounding ring.
        for (i in 0..3) {
            val next = (i + 1) % 4
            faces += MeshFace(listOf(face.vertices[i], face.vertices[next], insetIds[next], insetIds[i]))
        }
        // Four connecting walls belong only to the inset center face.
        for (i in 0..3) {
            val next = (i + 1) % 4
            faces += MeshFace(listOf(insetIds[i], insetIds[next], capIds[next], capIds[i]))
        }
        // The editable face at the end of the extrusion is the inset center cap.
        faces += MeshFace(capIds)

        val edgePairs = linkedSetOf<Pair<Int, Int>>()
        faces.forEach { polygon ->
            polygon.vertices.indices.forEach { i ->
                val x = polygon.vertices[i]
                val y = polygon.vertices[(i + 1) % polygon.vertices.size]
                edgePairs += if (x < y) x to y else y to x
            }
        }
        val edges = edgePairs.map { MeshEdge(it.first, it.second) }
        fun edgeExists(a: Int, b: Int) = edgePairs.any { it.first == minOf(a, b) && it.second == maxOf(a, b) }
        val cuts = topology.cutEdges.filter { edgeExists(it.a, it.b) }.toMutableList()
        fun addCut(a: Int, b: Int) {
            if (cuts.none { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) cuts += MeshEdge(a, b)
        }
        // Keep the original perimeter and make both inset and raised center loops visible.
        for (i in 0..3) {
            val next = (i + 1) % 4
            addCut(face.vertices[i], face.vertices[next])
            addCut(insetIds[i], insetIds[next])
            addCut(capIds[i], capIds[next])
        }
        val updated = MeshTopology(
            vertices = vertices,
            edges = edges,
            faces = faces,
            cutEdges = cuts,
            subdivisionEdges = topology.subdivisionEdges.filter { edgeExists(it.a, it.b) },
            subdivisionLevel = topology.subdivisionLevel
        )
        if (!updated.isValid() || !MeshTopologyIntegrity.inspect(updated).isValidClosedSurface) return null

        val mesh = runCatching { PrimitiveMeshFactory.createFromTopology(updated) }.getOrNull() ?: return null
        val buffer = mesh.positions.duplicate()
        val positions = FloatArray(buffer.remaining()).also { buffer.get(it) }
        if (positions.isEmpty() || positions.size % 9 != 0) return null
        val cap = FloatArray(12)
        moved.forEachIndexed { i, p ->
            cap[i * 3] = p.x
            cap[i * 3 + 1] = p.y
            cap[i * 3 + 2] = p.z
        }
        return Result(positions, updated, cap)
    }

    /**
     * Rebuild a preview from its immutable topology while moving only the four center-cap
     * vertices. The stationary outer ring and inset boundary remain unchanged.
     */
    fun moveExtrudedCap(
        topology: MeshTopology,
        originalCap: FloatArray,
        movedCap: FloatArray
    ): Result? {
        if (!topology.isValid() || originalCap.size != 12 || movedCap.size != 12 ||
            originalCap.any { !it.isFinite() } || movedCap.any { !it.isFinite() }
        ) return null

        fun pointKey(x: Float, y: Float, z: Float) = Triple(x.toBits(), y.toBits(), z.toBits())
        val originalKeys = (0..3).map { i ->
            pointKey(originalCap[i * 3], originalCap[i * 3 + 1], originalCap[i * 3 + 2])
        }
        val movedPoints = (0..3).map { i ->
            Vector3(movedCap[i * 3], movedCap[i * 3 + 1], movedCap[i * 3 + 2])
        }
        if (originalKeys.toSet().size != 4 || movedPoints.indices.any { i ->
                (i + 1..3).any { j ->
                    val p = movedPoints[i]
                    val q = movedPoints[j]
                    kotlin.math.abs(p.x - q.x) <= EPSILON &&
                        kotlin.math.abs(p.y - q.y) <= EPSILON &&
                        kotlin.math.abs(p.z - q.z) <= EPSILON
                }
            }
        ) return null

        val capIndex = topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 && face.vertices.map { id ->
                val p = topology.vertices[id]
                pointKey(p.x, p.y, p.z)
            }.toSet() == originalKeys.toSet()
        }
        if (capIndex < 0) return null

        val movedByOriginal = originalKeys.indices.associate { originalKeys[it] to movedPoints[it] }
        val vertices = topology.vertices.toMutableList()
        topology.faces[capIndex].vertices.forEach { id ->
            val p = vertices[id]
            vertices[id] = movedByOriginal[pointKey(p.x, p.y, p.z)] ?: return null
        }
        val updated = topology.copy(vertices = vertices)
        if (!updated.isValid() || !MeshTopologyIntegrity.inspect(updated).isValidClosedSurface) return null
        val mesh = runCatching { PrimitiveMeshFactory.createFromTopology(updated) }.getOrNull() ?: return null
        val buffer = mesh.positions.duplicate()
        val positions = FloatArray(buffer.remaining()).also { buffer.get(it) }
        if (positions.isEmpty() || positions.size % 9 != 0) return null
        return Result(positions, updated, movedCap.copyOf())
    }

    private const val DEFAULT_INSET_SCALE = 0.82f
    private const val MIN_INSET_SCALE = 0.25f
    private const val MAX_INSET_SCALE = 0.95f
    private const val EPSILON = 0.0001f
}
