package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshTopology

/**
 * Resolves the coordinate-based Edge Mode selection back to stable indices
 * in the selected object's current topology snapshot.
 *
 * Edge selection is stored in local-space coordinates by the viewport. Bevel
 * geometry must operate on indexed topology so extrusion walls, tunnel rims,
 * and other edited edges are addressed without guessing from render triangles.
 */
object MeshEdgeSelectionMapper {
    /**
     * Returns the exact topology edges represented by the selection, or null
     * when any segment is missing, ambiguous, malformed, or duplicated.
     *
     * [tolerance] is a local-space distance in the same units as mesh vertices.
     */
    fun resolve(
        topology: MeshTopology,
        selection: MeshComponentSelection?,
        tolerance: Float = 0.0001f
    ): List<MeshEdge>? {
        if (!topology.isValid() ||
            selection == null ||
            selection.mode != MeshSelectionMode.EDGE ||
            selection.objectId.isBlank() ||
            selection.positions.isEmpty() ||
            selection.positions.size % 6 != 0 ||
            selection.positions.any { !it.isFinite() } ||
            !tolerance.isFinite() ||
            tolerance <= 0f
        ) return null

        val toleranceSquared = tolerance * tolerance
        val resolved = ArrayList<MeshEdge>(selection.positions.size / 6)
        val used = HashSet<Long>()

        fun samePoint(offset: Int, vertexIndex: Int): Boolean {
            val vertex = topology.vertices[vertexIndex]
            val dx = selection.positions[offset] - vertex.x
            val dy = selection.positions[offset + 1] - vertex.y
            val dz = selection.positions[offset + 2] - vertex.z
            return dx * dx + dy * dy + dz * dz <= toleranceSquared
        }

        fun edgeKey(edge: MeshEdge): Long {
            val low = minOf(edge.a, edge.b)
            val high = maxOf(edge.a, edge.b)
            return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
        }

        for (offset in selection.positions.indices step 6) {
            var match: MeshEdge? = null
            var matches = 0
            topology.edges.forEach { edge ->
                val forward = samePoint(offset, edge.a) && samePoint(offset + 3, edge.b)
                val reverse = samePoint(offset, edge.b) && samePoint(offset + 3, edge.a)
                if (forward || reverse) {
                    matches++
                    if (matches == 1) match = edge
                }
            }
            val edge = match ?: return null
            if (matches != 1 || !used.add(edgeKey(edge))) return null
            resolved += edge
        }
        return resolved
    }
}
