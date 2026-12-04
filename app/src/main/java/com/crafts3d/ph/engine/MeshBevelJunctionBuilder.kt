package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Reconstructs the rounded corner boundary at vertices where the selected
 * bevel-edge profiles form a complete cycle of adjacent faces.
 *
 * A face is a node and each bevelled edge contributes an arc between its two
 * adjacent faces. A valid closed corner has degree two at every node and one
 * connected cycle. Partial selections are reported as incomplete rather than
 * inventing a cap or silently closing an opening.
 */
object MeshBevelJunctionBuilder {
    data class JunctionLoop(
        val vertexIndex: Int,
        /** Ordered boundary points; the loop is implicitly closed. */
        val boundary: List<Vector3>,
        val incidentFaceIndices: List<Int>
    )

    data class Result(
        val loops: List<JunctionLoop>,
        /** Vertices whose selected bevel arcs do not form a complete cycle. */
        val incompleteVertexIndices: List<Int>
    )

    private data class Arc(
        val firstFace: Int,
        val secondFace: Int,
        val points: List<Vector3>
    )

    private fun distanceSquared(a: Vector3, b: Vector3): Float {
        val x = a.x - b.x
        val y = a.y - b.y
        val z = a.z - b.z
        return x * x + y * y + z * z
    }

    private fun close(a: Vector3, b: Vector3): Boolean =
        distanceSquared(a, b) <= 0.00000001f

    private fun finite(point: Vector3): Boolean =
        point.x.isFinite() && point.y.isFinite() && point.z.isFinite()

    private fun loopForVertex(
        vertexIndex: Int,
        arcs: List<Arc>
    ): JunctionLoop? {
        if (arcs.size < 3 || arcs.any { it.points.size < 2 }) return null
        val byFace = HashMap<Int, MutableList<Int>>()
        arcs.forEachIndexed { index, arc ->
            byFace.getOrPut(arc.firstFace) { mutableListOf() }.add(index)
            byFace.getOrPut(arc.secondFace) { mutableListOf() }.add(index)
        }
        if (byFace.values.any { it.size != 2 }) return null

        val used = HashSet<Int>()
        val boundary = ArrayList<Vector3>()
        val incidentFaces = ArrayList<Int>()
        val startFace = arcs.first().firstFace
        var currentFace = startFace
        var previousArc = -1

        while (true) {
            val candidates = byFace[currentFace] ?: return null
            val nextArcIndex = candidates.firstOrNull { it != previousArc && it !in used }
                ?: return null
            val arc = arcs[nextArcIndex]
            val forward = arc.firstFace == currentFace
            val ordered = if (forward) arc.points else arc.points.asReversed()
            if (ordered.any { !finite(it) }) return null

            ordered.forEachIndexed { pointIndex, point ->
                if (boundary.isEmpty() || pointIndex != 0 || !close(boundary.last(), point)) {
                    boundary += point
                }
            }
            used += nextArcIndex
            incidentFaces += currentFace
            val nextFace = if (forward) arc.secondFace else arc.firstFace
            previousArc = nextArcIndex
            currentFace = nextFace

            if (currentFace == startFace) break
            if (used.size >= arcs.size) return null
        }

        if (used.size != arcs.size || boundary.size < 3) return null
        if (close(boundary.first(), boundary.last())) boundary.removeAt(boundary.lastIndex)
        if (boundary.size < 3) return null
        for (i in boundary.indices) {
            if (close(boundary[i], boundary[(i + 1) % boundary.size])) return null
        }
        return JunctionLoop(vertexIndex, boundary, incidentFaces.distinct())
    }

    fun build(
        topology: MeshTopology,
        profiles: List<MeshBevelProfileBuilder.EdgeProfile>
    ): Result? {
        if (!topology.isValid() || profiles.isEmpty()) return null
        val arcsByVertex = HashMap<Int, MutableList<Arc>>()
        val seenEdges = HashSet<Long>()

        profiles.forEach { profile ->
            val edge = profile.edge
            if (edge.a !in topology.vertices.indices ||
                edge.b !in topology.vertices.indices || edge.a == edge.b ||
                profile.firstFaceIndex !in topology.faces.indices ||
                profile.secondFaceIndex !in topology.faces.indices ||
                profile.firstFaceIndex == profile.secondFaceIndex ||
                profile.pointsAtA.size < 2 ||
                profile.pointsAtA.size != profile.pointsAtB.size
            ) return null
            val low = minOf(edge.a, edge.b)
            val high = maxOf(edge.a, edge.b)
            val key = (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
            if (!seenEdges.add(key) ||
                topology.edges.none { minOf(it.a, it.b) == low && maxOf(it.a, it.b) == high }
            ) return null

            val arcA = Arc(profile.firstFaceIndex, profile.secondFaceIndex, profile.pointsAtA)
            val arcB = Arc(profile.firstFaceIndex, profile.secondFaceIndex, profile.pointsAtB)
            arcsByVertex.getOrPut(edge.a) { mutableListOf() }.add(arcA)
            arcsByVertex.getOrPut(edge.b) { mutableListOf() }.add(arcB)
        }

        val loops = ArrayList<JunctionLoop>()
        val incomplete = ArrayList<Int>()
        arcsByVertex.forEach { (vertexIndex, arcs) ->
            val loop = loopForVertex(vertexIndex, arcs)
            if (loop == null) incomplete += vertexIndex else loops += loop
        }
        return Result(loops.sortedBy { it.vertexIndex }, incomplete.sorted())
    }
}
