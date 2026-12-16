package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Extrudes a connected or disjoint set of selected quad faces as one operation.
 * Positive distance moves along the face normals; negative distance moves inward.
 * Shared selected vertices are moved once; only perimeter edges receive side walls.
 */
object MultiFaceTopologyAwareExtrude {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val extrudedFaces: List<FloatArray>
    )

    private data class PointKey(val x: Int, val y: Int, val z: Int)

    private fun key(x: Float, y: Float, z: Float) = PointKey(
        kotlin.math.round(x * 100000f).toInt(),
        kotlin.math.round(y * 100000f).toInt(),
        kotlin.math.round(z * 100000f).toInt()
    )

    private fun key(values: FloatArray, index: Int) =
        key(values[index], values[index + 1], values[index + 2])

    private fun key(vertex: Vector3) = key(vertex.x, vertex.y, vertex.z)

    private fun normal(vertices: List<Vector3>): FloatArray? {
        if (vertices.size != 4) return null
        val a = vertices[0]
        val b = vertices[1]
        val c = vertices[2]
        val ux = b.x - a.x
        val uy = b.y - a.y
        val uz = b.z - a.z
        val vx = c.x - a.x
        val vy = c.y - a.y
        val vz = c.z - a.z
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (length <= 0.0001f) return null
        return floatArrayOf(nx / length, ny / length, nz / length)
    }

    fun extrude(
        source: FloatArray,
        topology: MeshTopology,
        selectedFaces: List<FloatArray>,
        distance: Float
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } || selectedFaces.isEmpty() ||
            !distance.isFinite() || kotlin.math.abs(distance) <= 0.000001f
        ) return null

        val selectedFaceIndices = linkedSetOf<Int>()
        selectedFaces.forEach { selected ->
            if (selected.size != 12 || selected.any { !it.isFinite() }) return null
            val selectedKeys = (0 until 12 step 3).map { key(selected, it) }
            if (selectedKeys.toSet().size != 4) return null
            val index = topology.faces.indexOfFirst { face ->
                face.vertices.size == 4 &&
                    face.vertices.map { key(topology.vertices[it]) }.toSet() == selectedKeys.toSet()
            }
            if (index < 0 || !selectedFaceIndices.add(index)) return null
        }

        val selectedTopologyFaces = selectedFaceIndices.map { topology.faces[it] }
        val selectedVertexIds = selectedTopologyFaces.flatMap { it.vertices }.toSortedSet()
        val selectedFaceKeys = selectedTopologyFaces.map { face ->
            face.vertices.map { key(topology.vertices[it]) }.toSet()
        }

        // Every selected quad must correspond to exactly two source triangles.
        val capTriangleOffsets = linkedSetOf<Int>()
        selectedFaceKeys.forEach { faceKeys ->
            val matches = mutableListOf<Int>()
            val covered = linkedSetOf<PointKey>()
            for (offset in source.indices step 9) {
                val triangleKeys = listOf(
                    key(source, offset), key(source, offset + 3), key(source, offset + 6)
                )
                if (triangleKeys.all { it in faceKeys }) {
                    matches += offset
                    covered.addAll(triangleKeys)
                }
            }
            if (matches.size != 2 || covered != faceKeys) return null
            capTriangleOffsets.addAll(matches)
        }

        // Average the normals of selected faces at shared vertices so adjoining
        // selected faces form one continuous extruded cap without duplicate seams.
        val normalSums = mutableMapOf<Int, FloatArray>()
        selectedTopologyFaces.forEach { face ->
            val faceNormal = normal(face.vertices.map { topology.vertices[it] }) ?: return null
            face.vertices.forEach { vertexId ->
                val sum = normalSums.getOrPut(vertexId) { FloatArray(3) }
                for (axis in 0..2) sum[axis] += faceNormal[axis]
            }
        }
        val movedVertexById = mutableMapOf<Int, Int>()
        val movedVertices = mutableListOf<Vector3>()
        selectedVertexIds.forEach { vertexId ->
            val original = topology.vertices[vertexId]
            val sum = normalSums[vertexId] ?: return null
            val length = sqrt(sum[0] * sum[0] + sum[1] * sum[1] + sum[2] * sum[2])
            if (length <= 0.0001f) return null
            val movedId = topology.vertices.size + movedVertices.size
            movedVertexById[vertexId] = movedId
            movedVertices += Vector3(
                original.x + sum[0] / length * distance,
                original.y + sum[1] / length * distance,
                original.z + sum[2] / length * distance
            )
        }

        val out = ArrayList<Float>(source.size + selectedFaces.size * 72)
        for (offset in source.indices step 9) {
            if (offset !in capTriangleOffsets) {
                for (component in 0..8) out += source[offset + component]
            }
        }
        fun appendTriangle(a: Vector3, b: Vector3, c: Vector3) {
            listOf(a, b, c).forEach { out += it.x; out += it.y; out += it.z }
        }
        val movedFaceLoops = mutableListOf<FloatArray>()
        val movedTopologyFaces = mutableListOf<MeshFace>()
        selectedTopologyFaces.forEach { face ->
            val movedIds = face.vertices.map { movedVertexById[it] ?: return null }
            val movedPoints = movedIds.map { movedVertices[it - topology.vertices.size] }
            appendTriangle(movedPoints[0], movedPoints[1], movedPoints[2])
            appendTriangle(movedPoints[0], movedPoints[2], movedPoints[3])
            movedTopologyFaces += MeshFace(movedIds)
            movedFaceLoops += FloatArray(12).also { values ->
                movedPoints.forEachIndexed { index, point ->
                    values[index * 3] = point.x
                    values[index * 3 + 1] = point.y
                    values[index * 3 + 2] = point.z
                }
            }
        }

        // Count selected-face edge incidence. Internal shared edges get no wall.
        val edgeUse = mutableMapOf<Pair<Int, Int>, Int>()
        selectedTopologyFaces.forEach { face ->
            for (index in face.vertices.indices) {
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                val edge = if (a < b) a to b else b to a
                edgeUse[edge] = (edgeUse[edge] ?: 0) + 1
            }
        }

        val vertices = topology.vertices + movedVertices
        val edges = topology.edges.toMutableList()
        val cutEdges = topology.cutEdges.toMutableList()
        fun addEdge(target: MutableList<MeshEdge>, a: Int, b: Int) {
            if (target.none { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) {
                target += MeshEdge(a, b)
            }
        }
        movedVertexById.forEach { (originalId, movedId) ->
            addEdge(edges, originalId, movedId)
        }
        selectedTopologyFaces.forEach { face ->
            val movedIds = face.vertices.map { movedVertexById[it] ?: return null }
            for (index in movedIds.indices) {
                addEdge(edges, movedIds[index], movedIds[(index + 1) % movedIds.size])
            }
        }

        val sideFaces = mutableListOf<MeshFace>()
        edgeUse.filterValues { it == 1 }.keys.forEach { (a, b) ->
            val movedA = movedVertexById[a] ?: return null
            val movedB = movedVertexById[b] ?: return null
            sideFaces += MeshFace(listOf(a, b, movedB, movedA))
            addEdge(edges, a, b)
            addEdge(edges, movedA, movedB)
            addEdge(cutEdges, a, b)
            addEdge(cutEdges, movedA, movedB)
            appendTriangle(topology.vertices[a], topology.vertices[b], vertices[movedB])
            appendTriangle(topology.vertices[a], vertices[movedB], vertices[movedA])
        }

        val faces = topology.faces.filterIndexed { index, _ -> index !in selectedFaceIndices }.toMutableList()
        faces += movedTopologyFaces
        faces += sideFaces
        val updatedTopology = MeshTopology(vertices, edges, faces, cutEdges)
        if (!updatedTopology.isValid()) return null
        return Result(out.toFloatArray(), updatedTopology, movedFaceLoops)
    }
}
