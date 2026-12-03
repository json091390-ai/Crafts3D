package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Opens a real tunnel between two opposing quad faces.
 *
 * The selected caps are replaced by inset annular face rings and four connected
 * tunnel walls. Keeping the rings is essential: directly joining the original
 * outer face boundaries would overlap the object's existing side surfaces.
 * Ambiguous, non-manifold, or degenerate input fails closed.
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

        // Inset each opening toward its face center. The bevelled transition
        // keeps tunnel walls clear of the object's existing side surfaces.
        val insetFactor = 0.65f
        fun inset(points: List<Vector3>): List<Vector3> {
            val c = center(points)
            return points.map { point ->
                Vector3(
                    c.x + (point.x - c.x) * insetFactor,
                    c.y + (point.y - c.y) * insetFactor,
                    c.z + (point.z - c.z) * insetFactor
                )
            }
        }
        // Pull the inset loops slightly into the tunnel so the opening
        // transition is a bevel, not a flat coplanar square frame.
        val bevelDepth = distance * 0.08f
        val firstInner = inset(firstPoints).map { point ->
            Vector3(
                point.x + direction.x * bevelDepth,
                point.y + direction.y * bevelDepth,
                point.z + direction.z * bevelDepth
            )
        }
        val secondInner = inset(secondPoints).map { point ->
            Vector3(
                point.x - direction.x * bevelDepth,
                point.y - direction.y * bevelDepth,
                point.z - direction.z * bevelDepth
            )
        }
        if (triangleAreaTwice(firstInner[0], firstInner[1], firstInner[2]) <= 0.00001f ||
            triangleAreaTwice(firstInner[0], firstInner[2], firstInner[3]) <= 0.00001f ||
            triangleAreaTwice(secondInner[0], secondInner[1], secondInner[2]) <= 0.00001f ||
            triangleAreaTwice(secondInner[0], secondInner[2], secondInner[3]) <= 0.00001f
        ) return null

        val output = ArrayList<Float>(source.size + 180)
        for (offset in source.indices step 9) {
            if (offset !in removed) for (index in 0 until 9) output += source[offset + index]
        }

        val vertices = topology.vertices + firstInner + secondInner
        val firstInnerIds = (0..3).map { topology.vertices.size + it }
        val secondInnerIds = (0..3).map { topology.vertices.size + 4 + it }
        val edges = topology.edges.toMutableList()
        val cutEdges = topology.cutEdges.toMutableList()
        fun addEdge(target: MutableList<MeshEdge>, a: Int, b: Int) {
            if (target.none { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) {
                target += MeshEdge(a, b)
            }
        }

        val addedFaces = mutableListOf<MeshFace>()

        fun addQuad(ids: List<Int>, points: List<Vector3>) : Boolean {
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

        // Annular rings around both openings; preserve each original face winding.
        for (index in 0..3) {
            val next = (index + 1) % 4
            if (!addQuad(
                    listOf(firstFace.vertices[index], firstFace.vertices[next], firstInnerIds[next], firstInnerIds[index]),
                    listOf(firstPoints[index], firstPoints[next], firstInner[next], firstInner[index])
                )
            ) return null
            if (!addQuad(
                    listOf(secondFace.vertices[index], secondFace.vertices[next], secondInnerIds[next], secondInnerIds[index]),
                    listOf(secondPoints[index], secondPoints[next], secondInner[next], secondInner[index])
                )
            ) return null
        }

        // Tunnel walls join the corresponding inner loops. Their winding follows
        // the existing face loops, so every shared edge has opposite orientation.
        for (index in 0..3) {
            val next = (index + 1) % 4
            val mapped = mapping[index]
            val mappedNext = mapping[next]
            if (!addQuad(
                    listOf(firstInnerIds[index], firstInnerIds[next], secondInnerIds[mappedNext], secondInnerIds[mapped]),
                    listOf(firstInner[index], firstInner[next], secondInner[mappedNext], secondInner[mapped])
                )
            ) return null
        }

        // Permanent cut outlines belong to the actual inner openings, not the
        // temporary triangulation diagonals or the original outer face perimeter.
        for (index in 0..3) {
            val next = (index + 1) % 4
            addEdge(cutEdges, firstInnerIds[index], firstInnerIds[next])
            addEdge(cutEdges, secondInnerIds[index], secondInnerIds[next])
        }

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
            firstOpening = faceArray(firstInner),
            secondOpening = faceArray(secondInner)
        )
    }
}
