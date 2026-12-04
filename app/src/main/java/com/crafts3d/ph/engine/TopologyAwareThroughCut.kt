package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Opens the complete dual-face solid between two opposing quad faces.
 *
 * Both selected caps are removed and the tunnel walls connect directly to the
 * original locked-face perimeter loops. No inset, inner cap, or smaller center
 * opening is introduced. Ambiguous, non-manifold, or degenerate input fails closed.
 */
object TopologyAwareThroughCut {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val firstOpening: FloatArray,
        val secondOpening: FloatArray
    )

    private data class PointKey(val x: Int, val y: Int, val z: Int)

    private fun key(point: Vector3) = PointKey(
        kotlin.math.round(point.x * 100_000f).toInt(),
        kotlin.math.round(point.y * 100_000f).toInt(),
        kotlin.math.round(point.z * 100_000f).toInt()
    )

    private fun key(values: FloatArray, offset: Int) = PointKey(
        kotlin.math.round(values[offset] * 100_000f).toInt(),
        kotlin.math.round(values[offset + 1] * 100_000f).toInt(),
        kotlin.math.round(values[offset + 2] * 100_000f).toInt()
    )

    private fun faceArray(points: List<Vector3>) = FloatArray(points.size * 3).also { out ->
        points.forEachIndexed { index, point ->
            out[index * 3] = point.x
            out[index * 3 + 1] = point.y
            out[index * 3 + 2] = point.z
        }
    }

    private fun center(points: List<Vector3>): Vector3 {
        val count = points.size.toFloat()
        return Vector3(
            points.sumOf { it.x.toDouble() }.toFloat() / count,
            points.sumOf { it.y.toDouble() }.toFloat() / count,
            points.sumOf { it.z.toDouble() }.toFloat() / count
        )
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z

    private fun subtract(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun normal(points: List<Vector3>): Vector3? {
        if (points.size < 3) return null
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

    private fun triangleAreaTwice(a: Vector3, b: Vector3, c: Vector3): Float {
        val u = subtract(b, a)
        val v = subtract(c, a)
        val cross = Vector3(
            u.y * v.z - u.z * v.y,
            u.z * v.x - u.x * v.z,
            u.x * v.y - u.y * v.x
        )
        return sqrt(dot(cross, cross))
    }

    private fun findFaceIndex(topology: MeshTopology, selected: FloatArray): Int {
        if (selected.size != 12 || selected.any { !it.isFinite() }) return -1
        val selectedKeys = (0 until 12 step 3).map { key(selected, it) }.toSet()
        if (selectedKeys.size != 4) return -1
        return topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 && face.vertices.map { key(topology.vertices[it]) }.toSet() == selectedKeys
        }
    }

    private fun findCapTriangles(source: FloatArray, points: List<Vector3>): List<Int>? {
        val selectedKeys = points.map { key(it) }.toSet()
        val starts = source.indices.step(9).filter { offset ->
            listOf(key(source, offset), key(source, offset + 3), key(source, offset + 6))
                .all { it in selectedKeys }
        }
        if (starts.size != 2) return null
        val covered = starts.flatMap { offset ->
            listOf(key(source, offset), key(source, offset + 3), key(source, offset + 6))
        }.toSet()
        return starts.takeIf { covered == selectedKeys }
    }

    /**
     * Map corresponding corners by minimizing tangential distance. The axial
     * separation is deliberately excluded so parallel faces cannot tie on it.
     */
    private fun correspondence(first: List<Vector3>, second: List<Vector3>, axis: Vector3): List<Int>? {
        var best: List<Int>? = null
        var bestScore = Double.POSITIVE_INFINITY
        for (orientation in listOf(1, -1)) {
            for (start in 0..3) {
                val candidate = (0..3).map { Math.floorMod(start + orientation * it, 4) }
                val score = (0..3).sumOf { index ->
                    val delta = subtract(first[index], second[candidate[index]])
                    val axial = dot(delta, axis)
                    val tangent = Vector3(
                        delta.x - axis.x * axial,
                        delta.y - axis.y * axial,
                        delta.z - axis.z * axial
                    )
                    dot(tangent, tangent).toDouble()
                }
                if (score < bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
        }
        return best?.takeIf { bestScore.isFinite() }
    }

    private fun hasOnlyNonDegenerateTriangles(source: FloatArray): Boolean {
        for (offset in source.indices step 9) {
            val ax = source[offset + 3] - source[offset]
            val ay = source[offset + 4] - source[offset + 1]
            val az = source[offset + 5] - source[offset + 2]
            val bx = source[offset + 6] - source[offset]
            val by = source[offset + 7] - source[offset + 1]
            val bz = source[offset + 8] - source[offset + 2]
            val nx = ay * bz - az * by
            val ny = az * bx - ax * bz
            val nz = ax * by - ay * bx
            val areaTwice = sqrt(nx * nx + ny * ny + nz * nz)
            if (!areaTwice.isFinite() || areaTwice <= 0.00001f) return false
        }
        return true
    }

    fun cutThrough(
        source: FloatArray,
        topology: MeshTopology,
        firstSelectedFace: FloatArray,
        secondSelectedFace: FloatArray
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } ||
            firstSelectedFace.size != 12 || secondSelectedFace.size != 12 ||
            firstSelectedFace.any { !it.isFinite() } || secondSelectedFace.any { !it.isFinite() } ||
            !hasOnlyNonDegenerateTriangles(source) ||
            !MeshTopologyIntegrity.inspect(topology).isValidClosedSurface
        ) return null

        val firstIndex = findFaceIndex(topology, firstSelectedFace)
        val secondIndex = findFaceIndex(topology, secondSelectedFace)
        if (firstIndex < 0 || secondIndex < 0 || firstIndex == secondIndex) return null

        val firstFace = topology.faces[firstIndex]
        val secondFace = topology.faces[secondIndex]
        val firstPoints = firstFace.vertices.map { topology.vertices[it] }
        val secondPoints = secondFace.vertices.map { topology.vertices[it] }
        val firstNormal = normal(firstPoints) ?: return null
        val secondNormal = normal(secondPoints) ?: return null
        val firstCenter = center(firstPoints)
        val secondCenter = center(secondPoints)
        val directionVector = subtract(secondCenter, firstCenter)
        val distance = sqrt(dot(directionVector, directionVector))
        if (!distance.isFinite() || distance <= 0.0001f) return null
        val direction = Vector3(
            directionVector.x / distance,
            directionVector.y / distance,
            directionVector.z / distance
        )
        if (dot(firstNormal, secondNormal) > -0.80f ||
            dot(firstNormal, direction) > -0.80f ||
            dot(secondNormal, direction) < 0.80f
        ) return null

        val mapping = correspondence(firstPoints, secondPoints, direction) ?: return null
        val firstCaps = findCapTriangles(source, firstPoints) ?: return null
        val secondCaps = findCapTriangles(source, secondPoints) ?: return null
        if ((firstCaps + secondCaps).distinct().size != 4) return null
        val removed = (firstCaps + secondCaps).toSet()

        // The locked face boundaries are the actual opening boundaries.
        // Use their existing topology vertices directly: adding inset loops
        // would leave an unwanted annular cap and shrink the opening.
        val firstBoundaryIds = firstFace.vertices
        val secondBoundaryIds = secondFace.vertices
        val output = ArrayList<Float>(source.size + 36)
        for (offset in source.indices step 9) {
            if (offset !in removed) for (index in 0 until 9) output += source[offset + index]
        }

        val edges = topology.edges.toMutableList()
        val cutEdges = topology.cutEdges.toMutableList()
        fun addEdge(target: MutableList<MeshEdge>, a: Int, b: Int) {
            if (target.none { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) {
                target += MeshEdge(a, b)
            }
        }

        val addedFaces = mutableListOf<MeshFace>()

        fun addQuad(ids: List<Int>, points: List<Vector3>): Boolean {
            if (ids.size != 4 || points.size != 4 ||
                triangleAreaTwice(points[0], points[1], points[2]) <= 0.00001f ||
                triangleAreaTwice(points[0], points[2], points[3]) <= 0.00001f
            ) return false
            addedFaces += MeshFace(ids)
            listOf(points[0], points[1], points[2], points[0], points[2], points[3]).forEach { point ->
                output += point.x; output += point.y; output += point.z
            }
            for (index in 0..3) addEdge(edges, ids[index], ids[(index + 1) % 4])
            return true
        }

        // Four full-width tunnel walls replace both caps. Their boundary edges
        // share the original face perimeter exactly, so no center cap remains.
        for (index in 0..3) {
            val next = (index + 1) % 4
            val mapped = mapping[index]
            val mappedNext = mapping[next]
            if (!addQuad(
                    listOf(
                        firstBoundaryIds[index],
                        firstBoundaryIds[next],
                        secondBoundaryIds[mappedNext],
                        secondBoundaryIds[mapped]
                    ),
                    listOf(
                        firstPoints[index],
                        firstPoints[next],
                        secondPoints[mappedNext],
                        secondPoints[mapped]
                    )
                )
            ) return null
        }

        // Keep permanent black cut outlines on the exact opening boundaries.
        for (index in 0..3) {
            val next = (index + 1) % 4
            addEdge(cutEdges, firstBoundaryIds[index], firstBoundaryIds[next])
            addEdge(cutEdges, secondBoundaryIds[index], secondBoundaryIds[next])
        }

        val vertices = topology.vertices
        val faces = topology.faces.toMutableList()
        faces.removeAt(maxOf(firstIndex, secondIndex))
        faces.removeAt(minOf(firstIndex, secondIndex))
        faces += addedFaces
        val updated = MeshTopology(
            vertices = vertices,
            edges = edges,
            faces = faces,
            cutEdges = cutEdges,
            subdivisionEdges = topology.subdivisionEdges
        )
        if (!MeshTopologyIntegrity.inspect(updated).isValidClosedSurface) return null

        return Result(
            positions = output.toFloatArray(),
            topology = updated,
            firstOpening = faceArray(firstPoints),
            secondOpening = faceArray(secondPoints)
        )
    }
}
