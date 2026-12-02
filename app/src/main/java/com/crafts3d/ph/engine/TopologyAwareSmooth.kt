package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Conservative whole-object Laplacian vertex smoothing.
 *
 * Connectivity, faces, edges and permanent cut edges are preserved. Boundary
 * vertices are pinned; non-manifold and loose-edge meshes fail closed.
 */
object TopologyAwareSmooth {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology
    )

    fun smooth(topology: MeshTopology, factor: Float = 0.35f): Result? {
        if (!topology.isValid() || !factor.isFinite() || factor <= 0f || factor > 0.5f) return null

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
        if (edgeUse.isEmpty() || edgeUse.values.any { it !in 1..2 }) return null

        val boundaryVertices = HashSet<Int>()
        topology.edges.forEach { edge ->
            if (edgeUse[key(edge.a, edge.b)] == 1) {
                boundaryVertices.add(edge.a)
                boundaryVertices.add(edge.b)
            }
        }

        val updatedVertices = topology.vertices.mapIndexed { index, point ->
            val neighbors = adjacency[index]
            if (index in boundaryVertices || neighbors.isEmpty()) return@mapIndexed point
            var x = 0f
            var y = 0f
            var z = 0f
            neighbors.forEach { neighbor ->
                val value = topology.vertices[neighbor]
                x += value.x
                y += value.y
                z += value.z
            }
            val count = neighbors.size.toFloat()
            val averageX = x / count
            val averageY = y / count
            val averageZ = z / count
            Vector3(
                point.x + (averageX - point.x) * factor,
                point.y + (averageY - point.y) * factor,
                point.z + (averageZ - point.z) * factor
            )
        }
        if (updatedVertices.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() }) return null

        val updatedTopology = topology.copy(vertices = updatedVertices)
        if (!updatedTopology.isValid()) return null

        val positions = ArrayList<Float>()
        topology.faces.forEach { face ->
            val ids = face.vertices
            for (index in 1 until ids.lastIndex) {
                val a = updatedVertices[ids[0]]
                val b = updatedVertices[ids[index]]
                val c = updatedVertices[ids[index + 1]]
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
        return Result(positions.toFloatArray(), updatedTopology)
    }
}
