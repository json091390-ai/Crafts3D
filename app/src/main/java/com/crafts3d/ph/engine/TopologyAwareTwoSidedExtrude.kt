package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Moves a locked pair of opposing quad faces inward by the same safe depth.
 * Both original caps are replaced with inward caps and cavity side walls.
 * The operation is atomic: ambiguous source triangles or invalid topology fail closed.
 */
object TopologyAwareTwoSidedExtrude {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val firstFace: FloatArray,
        val secondFace: FloatArray,
        val appliedDepth: Float
    )

    private data class PointKey(val x: Int, val y: Int, val z: Int)

    private fun key(x: Float, y: Float, z: Float) = PointKey(
        kotlin.math.round(x * 100_000f).toInt(),
        kotlin.math.round(y * 100_000f).toInt(),
        kotlin.math.round(z * 100_000f).toInt()
    )

    private fun key(values: FloatArray, offset: Int) =
        key(values[offset], values[offset + 1], values[offset + 2])

    private fun key(point: Vector3) = key(point.x, point.y, point.z)

    private fun facePoints(topology: MeshTopology, face: MeshFace) =
        face.vertices.map { topology.vertices[it] }

    private fun faceArray(points: List<Vector3>) = FloatArray(12).also { out ->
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

    private fun normal(points: List<Vector3>): Vector3? {
        if (points.size != 4) return null
        val a = points[0]
        val b = points[1]
        val c = points[2]
        val ux = b.x - a.x; val uy = b.y - a.y; val uz = b.z - a.z
        val vx = c.x - a.x; val vy = c.y - a.y; val vz = c.z - a.z
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (length <= 0.0001f) return null
        return Vector3(nx / length, ny / length, nz / length)
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z

    private fun normalized(vector: Vector3): Vector3? {
        val length = sqrt(dot(vector, vector))
        return if (length <= 0.0001f) null else Vector3(vector.x / length, vector.y / length, vector.z / length)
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

    fun extrude(
        source: FloatArray,
        topology: MeshTopology,
        firstSelectedFace: FloatArray,
        secondSelectedFace: FloatArray,
        requestedDepth: Float
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } ||
            firstSelectedFace.size != 12 || secondSelectedFace.size != 12 ||
            firstSelectedFace.any { !it.isFinite() } || secondSelectedFace.any { !it.isFinite() } ||
            !requestedDepth.isFinite() || abs(requestedDepth) <= 0.0001f ||
            !hasOnlyNonDegenerateTriangles(source) ||
            !MeshTopologyIntegrity.inspect(topology).isValidClosedSurface
        ) return null

        fun findFaceIndex(selected: FloatArray): Int {
            val selectedKeys = (0 until 12 step 3).map { key(selected, it) }.toSet()
            if (selectedKeys.size != 4) return -1
            return topology.faces.indexOfFirst { face ->
                face.vertices.size == 4 && face.vertices.map { key(topology.vertices[it]) }.toSet() == selectedKeys
            }
        }

        val firstIndex = findFaceIndex(firstSelectedFace)
        val secondIndex = findFaceIndex(secondSelectedFace)
        if (firstIndex < 0 || secondIndex < 0 || firstIndex == secondIndex) return null

        val first = topology.faces[firstIndex]
        val second = topology.faces[secondIndex]
        val firstPoints = facePoints(topology, first)
        val secondPoints = facePoints(topology, second)
        val firstNormal = normal(firstPoints) ?: return null
        val secondNormal = normal(secondPoints) ?: return null
        val firstCenter = center(firstPoints)
        val secondCenter = center(secondPoints)
        val directionVector = Vector3(
            secondCenter.x - firstCenter.x,
            secondCenter.y - firstCenter.y,
            secondCenter.z - firstCenter.z
        )
        val centerDistance = sqrt(dot(directionVector, directionVector))
        val direction = normalized(directionVector) ?: return null

        // Revalidate the lock at geometry level; reject adjacent, skew, or degenerate faces.
        if (dot(firstNormal, secondNormal) > -0.80f ||
            dot(firstNormal, direction) > -0.80f ||
            dot(secondNormal, direction) < 0.80f
        ) return null

        // Do not clamp at the center or at the opposing cap. The paired caps
        // are allowed to pass through one another; Face Delete later rebuilds
        // the final tunnel from the saved pre-inward mesh baseline.
        val depth = requestedDepth
        if (abs(depth) <= 0.0001f) return null

        fun moveInward(points: List<Vector3>, faceNormal: Vector3) = points.map { point ->
            Vector3(
                point.x - faceNormal.x * depth,
                point.y - faceNormal.y * depth,
                point.z - faceNormal.z * depth
            )
        }

        val movedFirst = moveInward(firstPoints, firstNormal)
        val movedSecond = moveInward(secondPoints, secondNormal)

        fun findCapTriangles(facePoints: List<Vector3>): List<Int>? {
            val selectedKeys = facePoints.map { key(it) }.toSet()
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

        val firstCaps = findCapTriangles(firstPoints) ?: return null
        val secondCaps = findCapTriangles(secondPoints) ?: return null
        if ((firstCaps + secondCaps).distinct().size != 4) return null
        val removedCaps = (firstCaps + secondCaps).toSet()

        val output = ArrayList<Float>(source.size + 144)
        for (offset in source.indices step 9) {
            if (offset !in removedCaps) {
                for (index in 0 until 9) output += source[offset + index]
            }
        }

        fun addTriangle(points: List<Vector3>, a: Int, b: Int, c: Int) {
            listOf(points[a], points[b], points[c]).forEach { point ->
                output += point.x; output += point.y; output += point.z
            }
        }

        fun addCapAndWalls(original: List<Vector3>, moved: List<Vector3>) {
            val combined = original + moved
            addTriangle(moved, 0, 1, 2)
            addTriangle(moved, 0, 2, 3)
            for (index in 0..3) {
                val next = (index + 1) % 4
                addTriangle(combined, index, next, next + 4)
                addTriangle(combined, index, next + 4, index + 4)
            }
        }
        addCapAndWalls(firstPoints, movedFirst)
        addCapAndWalls(secondPoints, movedSecond)

        val vertices = topology.vertices + movedFirst + movedSecond
        val edges = topology.edges.toMutableList()
        val cutEdges = topology.cutEdges.toMutableList()
        fun addEdge(target: MutableList<MeshEdge>, a: Int, b: Int) {
            if (target.none { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) {
                target += MeshEdge(a, b)
            }
        }

        val firstMovedIds = (0..3).map { topology.vertices.size + it }
        val secondMovedIds = (0..3).map { topology.vertices.size + 4 + it }
        val faceData = listOf(first.vertices to firstMovedIds, second.vertices to secondMovedIds)
        faceData.forEach { (originalIds, movedIds) ->
            for (index in 0..3) {
                val next = (index + 1) % 4
                addEdge(edges, originalIds[index], movedIds[index])
                addEdge(edges, movedIds[index], movedIds[next])
                addEdge(cutEdges, originalIds[index], originalIds[next])
                addEdge(cutEdges, movedIds[index], movedIds[next])
            }
        }

        val faces = topology.faces.toMutableList()
        faces.removeAt(maxOf(firstIndex, secondIndex))
        faces.removeAt(minOf(firstIndex, secondIndex))
        faceData.forEach { (originalIds, movedIds) ->
            faces += MeshFace(movedIds)
            for (index in 0..3) {
                val next = (index + 1) % 4
                faces += MeshFace(listOf(originalIds[index], originalIds[next], movedIds[next], movedIds[index]))
            }
        }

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
            firstFace = faceArray(movedFirst),
            secondFace = faceArray(movedSecond),
            appliedDepth = depth
        )
    }
}
