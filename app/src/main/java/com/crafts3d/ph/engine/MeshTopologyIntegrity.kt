package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Structural checks for solid editable meshes.
 *
 * A closed manifold edge is used by exactly two faces, and those faces must
 * traverse the shared edge in opposite directions. This catches cracks,
 * T-junction-like loose edges, non-manifold joins, and flipped face winding.
 */
object MeshTopologyIntegrity {
    data class Report(
        val closedManifold: Boolean,
        val consistentWinding: Boolean,
        val nonDegenerateFaces: Boolean,
        val boundaryEdges: Int,
        val nonManifoldEdges: Int,
        val windingConflicts: Int,
        val degenerateFaces: Int
    ) {
        val isValidClosedSurface: Boolean
            get() = closedManifold && consistentWinding && nonDegenerateFaces
    }

    private data class EdgeUse(var count: Int = 0, var directionBalance: Int = 0)

    private fun edgeKey(a: Int, b: Int): Long {
        val low = minOf(a, b)
        val high = maxOf(a, b)
        return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
    }

    private fun crossLength(a: Vector3, b: Vector3, c: Vector3): Float {
        val ux = b.x - a.x
        val uy = b.y - a.y
        val uz = b.z - a.z
        val vx = c.x - a.x
        val vy = c.y - a.y
        val vz = c.z - a.z
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        return sqrt(nx * nx + ny * ny + nz * nz)
    }

    fun inspect(topology: MeshTopology): Report {
        if (!topology.isValid()) {
            return Report(
                closedManifold = false,
                consistentWinding = false,
                nonDegenerateFaces = false,
                boundaryEdges = 0,
                nonManifoldEdges = 0,
                windingConflicts = 0,
                degenerateFaces = topology.faces.size
            )
        }

        val uses = HashMap<Long, EdgeUse>()
        var degenerateFaces = 0
        topology.faces.forEach { face ->
            val points = face.vertices.map { topology.vertices[it] }
            var areaTwice = 0f
            for (index in 1 until points.lastIndex) {
                areaTwice += crossLength(points[0], points[index], points[index + 1])
            }
            if (!areaTwice.isFinite() || areaTwice <= 0.00001f) degenerateFaces++

            face.vertices.indices.forEach { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                val use = uses.getOrPut(edgeKey(a, b)) { EdgeUse() }
                use.count++
                use.directionBalance += if (a < b) 1 else -1
            }
        }

        val topologyEdgeKeys = topology.edges.map { edgeKey(it.a, it.b) }.toSet()
        val boundaryEdges = uses.values.count { it.count == 1 }
        val nonManifoldEdges = uses.values.count { it.count != 2 }
        val windingConflicts = uses.values.count { it.count == 2 && it.directionBalance != 0 }
        val closed = boundaryEdges == 0 && nonManifoldEdges == 0 &&
            topologyEdgeKeys.size == uses.size && topologyEdgeKeys == uses.keys
        return Report(
            closedManifold = closed,
            consistentWinding = windingConflicts == 0,
            nonDegenerateFaces = degenerateFaces == 0,
            boundaryEdges = boundaryEdges,
            nonManifoldEdges = nonManifoldEdges,
            windingConflicts = windingConflicts,
            degenerateFaces = degenerateFaces
        )
    }
}
