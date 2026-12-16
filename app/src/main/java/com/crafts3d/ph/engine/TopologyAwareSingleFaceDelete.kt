package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.MeshFace

/**
 * Removes one selected quad cap and opens the surface at that face.
 * The four opening boundary edges are retained as permanent cut outlines.
 * Ambiguous triangle coverage or invalid topology fails closed.
 */
object TopologyAwareSingleFaceDelete {
    data class Result(val positions: FloatArray, val topology: MeshTopology)

    private data class PointKey(val x: Int, val y: Int, val z: Int)
    private fun key(x: Float, y: Float, z: Float) = PointKey(
        kotlin.math.round(x * 100_000f).toInt(),
        kotlin.math.round(y * 100_000f).toInt(),
        kotlin.math.round(z * 100_000f).toInt()
    )
    private fun key(values: FloatArray, offset: Int) =
        key(values[offset], values[offset + 1], values[offset + 2])
    private fun key(point: com.crafts3d.ph.scene.Vector3) = key(point.x, point.y, point.z)

    fun delete(
        source: FloatArray,
        topology: MeshTopology,
        selectedFace: FloatArray
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } || selectedFace.size != 12 ||
            selectedFace.any { !it.isFinite() }
        ) return null

        val selectedKeys = (0 until 12 step 3).map { key(selectedFace, it) }.toSet()
        if (selectedKeys.size != 4) return null
        val faceIndex = topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 &&
                face.vertices.map { key(topology.vertices[it]) }.toSet() == selectedKeys
        }
        if (faceIndex < 0) return null
        val face = topology.faces[faceIndex]

        val removedTriangles = source.indices.step(9).filter { offset ->
            listOf(key(source, offset), key(source, offset + 3), key(source, offset + 6))
                .all { it in selectedKeys }
        }
        if (removedTriangles.size != 2) return null
        val covered = removedTriangles.flatMap { offset ->
            listOf(key(source, offset), key(source, offset + 3), key(source, offset + 6))
        }.toSet()
        if (covered != selectedKeys) return null

        val remainingFaces = topology.faces.toMutableList().also { it.removeAt(faceIndex) }
        if (remainingFaces.isEmpty()) return null
        val usedEdges = remainingFaces.flatMap { polygon ->
            polygon.vertices.indices.map { index ->
                val a = polygon.vertices[index]
                val b = polygon.vertices[(index + 1) % polygon.vertices.size]
                minOf(a, b) to maxOf(a, b)
            }
        }.toSet()
        val edges = topology.edges.filter { (minOf(it.a, it.b) to maxOf(it.a, it.b)) in usedEdges }
            .toMutableList()
        val cutEdges = topology.cutEdges.filter {
            (minOf(it.a, it.b) to maxOf(it.a, it.b)) in usedEdges
        }.toMutableList()
        for (index in face.vertices.indices) {
            val a = face.vertices[index]
            val b = face.vertices[(index + 1) % face.vertices.size]
            if (edges.none { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) {
                edges += MeshEdge(a, b)
            }
            if (cutEdges.none { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) {
                cutEdges += MeshEdge(a, b)
            }
        }
        val updated = MeshTopology(
            vertices = topology.vertices,
            edges = edges,
            faces = remainingFaces,
            cutEdges = cutEdges,
            subdivisionEdges = topology.subdivisionEdges.filter {
                (minOf(it.a, it.b) to maxOf(it.a, it.b)) in usedEdges
            },
            subdivisionLevel = topology.subdivisionLevel
        )
        if (!updated.isValid()) return null

        val removed = removedTriangles.toSet()
        val output = ArrayList<Float>(source.size - removed.size * 9)
        for (offset in source.indices step 9) {
            if (offset !in removed) for (index in 0 until 9) output += source[offset + index]
        }
        return Result(output.toFloatArray(), updated)
    }
}
