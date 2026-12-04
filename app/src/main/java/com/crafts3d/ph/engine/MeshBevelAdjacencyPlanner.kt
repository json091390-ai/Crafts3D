package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Builds a validated adjacency plan for a future rounded-edge geometry pass.
 *
 * Every bevel candidate must be a two-face manifold edge. This naturally
 * includes extrusion seams and the rims around through-holes/tunnels, while
 * refusing open boundaries and non-manifold junctions.
 *
 * This planner does not mutate geometry. It deliberately fails closed until
 * the downstream geometry builder can produce and validate all bevel rings.
 */
object MeshBevelAdjacencyPlanner {
    data class EdgePlan(
        val edge: MeshEdge,
        val firstFaceIndex: Int,
        val secondFaceIndex: Int,
        val firstFaceForward: Boolean,
        val edgeLength: Float,
        val maximumSafeRadius: Float,
        val isPermanentCutEdge: Boolean
    )

    data class Plan(
        val edges: List<EdgePlan>,
        val requestedRadius: Float,
        val segments: Int
    )

    private data class FaceUse(val faceIndex: Int, val forward: Boolean)

    private fun key(a: Int, b: Int): Long {
        val low = minOf(a, b)
        val high = maxOf(a, b)
        return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
    }

    private fun distance(a: Vector3, b: Vector3): Float {
        val x = b.x - a.x
        val y = b.y - a.y
        val z = b.z - a.z
        return sqrt(x * x + y * y + z * z)
    }

    private fun faceNormal(topology: MeshTopology, faceIndex: Int): Vector3? {
        val face = topology.faces.getOrNull(faceIndex) ?: return null
        var nx = 0f
        var ny = 0f
        var nz = 0f
        face.vertices.indices.forEach { index ->
            val a = topology.vertices[face.vertices[index]]
            val b = topology.vertices[face.vertices[(index + 1) % face.vertices.size]]
            nx += (a.y - b.y) * (a.z + b.z)
            ny += (a.z - b.z) * (a.x + b.x)
            nz += (a.x - b.x) * (a.y + b.y)
        }
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (!length.isFinite() || length <= 0.00001f) return null
        return Vector3(nx / length, ny / length, nz / length)
    }

    private fun isSharpEdge(topology: MeshTopology, firstFace: Int, secondFace: Int): Boolean {
        val a = faceNormal(topology, firstFace) ?: return false
        val b = faceNormal(topology, secondFace) ?: return false
        val cosine = a.x * b.x + a.y * b.y + a.z * b.z
        // Coplanar tessellation seams are not bevel edges. Opposing coplanar
        // faces are also rejected rather than generating an unstable profile.
        return cosine.isFinite() && kotlin.math.abs(cosine) < 0.99999f
    }

    fun plan(
        topology: MeshTopology,
        selectedEdges: List<MeshEdge>,
        radius: Float,
        segments: Int
    ): Plan? {
        if (!topology.isValid() ||
            !MeshTopologyIntegrity.inspect(topology).isValidClosedSurface ||
            selectedEdges.isEmpty() ||
            !radius.isFinite() || radius <= 0f ||
            segments !in 1..12
        ) return null

        val topologyEdges = topology.edges.associateBy { key(it.a, it.b) }
        val uses = HashMap<Long, MutableList<FaceUse>>()
        topology.faces.forEachIndexed { faceIndex, face ->
            face.vertices.indices.forEach { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                uses.getOrPut(key(a, b)) { mutableListOf() }
                    .add(FaceUse(faceIndex, a < b))
            }
        }

        val cutKeys = topology.cutEdges.map { key(it.a, it.b) }.toSet()
        val selectedKeys = HashSet<Long>()
        val plans = ArrayList<EdgePlan>(selectedEdges.size)

        for (selected in selectedEdges) {
            if (selected.a !in topology.vertices.indices ||
                selected.b !in topology.vertices.indices ||
                selected.a == selected.b
            ) return null

            val edgeKey = key(selected.a, selected.b)
            if (!selectedKeys.add(edgeKey)) return null
            val canonical = topologyEdges[edgeKey] ?: return null
            val adjacent = uses[edgeKey] ?: return null
            if (adjacent.size != 2 || adjacent[0].faceIndex == adjacent[1].faceIndex ||
                adjacent[0].forward == adjacent[1].forward
            ) return null
            // A user-selected coplanar tessellation seam is not a bevel edge.
            // Reject it here rather than allowing a later profile failure.
            if (!isSharpEdge(topology, adjacent[0].faceIndex, adjacent[1].faceIndex)) return null

            val a = topology.vertices[canonical.a]
            val b = topology.vertices[canonical.b]
            val edgeLength = distance(a, b)
            if (!edgeLength.isFinite() || edgeLength <= 0.00001f) return null

            // Conservative clamp derived from the shortest edge in either
            // adjacent polygon, preventing a radius from consuming its face.
            val adjacentMinimum = adjacent.minOf { use ->
                val face = topology.faces[use.faceIndex]
                face.vertices.indices.minOf { index ->
                    val p = topology.vertices[face.vertices[index]]
                    val q = topology.vertices[face.vertices[(index + 1) % face.vertices.size]]
                    distance(p, q)
                }
            }
            val safeRadius = minOf(edgeLength, adjacentMinimum) * 0.45f
            // Treat the exact limit as unsafe too: bevel construction needs
            // a strict margin to avoid coincident offset rings at the limit.
            if (!safeRadius.isFinite() || safeRadius <= 0f || radius >= safeRadius) return null

            val selectedForward = if (selected.a == canonical.a) adjacent[0].forward
                else !adjacent[0].forward
            plans += EdgePlan(
                edge = canonical,
                firstFaceIndex = adjacent[0].faceIndex,
                secondFaceIndex = adjacent[1].faceIndex,
                firstFaceForward = selectedForward,
                edgeLength = edgeLength,
                maximumSafeRadius = safeRadius,
                isPermanentCutEdge = edgeKey in cutKeys
            )
        }
        return Plan(plans, radius, segments)
    }

    fun planAll(
        topology: MeshTopology,
        radius: Float,
        segments: Int
    ): Plan? {
        if (!topology.isValid() ||
            !MeshTopologyIntegrity.inspect(topology).isValidClosedSurface
        ) return null
        val uses = HashMap<Long, MutableList<FaceUse>>()
        topology.faces.forEachIndexed { faceIndex, face ->
            face.vertices.indices.forEach { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                uses.getOrPut(key(a, b)) { mutableListOf() }
                    .add(FaceUse(faceIndex, a < b))
            }
        }
        val sharpEdges = topology.edges.filter { edge ->
            val adjacent = uses[key(edge.a, edge.b)] ?: return@filter false
            adjacent.size == 2 &&
                adjacent[0].forward != adjacent[1].forward &&
                isSharpEdge(topology, adjacent[0].faceIndex, adjacent[1].faceIndex)
        }
        if (sharpEdges.isEmpty()) return null
        return plan(topology, sharpEdges, radius, segments)
    }
}
