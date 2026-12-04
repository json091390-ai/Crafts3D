package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Computes the rounded cross-section samples for validated bevel edges.
 *
 * This is a geometry-kernel stage: it creates the offset profile at both
 * endpoints of each edge, but intentionally does not replace faces or mutate
 * the source topology. The later topology builder must stitch these profiles
 * and validate the complete result before it can be applied to a scene.
 */
object MeshBevelProfileBuilder {
    data class EdgeProfile(
        val edge: MeshEdge,
        val firstFaceIndex: Int,
        val secondFaceIndex: Int,
        /** Samples from the first adjacent face normal to the second. */
        val pointsAtA: List<Vector3>,
        val pointsAtB: List<Vector3>
    )

    private data class UnitVector(val x: Float, val y: Float, val z: Float)

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun addScaled(point: Vector3, direction: UnitVector, scale: Float) =
        Vector3(
            point.x + direction.x * scale,
            point.y + direction.y * scale,
            point.z + direction.z * scale
        )

    private fun dot(a: UnitVector, b: UnitVector) =
        a.x * b.x + a.y * b.y + a.z * b.z

    private fun normalize(x: Float, y: Float, z: Float): UnitVector? {
        val length = sqrt(x * x + y * y + z * z)
        if (!length.isFinite() || length <= 0.00001f) return null
        return UnitVector(x / length, y / length, z / length)
    }

    /** Newell normal works for convex or concave planar polygon faces. */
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
        // Parallel normals have no meaningful rounded transition; opposite
        // normals have an ambiguous shortest arc. Both must fail closed.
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

    /**
     * Returns one cross-section profile per planned edge, or null if any
     * edge/face reference or normal is invalid. No partial result is returned.
     */
    fun build(
        topology: MeshTopology,
        plan: MeshBevelAdjacencyPlanner.Plan
    ): List<EdgeProfile>? {
        if (!topology.isValid() ||
            !plan.requestedRadius.isFinite() || plan.requestedRadius <= 0f ||
            plan.segments !in 1..12 || plan.edges.isEmpty()
        ) return null

        val result = ArrayList<EdgeProfile>(plan.edges.size)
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

            val firstNormal = faceNormal(topology, edgePlan.firstFaceIndex) ?: return null
            val secondNormal = faceNormal(topology, edgePlan.secondFaceIndex) ?: return null
            val start = topology.vertices[edge.a]
            val end = topology.vertices[edge.b]
            val atA = ArrayList<Vector3>(plan.segments + 1)
            val atB = ArrayList<Vector3>(plan.segments + 1)

            for (sample in 0..plan.segments) {
                val direction = slerp(
                    firstNormal,
                    secondNormal,
                    sample.toFloat() / plan.segments
                ) ?: return null
                atA += addScaled(start, direction, plan.requestedRadius)
                atB += addScaled(end, direction, plan.requestedRadius)
            }
            result += EdgeProfile(
                edge = edge,
                firstFaceIndex = edgePlan.firstFaceIndex,
                secondFaceIndex = edgePlan.secondFaceIndex,
                pointsAtA = atA,
                pointsAtB = atB
            )
        }
        return result
    }
}
