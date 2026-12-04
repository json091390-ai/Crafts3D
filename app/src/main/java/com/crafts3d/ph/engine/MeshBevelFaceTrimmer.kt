package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Produces the trimmed polygon boundary for every source face touched by a
 * bevel profile. At a face corner, the incoming and outgoing edge offsets are
 * both retained when only one side is bevelled; when both sides are bevelled,
 * their shared face-normal offset collapses to one corner point.
 *
 * This is a detached face-patch description. It does not replace the source
 * mesh or claim that edge strips and vertex junctions have been stitched.
 */
object MeshBevelFaceTrimmer {
    data class FacePatch(
        val sourceFaceIndex: Int,
        /** Ordered polygon boundary in the source face's winding direction. */
        val boundary: List<Vector3>,
        val wasModified: Boolean
    )

    data class Result(
        val patches: List<FacePatch>,
        val modifiedFaceCount: Int
    )

    private data class EdgeKey(val low: Int, val high: Int)

    private fun key(a: Int, b: Int) = EdgeKey(minOf(a, b), maxOf(a, b))

    private fun distanceSquared(a: Vector3, b: Vector3): Float {
        val x = a.x - b.x
        val y = a.y - b.y
        val z = a.z - b.z
        return x * x + y * y + z * z
    }

    private fun samePoint(a: Vector3, b: Vector3) =
        distanceSquared(a, b) <= 0.00000001f

    private fun finite(point: Vector3) =
        point.x.isFinite() && point.y.isFinite() && point.z.isFinite()

    private fun areaTwice(points: List<Vector3>): Float {
        var nx = 0f
        var ny = 0f
        var nz = 0f
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            nx += (a.y - b.y) * (a.z + b.z)
            ny += (a.z - b.z) * (a.x + b.x)
            nz += (a.x - b.x) * (a.y + b.y)
        }
        return sqrt(nx * nx + ny * ny + nz * nz)
    }

    private fun appendDistinct(points: MutableList<Vector3>, point: Vector3) {
        if (points.isEmpty() || !samePoint(points.last(), point)) points += point
    }

    fun build(
        topology: MeshTopology,
        profiles: List<MeshBevelProfileBuilder.EdgeProfile>
    ): Result? {
        if (!topology.isValid() || profiles.isEmpty()) return null

        val profileByEdge = HashMap<EdgeKey, MeshBevelProfileBuilder.EdgeProfile>()
        val actualAdjacentFaces = HashMap<EdgeKey, MutableSet<Int>>()
        topology.faces.forEachIndexed { faceIndex, face ->
            face.vertices.indices.forEach { index ->
                val edgeKey = key(face.vertices[index], face.vertices[(index + 1) % face.vertices.size])
                actualAdjacentFaces.getOrPut(edgeKey) { linkedSetOf() }.add(faceIndex)
            }
        }

        for (profile in profiles) {
            val edge = profile.edge
            if (edge.a !in topology.vertices.indices || edge.b !in topology.vertices.indices ||
                edge.a == edge.b || profile.firstFaceIndex !in topology.faces.indices ||
                profile.secondFaceIndex !in topology.faces.indices ||
                profile.firstFaceIndex == profile.secondFaceIndex ||
                profile.pointsAtA.size < 2 || profile.pointsAtA.size != profile.pointsAtB.size ||
                profile.pointsAtA.any { !finite(it) } || profile.pointsAtB.any { !finite(it) }
            ) return null
            val edgeKey = key(edge.a, edge.b)
            val adjacent = actualAdjacentFaces[edgeKey] ?: return null
            if (adjacent.size != 2 ||
                adjacent != setOf(profile.firstFaceIndex, profile.secondFaceIndex) ||
                profileByEdge.put(edgeKey, profile) != null
            ) return null
        }

        val patches = ArrayList<FacePatch>(topology.faces.size)
        topology.faces.forEachIndexed { faceIndex, face ->
            val boundary = ArrayList<Vector3>(face.vertices.size * 2)
            var modified = false
            for (vertexPosition in face.vertices.indices) {
                val previous = face.vertices[(vertexPosition - 1 + face.vertices.size) % face.vertices.size]
                val vertex = face.vertices[vertexPosition]
                val next = face.vertices[(vertexPosition + 1) % face.vertices.size]

                val incomingProfile = profileByEdge[key(previous, vertex)]
                val outgoingProfile = profileByEdge[key(vertex, next)]

                val incomingPoint = incomingProfile?.let { profile ->
                    modified = true
                    val endpoint = if (profile.edge.a == vertex) profile.pointsAtA else profile.pointsAtB
                    if (profile.firstFaceIndex == faceIndex) endpoint.first() else endpoint.last()
                } ?: topology.vertices[vertex]

                val outgoingPoint = outgoingProfile?.let { profile ->
                    modified = true
                    val endpoint = if (profile.edge.a == vertex) profile.pointsAtA else profile.pointsAtB
                    if (profile.firstFaceIndex == faceIndex) endpoint.first() else endpoint.last()
                } ?: topology.vertices[vertex]

                appendDistinct(boundary, incomingPoint)
                appendDistinct(boundary, outgoingPoint)
            }
            if (boundary.size > 1 && samePoint(boundary.first(), boundary.last())) {
                boundary.removeAt(boundary.lastIndex)
            }
            if (boundary.size < 3 || boundary.any { !finite(it) }) return null
            val area = areaTwice(boundary)
            if (!area.isFinite() || area <= 0.00001f) return null
            patches += FacePatch(faceIndex, boundary, modified)
        }
        return Result(patches, patches.count { it.wasModified })
    }
}
