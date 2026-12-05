package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Computes a true circular bevel cross-section between two adjacent face planes.
 *
 * The requested radius is the perpendicular inset distance measured on each
 * source face. The circle center is the intersection of those two inward-offset
 * planes; its cross-section radius therefore depends on the dihedral angle.
 * This avoids the previous incorrect construction that simply moved samples
 * outward from the original edge vertex.
 *
 * This remains a detached geometry stage. It does not mutate source topology.
 */
object MeshBevelProfileBuilder {
    data class EdgeProfile(
        val edge: com.crafts3d.ph.scene.MeshEdge,
        val firstFaceIndex: Int,
        val secondFaceIndex: Int,
        /** Samples start on the first face's inward offset and end on the second. */
        val pointsAtA: List<Vector3>,
        val pointsAtB: List<Vector3>
    )

    private data class UnitVector(val x: Float, val y: Float, val z: Float)

    private fun dot(a: UnitVector, b: UnitVector) =
        a.x * b.x + a.y * b.y + a.z * b.z

    private fun normalize(x: Float, y: Float, z: Float): UnitVector? {
        val length = sqrt(x * x + y * y + z * z)
        if (!length.isFinite() || length <= 0.00001f) return null
        return UnitVector(x / length, y / length, z / length)
    }

    private fun faceNormal(topology: MeshTopology, faceIndex: Int): UnitVector? {
        val face = topology.faces.getOrNull(faceIndex) ?: return null
        var nx = 0f
        var ny = 0f
        var nz = 0f
        for (i in face.vertices.indices) {
            val current = topology.vertices[face.vertices[i]]
            val next = topology.vertices[face.vertices[(i + 1) % face.vertices.size]]
            nx += (current.y - next.y) * (current.z + next.z)
            ny += (current.z - next.z) * (current.x + next.x)
            nz += (current.x - next.x) * (current.y + next.y)
        }
        return normalize(nx, ny, nz)
    }

    private fun slerp(a: UnitVector, b: UnitVector, t: Float): UnitVector? {
        val cosine = dot(a, b).coerceIn(-1f, 1f)
        if (cosine >= 0.99999f || cosine <= -0.99999f) return null
        val angle = acos(cosine)
        val denominator = sin(angle)
        if (!denominator.isFinite() || denominator <= 0.00001f) return null
        val wa = sin((1f - t) * angle) / denominator
        val wb = sin(t * angle) / denominator
        return normalize(
            a.x * wa + b.x * wb,
            a.y * wa + b.y * wb,
            a.z * wa + b.z * wb
        )
    }

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun add(a: Vector3, b: Vector3) =
        Vector3(a.x + b.x, a.y + b.y, a.z + b.z)

    private fun addScaled(point: Vector3, direction: UnitVector, scale: Float) =
        Vector3(
            point.x + direction.x * scale,
            point.y + direction.y * scale,
            point.z + direction.z * scale
        )

    private fun scale(point: Vector3, amount: Float) =
        Vector3(point.x * amount, point.y * amount, point.z * amount)

    private fun length(point: Vector3): Float =
        sqrt(point.x * point.x + point.y * point.y + point.z * point.z)

    private fun profileAtVertex(
        vertex: Vector3,
        firstNormal: UnitVector,
        secondNormal: UnitVector,
        requestedRadius: Float,
        segments: Int
    ): List<Vector3>? {
        val cosine = dot(firstNormal, secondNormal).coerceIn(-1f, 1f)
        val denominator = 1f + cosine
        if (!denominator.isFinite() || denominator <= 0.00001f) return null

        // Intersection of n1·x = -r and n2·x = -r relative to the vertex.
        val centerOffset = scale(
            Vector3(
                firstNormal.x + secondNormal.x,
                firstNormal.y + secondNormal.y,
                firstNormal.z + secondNormal.z
            ),
            -requestedRadius / denominator
        )
        val center = add(vertex, centerOffset)
        val firstInset = addScaled(vertex, firstNormal, -requestedRadius)
        val secondInset = addScaled(vertex, secondNormal, -requestedRadius)
        val firstRadial = subtract(firstInset, center)
        val secondRadial = subtract(secondInset, center)
        val crossSectionRadius = length(firstRadial)
        if (!crossSectionRadius.isFinite() || crossSectionRadius <= 0.00001f) return null
        val firstDirection = normalize(firstRadial.x, firstRadial.y, firstRadial.z) ?: return null
        val secondDirection = normalize(secondRadial.x, secondRadial.y, secondRadial.z) ?: return null

        val points = ArrayList<Vector3>(segments + 1)
        for (sample in 0..segments) {
            val direction = slerp(firstDirection, secondDirection, sample.toFloat() / segments)
                ?: return null
            points += addScaled(center, direction, crossSectionRadius)
        }
        if (length(subtract(points.first(), firstInset)) > 0.0001f ||
            length(subtract(points.last(), secondInset)) > 0.0001f
        ) return null
        return points
    }

    fun build(
        topology: MeshTopology,
        plan: MeshBevelAdjacencyPlanner.Plan
    ): List<EdgeProfile>? {
        if (!topology.isValid() ||
            !plan.requestedRadius.isFinite() || plan.requestedRadius <= 0f ||
            plan.segments !in 1..12 || plan.edges.isEmpty()
        ) return null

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
        val result = ArrayList<EdgeProfile>(plan.edges.size)
        val seenEdges = HashSet<Long>()
        for (edgePlan in plan.edges) {
            val edge = edgePlan.edge
            if (edge.a !in topology.vertices.indices ||
                edge.b !in topology.vertices.indices || edge.a == edge.b ||
                edgePlan.firstFaceIndex == edgePlan.secondFaceIndex ||
                edgePlan.firstFaceIndex !in topology.faces.indices ||
                edgePlan.secondFaceIndex !in topology.faces.indices ||
                !edgePlan.maximumSafeRadius.isFinite() ||
                plan.requestedRadius >= edgePlan.maximumSafeRadius
            ) return null
            val low = minOf(edge.a, edge.b)
            val high = maxOf(edge.a, edge.b)
            val key = (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
            val actualAdjacent = adjacentByEdge[key] ?: return null
            if (!seenEdges.add(key) ||
                topology.edges.none { minOf(it.a, it.b) == low && maxOf(it.a, it.b) == high } ||
                actualAdjacent.size != 2 ||
                actualAdjacent != setOf(edgePlan.firstFaceIndex, edgePlan.secondFaceIndex)
            ) return null

            val firstNormal = faceNormal(topology, edgePlan.firstFaceIndex) ?: return null
            val secondNormal = faceNormal(topology, edgePlan.secondFaceIndex) ?: return null
            val pointsAtA = profileAtVertex(
                topology.vertices[edge.a], firstNormal, secondNormal,
                plan.requestedRadius, plan.segments
            ) ?: return null
            val pointsAtB = profileAtVertex(
                topology.vertices[edge.b], firstNormal, secondNormal,
                plan.requestedRadius, plan.segments
            ) ?: return null
            result += EdgeProfile(
                edge = edge,
                firstFaceIndex = edgePlan.firstFaceIndex,
                secondFaceIndex = edgePlan.secondFaceIndex,
                pointsAtA = pointsAtA,
                pointsAtB = pointsAtB
            )
        }
        return result
    }
}
