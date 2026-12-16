package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Subdivides every quad of one selected mesh as a single connected surface.
 *
 * cutsPerSide=1 creates a 2x2 grid on every source quad. Shared source edges
 * reuse the same interpolated vertices, so adjacent faces cannot develop T-junctions.
 */
object TopologyAwareSubdivide {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val divisionsPerFaceSide: Int
    )

    private data class EdgeSampleKey(val edge: Long, val step: Int)

    private fun edgeKey(a: Int, b: Int): Long {
        val low = minOf(a, b)
        val high = maxOf(a, b)
        return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
    }

    fun subdivide(topology: MeshTopology, cutsPerSide: Int = 1): Result? {
        if (!topology.isValid() || cutsPerSide !in 1..4) return null
        val divisions = cutsPerSide + 1
        if (topology.faces.any { it.vertices.size != 4 }) return null

        val sourceEdgeKeys = topology.edges.map { edgeKey(it.a, it.b) }.toSet()
        val edgeUse = HashMap<Long, Int>()
        topology.faces.forEach { face ->
            face.vertices.indices.forEach { index ->
                val key = edgeKey(face.vertices[index], face.vertices[(index + 1) % 4])
                if (key !in sourceEdgeKeys) return null
                edgeUse[key] = (edgeUse[key] ?: 0) + 1
            }
        }
        // Reject loose or non-manifold edges rather than silently losing topology.
        if (edgeUse.size != topology.edges.size || edgeUse.values.any { it !in 1..2 }) return null

        val vertices = topology.vertices.toMutableList()
        val edgeSamples = HashMap<EdgeSampleKey, Int>()

        fun sampleOnEdge(a: Int, b: Int, step: Int): Int {
            if (step == 0) return a
            if (step == divisions) return b
            val low = minOf(a, b)
            val high = maxOf(a, b)
            val canonicalStep = if (a == low) step else divisions - step
            val key = EdgeSampleKey(edgeKey(a, b), canonicalStep)
            return edgeSamples.getOrPut(key) {
                val start = topology.vertices[low]
                val end = topology.vertices[high]
                val t = canonicalStep.toFloat() / divisions.toFloat()
                vertices.add(
                    Vector3(
                        start.x + (end.x - start.x) * t,
                        start.y + (end.y - start.y) * t,
                        start.z + (end.z - start.z) * t
                    )
                )
                vertices.lastIndex
            }
        }

        val newFaces = ArrayList<MeshFace>(topology.faces.size * divisions * divisions)
        topology.faces.forEachIndexed { faceIndex, face ->
            val ids = face.vertices
            val p = ids.map { topology.vertices[it] }
            val ux = p[1].x - p[0].x
            val uy = p[1].y - p[0].y
            val uz = p[1].z - p[0].z
            val vx = p[2].x - p[0].x
            val vy = p[2].y - p[0].y
            val vz = p[2].z - p[0].z
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            if (sqrt(nx * nx + ny * ny + nz * nz) <= 0.000001f) return null

            val grid = Array(divisions + 1) { IntArray(divisions + 1) }
            for (y in 0..divisions) {
                for (x in 0..divisions) {
                    grid[y][x] = when {
                        x == 0 && y == 0 -> ids[0]
                        x == divisions && y == 0 -> ids[1]
                        x == divisions && y == divisions -> ids[2]
                        x == 0 && y == divisions -> ids[3]
                        y == 0 -> sampleOnEdge(ids[0], ids[1], x)
                        y == divisions -> sampleOnEdge(ids[3], ids[2], x)
                        x == 0 -> sampleOnEdge(ids[0], ids[3], y)
                        x == divisions -> sampleOnEdge(ids[1], ids[2], y)
                        else -> {
                            val u = x.toFloat() / divisions.toFloat()
                            val v = y.toFloat() / divisions.toFloat()
                            val oneMinusU = 1f - u
                            val oneMinusV = 1f - v
                            val point = Vector3(
                                p[0].x * oneMinusU * oneMinusV + p[1].x * u * oneMinusV +
                                    p[2].x * u * v + p[3].x * oneMinusU * v,
                                p[0].y * oneMinusU * oneMinusV + p[1].y * u * oneMinusV +
                                    p[2].y * u * v + p[3].y * oneMinusU * v,
                                p[0].z * oneMinusU * oneMinusV + p[1].z * u * oneMinusV +
                                    p[2].z * u * v + p[3].z * oneMinusU * v
                            )
                            vertices.add(point)
                            vertices.lastIndex
                        }
                    }
                }
            }
            for (y in 0 until divisions) {
                for (x in 0 until divisions) {
                    newFaces += MeshFace(
                        listOf(
                            grid[y][x],
                            grid[y][x + 1],
                            grid[y + 1][x + 1],
                            grid[y + 1][x]
                        )
                    )
                }
            }
        }

        val edgeMap = LinkedHashMap<Long, MeshEdge>()
        newFaces.forEach { face ->
            face.vertices.indices.forEach { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % 4]
                edgeMap.putIfAbsent(edgeKey(a, b), MeshEdge(minOf(a, b), maxOf(a, b)))
            }
        }

        // Every original edge is now represented by a chain of segments.
        val originalBoundarySegments = HashSet<Long>()
        topology.edges.forEach { edge ->
            var previous = edge.a
            for (step in 1..divisions) {
                val next = sampleOnEdge(edge.a, edge.b, step)
                originalBoundarySegments += edgeKey(previous, next)
                previous = next
            }
        }

        val cutMap = LinkedHashMap<Long, MeshEdge>()
        // Preserve all previous permanent cuts, splitting them along their new vertices.
        topology.cutEdges.forEach { edge ->
            var previous = edge.a
            for (step in 1..divisions) {
                val next = sampleOnEdge(edge.a, edge.b, step)
                val key = edgeKey(previous, next)
                cutMap.putIfAbsent(key, MeshEdge(minOf(previous, next), maxOf(previous, next)))
                previous = next
            }
        }
        // Internal subdivision grid is temporary editing metadata, not a
        // permanent extrusion/cut boundary. Smooth can hide it without erasing
        // the true cut boundaries retained above.
        val subdivisionMap = LinkedHashMap<Long, MeshEdge>()
        edgeMap.forEach { (key, edge) ->
            if (key !in originalBoundarySegments) subdivisionMap.putIfAbsent(key, edge)
        }

        val updated = MeshTopology(
            vertices = vertices,
            edges = edgeMap.values.toList(),
            faces = newFaces,
            cutEdges = cutMap.values.toList(),
            subdivisionEdges = subdivisionMap.values.toList(),
            subdivisionLevel = (topology.subdivisionLevel + 1).coerceAtMost(8)
        )
        if (!updated.isValid()) return null

        val renderPositions = ArrayList<Float>(newFaces.size * 18)
        newFaces.forEach { face ->
            val points = face.vertices.map { updated.vertices[it] }
            fun add(point: Vector3) {
                renderPositions += point.x
                renderPositions += point.y
                renderPositions += point.z
            }
            // Two render triangles per quad; the diagonal is never added to topology edges.
            add(points[0]); add(points[1]); add(points[2])
            add(points[0]); add(points[2]); add(points[3])
        }

        return Result(renderPositions.toFloatArray(), updated, divisions)
    }
}
