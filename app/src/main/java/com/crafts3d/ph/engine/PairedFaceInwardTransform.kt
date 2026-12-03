package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Moves two locked opposing quad caps toward one another by the same signed
 * distance. Positive values pull inward; negative values move them outward.
 *
 * There is intentionally no midpoint clamp: the caps may pass through the
 * center and continue toward the opposite ends. The caller keeps a pre-pull
 * snapshot for the final clean through-cut, so the temporary stretched walls
 * are never used as the source of the finished tunnel.
 */
object PairedFaceInwardTransform {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val firstFace: FloatArray,
        val secondFace: FloatArray,
        val appliedDistance: Float
    )

    private data class PointKey(val x: Int, val y: Int, val z: Int)

    private fun key(x: Float, y: Float, z: Float) = PointKey(
        kotlin.math.round(x * 100_000f).toInt(),
        kotlin.math.round(y * 100_000f).toInt(),
        kotlin.math.round(z * 100_000f).toInt()
    )

    private fun key(point: Vector3) = key(point.x, point.y, point.z)

    private fun key(values: FloatArray, offset: Int) =
        key(values[offset], values[offset + 1], values[offset + 2])

    private fun center(points: List<Vector3>): Vector3 {
        val count = points.size.toFloat()
        return Vector3(
            points.sumOf { it.x.toDouble() }.toFloat() / count,
            points.sumOf { it.y.toDouble() }.toFloat() / count,
            points.sumOf { it.z.toDouble() }.toFloat() / count
        )
    }

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun dot(a: Vector3, b: Vector3) =
        a.x * b.x + a.y * b.y + a.z * b.z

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
        val selectedKeys = (0 until 12 step 3).map { key(selected, it) }.toSet()
        if (selectedKeys.size != 4) return -1
        return topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 &&
                face.vertices.map { key(topology.vertices[it]) }.toSet() == selectedKeys
        }
    }

    private fun faceArray(points: List<Vector3>) = FloatArray(12).also { out ->
        points.forEachIndexed { index, point ->
            out[index * 3] = point.x
            out[index * 3 + 1] = point.y
            out[index * 3 + 2] = point.z
        }
    }

    fun move(
        source: FloatArray,
        topology: MeshTopology,
        firstSelectedFace: FloatArray,
        secondSelectedFace: FloatArray,
        signedDistance: Float
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } ||
            !MeshTopologyIntegrity.inspect(topology).isValidClosedSurface ||
            !signedDistance.isFinite() || abs(signedDistance) <= 0.000001f
        ) return null

        val firstIndex = faceIndex(topology, firstSelectedFace)
        val secondIndex = faceIndex(topology, secondSelectedFace)
        if (firstIndex < 0 || secondIndex < 0 || firstIndex == secondIndex) return null

        val firstFace = topology.faces[firstIndex]
        val secondFace = topology.faces[secondIndex]
        val firstPoints = firstFace.vertices.map { topology.vertices[it] }
        val secondPoints = secondFace.vertices.map { topology.vertices[it] }
        val firstNormal = normal(firstPoints) ?: return null
        val secondNormal = normal(secondPoints) ?: return null
        if (dot(firstNormal, secondNormal) > -0.80f) return null

        val firstCenter = center(firstPoints)
        val secondCenter = center(secondPoints)
        val direction = subtract(secondCenter, firstCenter)
        val gap = sqrt(dot(direction, direction))
        if (!gap.isFinite() || gap <= 0.0001f) return null
        val axis = Vector3(direction.x / gap, direction.y / gap, direction.z / gap)
        if (abs(dot(firstNormal, axis)) < 0.80f ||
            abs(dot(secondNormal, axis)) < 0.80f
        ) return null

        val firstKeys = firstPoints.map { key(it) }.toSet()
        val secondKeys = secondPoints.map { key(it) }.toSet()
        if (firstKeys.size != 4 || secondKeys.size != 4 || firstKeys.intersect(secondKeys).isNotEmpty()) return null

        fun moved(point: Vector3, first: Boolean): Vector3 {
            val sign = if (first) 1f else -1f
            return Vector3(
                point.x + axis.x * signedDistance * sign,
                point.y + axis.y * signedDistance * sign,
                point.z + axis.z * signedDistance * sign
            )
        }

        val replacements = HashMap<PointKey, Vector3>(8)
        firstPoints.forEach { replacements[key(it)] = moved(it, true) }
        secondPoints.forEach { replacements[key(it)] = moved(it, false) }

        val updatedPositions = source.copyOf()
        for (offset in updatedPositions.indices step 3) {
            val replacement = replacements[key(source, offset)] ?: continue
            updatedPositions[offset] = replacement.x
            updatedPositions[offset + 1] = replacement.y
            updatedPositions[offset + 2] = replacement.z
        }

        val updatedVertices = topology.vertices.map { vertex ->
            replacements[key(vertex)] ?: vertex
        }
        val updatedTopology = topology.copy(vertices = updatedVertices)
        if (!updatedTopology.isValid()) return null

        val updatedFirst = firstPoints.map { moved(it, true) }
        val updatedSecond = secondPoints.map { moved(it, false) }
        return Result(
            positions = updatedPositions,
            topology = updatedTopology,
            firstFace = faceArray(updatedFirst),
            secondFace = faceArray(updatedSecond),
            appliedDistance = signedDistance
        )
    }
}
