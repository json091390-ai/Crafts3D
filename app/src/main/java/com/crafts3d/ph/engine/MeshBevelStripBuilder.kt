package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Builds the quad strips connecting the two endpoint profiles of each bevelled
 * edge. The output is a detached geometry patch description; it does not
 * replace source faces or mutate the render mesh.
 */
object MeshBevelStripBuilder {
    data class Quad(
        /** Winding is retained consistently along the edge profile sample order. */
        val vertices: List<Vector3>
    )

    data class EdgeStrip(
        val edge: MeshEdge,
        val firstFaceIndex: Int,
        val secondFaceIndex: Int,
        val quads: List<Quad>
    )

    data class Result(
        val strips: List<EdgeStrip>,
        val quadCount: Int
    )

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun crossLength(a: Vector3, b: Vector3): Float {
        val x = a.y * b.z - a.z * b.y
        val y = a.z * b.x - a.x * b.z
        val z = a.x * b.y - a.y * b.x
        return sqrt(x * x + y * y + z * z)
    }

    private fun triangleAreaTwice(a: Vector3, b: Vector3, c: Vector3): Float =
        crossLength(subtract(b, a), subtract(c, a))

    private fun finite(point: Vector3) =
        point.x.isFinite() && point.y.isFinite() && point.z.isFinite()

    private fun validQuad(points: List<Vector3>): Boolean {
        if (points.size != 4 || points.any { !finite(it) }) return false
        val areaA = triangleAreaTwice(points[0], points[1], points[2])
        val areaB = triangleAreaTwice(points[0], points[2], points[3])
        return areaA.isFinite() && areaB.isFinite() &&
            areaA > 0.000001f && areaB > 0.000001f
    }

    fun build(
        topology: MeshTopology,
        profiles: List<MeshBevelProfileBuilder.EdgeProfile>
    ): Result? {
        if (!topology.isValid() || profiles.isEmpty()) return null
        val seenEdges = HashSet<Long>()
        val adjacentByEdge = HashMap<Long, MutableSet<Int>>()
        topology.faces.forEachIndexed { faceIndex, face ->
            face.vertices.indices.forEach { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                val low = minOf(a, b)
                val high = maxOf(a, b)
                val key = (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
                adjacentByEdge.getOrPut(key) { linkedSetOf() }.add(faceIndex)
            }
        }
        val strips = ArrayList<EdgeStrip>(profiles.size)
        var totalQuads = 0

        for (profile in profiles) {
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
            val actualAdjacent = adjacentByEdge[key] ?: return null
            if (!seenEdges.add(key) ||
                topology.edges.none { minOf(it.a, it.b) == low && maxOf(it.a, it.b) == high } ||
                actualAdjacent.size != 2 ||
                actualAdjacent != setOf(profile.firstFaceIndex, profile.secondFaceIndex)
            ) return null

            val quads = ArrayList<Quad>(profile.pointsAtA.size - 1)
            for (sample in 0 until profile.pointsAtA.lastIndex) {
                val quad = listOf(
                    profile.pointsAtA[sample],
                    profile.pointsAtB[sample],
                    profile.pointsAtB[sample + 1],
                    profile.pointsAtA[sample + 1]
                )
                if (!validQuad(quad)) return null
                quads += Quad(quad)
            }
            if (quads.isEmpty()) return null
            totalQuads += quads.size
            strips += EdgeStrip(
                edge = edge,
                firstFaceIndex = profile.firstFaceIndex,
                secondFaceIndex = profile.secondFaceIndex,
                quads = quads
            )
        }
        return Result(strips, totalQuads)
    }
}
