package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Subdivision-aware whole-object Taubin smoothing.
 *
 * One Smooth action runs a lambda/mu pair for each recorded subdivision level,
 * up to six cycles. The positive/negative pair rounds the surface while
 * counteracting the volume shrinkage of ordinary Laplacian smoothing.
 * Connectivity, permanent cut edges and subdivision metadata are preserved.
 * Open boundaries are pinned so tunnel rims and outer borders cannot split.
 */
object TopologyAwareSmooth {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val cyclesApplied: Int
    )

    fun smooth(
        topology: MeshTopology,
        factor: Float = 0.45f,
        passes: Int = topology.subdivisionLevel
    ): Result? {
        if (!topology.isValid() || !factor.isFinite() || factor <= 0f || factor > 0.5f) return null
        if (passes !in 1..8 || topology.subdivisionLevel < 1) return null

        val edgeUse = HashMap<Long, Int>()
        val adjacency = Array(topology.vertices.size) { linkedSetOf<Int>() }
        fun key(a: Int, b: Int): Long {
            val low = minOf(a, b)
            val high = maxOf(a, b)
            return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
        }

        topology.edges.forEach { edge ->
            val edgeKey = key(edge.a, edge.b)
            edgeUse[edgeKey] = 0
            adjacency[edge.a].add(edge.b)
            adjacency[edge.b].add(edge.a)
        }
        topology.faces.forEach { face ->
            face.vertices.indices.forEach { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                val edgeKey = key(a, b)
                val uses = edgeUse[edgeKey] ?: return null
                edgeUse[edgeKey] = uses + 1
            }
        }
        if (edgeUse.isEmpty() || edgeUse.values.any { it !in 1..2 } ||
            adjacency.any { it.isEmpty() }
        ) return null

        val boundaryVertices = HashSet<Int>()
        topology.edges.forEach { edge ->
            if (edgeUse[key(edge.a, edge.b)] == 1) {
                boundaryVertices.add(edge.a)
                boundaryVertices.add(edge.b)
            }
        }

        fun laplacianStep(source: List<Vector3>, amount: Float): List<Vector3> =
            source.mapIndexed { index, point ->
                val neighbors = adjacency[index]
                if (index in boundaryVertices || neighbors.isEmpty()) return@mapIndexed point
                var x = 0f
                var y = 0f
                var z = 0f
                neighbors.forEach { neighbor ->
                    val value = source[neighbor]
                    x += value.x
                    y += value.y
                    z += value.z
                }
                val count = neighbors.size.toFloat()
                val averageX = x / count
                val averageY = y / count
                val averageZ = z / count
                Vector3(
                    point.x + (averageX - point.x) * amount,
                    point.y + (averageY - point.y) * amount,
                    point.z + (averageZ - point.z) * amount
                )
            }

        var vertices = topology.vertices
        // More subdivision levels provide more local samples, so use a matching
        // number of gentle Taubin cycles rather than one aggressive displacement.
        val cycles = passes.coerceAtMost(6)
        repeat(cycles) {
            vertices = laplacianStep(vertices, factor)
            vertices = laplacianStep(vertices, -factor * 1.05f)
        }
        if (vertices.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() }) return null

        val updatedTopology = topology.copy(vertices = vertices)
        if (!updatedTopology.isValid()) return null
        val integrity = MeshTopologyIntegrity.inspect(updatedTopology)
        if (!integrity.nonDegenerateFaces || integrity.nonManifoldEdges > 0 || integrity.windingConflicts > 0) return null

        val positions = ArrayList<Float>()
        topology.faces.forEach { face ->
            val ids = face.vertices
            for (index in 1 until ids.lastIndex) {
                val a = vertices[ids[0]]
                val b = vertices[ids[index]]
                val c = vertices[ids[index + 1]]
                val abx = b.x - a.x
                val aby = b.y - a.y
                val abz = b.z - a.z
                val acx = c.x - a.x
                val acy = c.y - a.y
                val acz = c.z - a.z
                val nx = aby * acz - abz * acy
                val ny = abz * acx - abx * acz
                val nz = abx * acy - aby * acx
                if (sqrt(nx * nx + ny * ny + nz * nz) <= 0.000001f) return null
                positions.addAll(listOf(a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z))
            }
        }
        if (positions.isEmpty() || positions.size > 900_000) return null
        return Result(positions.toFloatArray(), updatedTopology, cycles)
    }
}
