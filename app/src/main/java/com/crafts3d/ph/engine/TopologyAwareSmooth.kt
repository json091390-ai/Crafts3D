package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Controlled single-pass-by-default Laplacian smoothing.
 *
 * Shared vertices are represented by shared topology indices. The routine
 * validates that invariant, pins open boundaries, and protects permanent cut
 * edges plus geometric creases before moving any vertex.
 */
object TopologyAwareSmooth {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val passesApplied: Int
    )

    private data class FaceNormal(val x: Float, val y: Float, val z: Float)

    private fun edgeKey(a: Int, b: Int): Long {
        val low = minOf(a, b)
        val high = maxOf(a, b)
        return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
    }

    private fun normalizedNormal(points: List<Vector3>): FaceNormal? {
        if (points.size < 3) return null
        var nx = 0f
        var ny = 0f
        var nz = 0f
        points.indices.forEach { index ->
            val a = points[index]
            val b = points[(index + 1) % points.size]
            nx += (a.y - b.y) * (a.z + b.z)
            ny += (a.z - b.z) * (a.x + b.x)
            nz += (a.x - b.x) * (a.y + b.y)
        }
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (!length.isFinite() || length <= NORMAL_EPSILON) return null
        return FaceNormal(nx / length, ny / length, nz / length)
    }

    private fun dot(a: FaceNormal, b: FaceNormal) =
        a.x * b.x + a.y * b.y + a.z * b.z

    private fun faceAreaIsValid(points: List<Vector3>): Boolean {
        if (points.size < 3) return false
        val origin = points[0]
        var areaX = 0f
        var areaY = 0f
        var areaZ = 0f
        for (index in 1 until points.lastIndex) {
            val a = points[index]
            val b = points[index + 1]
            val ux = a.x - origin.x
            val uy = a.y - origin.y
            val uz = a.z - origin.z
            val vx = b.x - origin.x
            val vy = b.y - origin.y
            val vz = b.z - origin.z
            areaX += uy * vz - uz * vy
            areaY += uz * vx - ux * vz
            areaZ += ux * vy - uy * vx
        }
        val area = sqrt(areaX * areaX + areaY * areaY + areaZ * areaZ)
        return area.isFinite() && area > NORMAL_EPSILON
    }

    fun smooth(
        topology: MeshTopology,
        factor: Float = DEFAULT_FACTOR,
        passes: Int = DEFAULT_PASSES
    ): Result? {
        if (!topology.isValid() || !factor.isFinite() ||
            factor <= 0f || factor > 0.25f || passes !in 1..3
        ) return null

        val edgeUse = HashMap<Long, Int>()
        val edgeFaces = HashMap<Long, MutableList<Int>>()
        val edgeDirections = HashMap<Long, Int>()
        val adjacency = Array(topology.vertices.size) { linkedSetOf<Int>() }
        val faceNormals = ArrayList<FaceNormal>(topology.faces.size)

        topology.edges.forEach { edge ->
            val key = edgeKey(edge.a, edge.b)
            edgeUse[key] = 0
            adjacency[edge.a].add(edge.b)
            adjacency[edge.b].add(edge.a)
        }

        topology.faces.forEachIndexed { faceIndex, face ->
            val points = face.vertices.map { topology.vertices[it] }
            if (!faceAreaIsValid(points)) return null
            faceNormals += normalizedNormal(points) ?: return null
            face.vertices.indices.forEach { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                val key = edgeKey(a, b)
                if (key !in edgeUse) return null
                edgeUse[key] = (edgeUse[key] ?: 0) + 1
                edgeFaces.getOrPut(key) { mutableListOf() }.add(faceIndex)
                // Opposite directions on a shared edge are required for consistent winding.
                edgeDirections[key] = (edgeDirections[key] ?: 0) + if (a < b) 1 else -1
            }
        }

        if (edgeUse.isEmpty() || edgeUse.values.any { it !in 1..2 }) return null
        if (edgeUse.any { (key, count) ->
                count == 2 && edgeDirections[key] != 0
            }
        ) return null

        // A shared surface vertex must be referenced by the same topology index.
        // We deliberately do not merge merely coincident coordinates: separate,
        // overlapping shells can occupy the same position and must not be welded.
        if (topology.faces.any { face -> face.vertices.distinct().size != face.vertices.size }) return null

        val permanentCreases = topology.cutEdges.map { edgeKey(it.a, it.b) }.toHashSet()
        val vertexProtection = FloatArray(topology.vertices.size)
        val boundaryVertices = BooleanArray(topology.vertices.size)

        topology.edges.forEach { edge ->
            val key = edgeKey(edge.a, edge.b)
            val uses = edgeUse[key] ?: return null
            var protection = when {
                uses == 1 -> 1f // open boundary: pin to prevent tears
                key in permanentCreases -> 1f // extrude / through-hole rim
                else -> 0f
            }
            val adjacentFaces = edgeFaces[key].orEmpty()
            if (uses == 2 && key !in permanentCreases) {
                val cosine = dot(faceNormals[adjacentFaces[0]], faceNormals[adjacentFaces[1]])
                    .coerceIn(-1f, 1f)
                val angle = Math.toDegrees(acos(cosine).toDouble()).toFloat()
                // Preserve pronounced geometric creases while allowing gentle corners to soften.
                if (angle >= CREASE_ANGLE_DEGREES) {
                    protection = maxOf(protection, CREASE_PROTECTION)
                }
            }
            if (uses == 1) {
                boundaryVertices[edge.a] = true
                boundaryVertices[edge.b] = true
            }
            vertexProtection[edge.a] = maxOf(vertexProtection[edge.a], protection)
            vertexProtection[edge.b] = maxOf(vertexProtection[edge.b], protection)
        }

        var current = topology.vertices
        repeat(passes) {
            val next = current.toMutableList()
            current.forEachIndexed { index, point ->
                val neighbors = adjacency[index]
                if (neighbors.isEmpty() || boundaryVertices[index]) return@forEachIndexed
                val mobility = (1f - vertexProtection[index]).coerceIn(0f, 1f)
                if (mobility <= 0.001f) return@forEachIndexed

                var x = 0f
                var y = 0f
                var z = 0f
                neighbors.forEach { neighbor ->
                    val value = current[neighbor]
                    x += value.x
                    y += value.y
                    z += value.z
                }
                val inverseCount = 1f / neighbors.size.toFloat()
                val strength = factor * mobility
                next[index] = Vector3(
                    point.x + (x * inverseCount - point.x) * strength,
                    point.y + (y * inverseCount - point.y) * strength,
                    point.z + (z * inverseCount - point.z) * strength
                )
            }
            if (next.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() }) return null

            // Reject any pass that collapses a face or flips its normal/winding.
            topology.faces.forEachIndexed { faceIndex, face ->
                val points = face.vertices.map { next[it] }
                if (!faceAreaIsValid(points)) return null
                val updatedNormal = normalizedNormal(points) ?: return null
                if (dot(faceNormals[faceIndex], updatedNormal) <= MIN_NORMAL_ALIGNMENT) return null
            }
            current = next
        }

        val updatedTopology = topology.copy(vertices = current)
        if (!updatedTopology.isValid()) return null

        val positions = ArrayList<Float>()
        topology.faces.forEach { face ->
            val ids = face.vertices
            for (index in 1 until ids.lastIndex) {
                val a = current[ids[0]]
                val b = current[ids[index]]
                val c = current[ids[index + 1]]
                val abx = b.x - a.x
                val aby = b.y - a.y
                val abz = b.z - a.z
                val acx = c.x - a.x
                val acy = c.y - a.y
                val acz = c.z - a.z
                val nx = aby * acz - abz * acy
                val ny = abz * acx - abx * acz
                val nz = abx * acy - aby * acx
                if (sqrt(nx * nx + ny * ny + nz * nz) <= NORMAL_EPSILON) return null
                positions.addAll(listOf(a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z))
            }
        }
        if (positions.isEmpty() || positions.size > MAX_RENDER_FLOATS) return null
        return Result(positions.toFloatArray(), updatedTopology, passes)
    }

    private const val DEFAULT_FACTOR = 0.18f
    private const val DEFAULT_PASSES = 2
    private const val CREASE_ANGLE_DEGREES = 35f
    private const val CREASE_PROTECTION = 0.82f
    private const val MIN_NORMAL_ALIGNMENT = 0.05f
    private const val NORMAL_EPSILON = 0.000001f
    private const val MAX_RENDER_FLOATS = 900_000
}
