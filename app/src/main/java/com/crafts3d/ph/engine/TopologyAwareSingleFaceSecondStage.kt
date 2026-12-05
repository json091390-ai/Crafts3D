package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Begins the second stage of a single-face extrusion.
 *
 * The first-stage side walls remain at their exact aligned/scaled coordinates.
 * A separate cap loop is created with a tiny inward separation so subsequent
 * component transforms affect only the cap and cannot deform the frozen walls.
 * This is a transient editable preview; the final through-cut is committed by
 * a separate topology operation after the cap reaches the opposite face.
 */
object TopologyAwareSingleFaceSecondStage {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val independentCap: FloatArray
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

    private fun normal(points: List<Vector3>): Vector3? {
        if (points.size != 4) return null
        val a = points[0]
        val b = points[1]
        val c = points[2]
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
        if (!length.isFinite() || length <= 0.0001f) return null
        return Vector3(nx / length, ny / length, nz / length)
    }

    fun begin(
        source: FloatArray,
        topology: MeshTopology,
        selectedCap: FloatArray,
        separation: Float = 0.003f
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } || selectedCap.size != 12 ||
            selectedCap.any { !it.isFinite() } || !separation.isFinite() ||
            separation <= 0.0011f
        ) return null

        val selectedKeys = (0 until 12 step 3).map { key(selectedCap, it) }.toSet()
        if (selectedKeys.size != 4) return null
        val faceIndex = topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 &&
                face.vertices.map { key(topology.vertices[it]) }.toSet() == selectedKeys
        }
        if (faceIndex < 0) return null

        val capFace = topology.faces[faceIndex]
        val capPoints = capFace.vertices.map { topology.vertices[it] }
        val capNormal = normal(capPoints) ?: return null
        val capTriangles = source.indices.step(9).filter { offset ->
            listOf(key(source, offset), key(source, offset + 3), key(source, offset + 6))
                .all { it in selectedKeys }
        }
        if (capTriangles.size != 2) return null
        val covered = capTriangles.flatMap { offset ->
            listOf(key(source, offset), key(source, offset + 3), key(source, offset + 6))
        }.toSet()
        if (covered != selectedKeys) return null

        // The offset is larger than the component-match tolerance, but visually
        // negligible. It prevents a cap transform from matching frozen wall tips.
        val independentPoints = capPoints.map { point ->
            Vector3(
                point.x - capNormal.x * separation,
                point.y - capNormal.y * separation,
                point.z - capNormal.z * separation
            )
        }
        val independentIds = (0..3).map { topology.vertices.size + it }
        // Keep the original stage-one wall rim fixed, but connect it to the
        // independent cap immediately. These four quads are real editable and
        // rendered geometry; their cap-side vertices follow every Gizmo move.
        val output = ArrayList<Float>(source.size + 72)
        for (offset in source.indices step 9) {
            if (offset !in capTriangles) {
                for (index in 0 until 9) output += source[offset + index]
            }
        }
        fun addTriangle(a: Vector3, b: Vector3, c: Vector3) {
            listOf(a, b, c).forEach { point ->
                output += point.x
                output += point.y
                output += point.z
            }
        }
        addTriangle(independentPoints[0], independentPoints[1], independentPoints[2])
        addTriangle(independentPoints[0], independentPoints[2], independentPoints[3])

        val edges = topology.edges.toMutableList()
        val cutEdges = topology.cutEdges.toMutableList()
        fun addEdge(target: MutableList<MeshEdge>, a: Int, b: Int) {
            if (target.none { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) {
                target += MeshEdge(a, b)
            }
        }
        val faces = topology.faces.toMutableList()
        faces.removeAt(faceIndex)
        faces += MeshFace(independentIds)
        for (index in 0..3) {
            val next = (index + 1) % 4
            addEdge(edges, independentIds[index], independentIds[next])
            addEdge(cutEdges, independentIds[index], independentIds[next])
            addEdge(edges, capFace.vertices[index], independentIds[index])
            faces += MeshFace(listOf(
                capFace.vertices[index],
                capFace.vertices[next],
                independentIds[next],
                independentIds[index]
            ))
            // Same winding as the connected walls created by first-stage Extrude.
            addTriangle(capPoints[index], capPoints[next], independentPoints[next])
            addTriangle(capPoints[index], independentPoints[next], independentPoints[index])
        }
        val updated = MeshTopology(
            vertices = topology.vertices + independentPoints,
            edges = edges,
            faces = faces,
            cutEdges = cutEdges,
            subdivisionEdges = topology.subdivisionEdges,
            subdivisionLevel = topology.subdivisionLevel
        )
        if (!updated.isValid()) return null
        if (!MeshTopologyIntegrity.inspect(updated).isValidClosedSurface) return null

        val cap = FloatArray(12)
        independentPoints.forEachIndexed { index, point ->
            cap[index * 3] = point.x
            cap[index * 3 + 1] = point.y
            cap[index * 3 + 2] = point.z
        }
        return Result(output.toFloatArray(), updated, cap)
    }
}
