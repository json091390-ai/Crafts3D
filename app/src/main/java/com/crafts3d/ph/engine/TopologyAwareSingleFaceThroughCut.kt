package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Commits the single-face two-stage operation after the independently moving
 * cap has completely crossed the one opposing quad.
 *
 * The cut is built from the frozen first-stage mesh, not the moving preview.
 * This preserves the exact outward Side Walls while replacing the frozen cap
 * and opposite cube face with a connected, manifold tunnel.
 */
object TopologyAwareSingleFaceThroughCut {
    data class Result(val cut: TopologyAwareThroughCut.Result)

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z

    private fun center(points: List<Vector3>): Vector3 {
        val count = points.size.toFloat()
        return Vector3(
            points.sumOf { it.x.toDouble() }.toFloat() / count,
            points.sumOf { it.y.toDouble() }.toFloat() / count,
            points.sumOf { it.z.toDouble() }.toFloat() / count
        )
    }

    private fun normal(points: List<Vector3>): Vector3? {
        if (points.size != 4) return null
        val u = subtract(points[1], points[0])
        val v = subtract(points[2], points[0])
        val cross = Vector3(
            u.y * v.z - u.z * v.y,
            u.z * v.x - u.x * v.z,
            u.x * v.y - u.y * v.x
        )
        val length = sqrt(dot(cross, cross))
        if (!length.isFinite() || length <= 0.0001f) return null
        return Vector3(cross.x / length, cross.y / length, cross.z / length)
    }

    private fun faceIndex(topology: MeshTopology, selected: FloatArray): Int {
        if (selected.size != 12 || selected.any { !it.isFinite() }) return -1
        fun key(x: Float, y: Float, z: Float) = listOf(
            kotlin.math.round(x * 100_000f).toInt(),
            kotlin.math.round(y * 100_000f).toInt(),
            kotlin.math.round(z * 100_000f).toInt()
        )
        val keys = (0 until 12 step 3).map { key(selected[it], selected[it + 1], selected[it + 2]) }.toSet()
        if (keys.size != 4) return -1
        return topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 && face.vertices.map {
                val point = topology.vertices[it]
                key(point.x, point.y, point.z)
            }.toSet() == keys
        }
    }

    /**
     * Returns null unless exactly one opposing quad exists and every moving
     * cap corner is beyond that quad's plane. Ambiguous geometry fails closed.
     */
    fun commit(
        frozenStageOnePositions: FloatArray,
        frozenStageOneTopology: MeshTopology,
        frozenCapFace: FloatArray,
        movingCapFace: FloatArray
    ): Result? {
        if (!frozenStageOneTopology.isValid() ||
            !MeshTopologyIntegrity.inspect(frozenStageOneTopology).isValidClosedSurface ||
            frozenStageOnePositions.size < 18 ||
            frozenStageOnePositions.size % 9 != 0 ||
            frozenStageOnePositions.any { !it.isFinite() } ||
            movingCapFace.size != 12 || movingCapFace.any { !it.isFinite() }
        ) return null

        val capIndex = faceIndex(frozenStageOneTopology, frozenCapFace)
        if (capIndex < 0) return null
        val capFace = frozenStageOneTopology.faces[capIndex]
        val capPoints = capFace.vertices.map { frozenStageOneTopology.vertices[it] }
        val capNormal = normal(capPoints) ?: return null
        val capCenter = center(capPoints)

        val candidates = frozenStageOneTopology.faces.indices.filter { index ->
            if (index == capIndex) return@filter false
            val face = frozenStageOneTopology.faces[index]
            if (face.vertices.size != 4) return@filter false
            val points = face.vertices.map { frozenStageOneTopology.vertices[it] }
            val faceNormal = normal(points) ?: return@filter false
            val directionVector = subtract(center(points), capCenter)
            val length = sqrt(dot(directionVector, directionVector))
            if (!length.isFinite() || length <= 0.0001f) return@filter false
            val direction = Vector3(
                directionVector.x / length,
                directionVector.y / length,
                directionVector.z / length
            )
            dot(capNormal, faceNormal) <= -0.80f &&
                dot(capNormal, direction) <= -0.80f &&
                dot(faceNormal, direction) >= 0.80f
        }
        if (candidates.size != 1) return null

        val oppositeFace = frozenStageOneTopology.faces[candidates.single()]
        val oppositePoints = oppositeFace.vertices.map { frozenStageOneTopology.vertices[it] }
        val oppositeCenter = center(oppositePoints)
        val oppositeNormal = normal(oppositePoints) ?: return null

        // Every corner must cross the plane; a partially crossed or tilted cap
        // cannot commit a tunnel and leaves the original preview untouched.
        for (offset in 0 until 12 step 3) {
            val point = Vector3(
                movingCapFace[offset],
                movingCapFace[offset + 1],
                movingCapFace[offset + 2]
            )
            if (dot(subtract(point, oppositeCenter), oppositeNormal) <= 0.0001f) return null
        }

        val cut = TopologyAwareThroughCut.cutThrough(
            frozenStageOnePositions,
            frozenStageOneTopology,
            frozenCapFace,
            FloatArray(12).also { output ->
                oppositePoints.forEachIndexed { index, point ->
                    output[index * 3] = point.x
                    output[index * 3 + 1] = point.y
                    output[index * 3 + 2] = point.z
                }
            }
        ) ?: return null
        return Result(cut)
    }
}
