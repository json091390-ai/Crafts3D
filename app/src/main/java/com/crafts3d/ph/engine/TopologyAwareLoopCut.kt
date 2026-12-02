package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs

/**
 * Inserts one centered quad loop cut through a connected strip of quad faces.
 * The cut starts on the selected quad and propagates across opposite edges.
 * Unsupported/non-manifold topology is rejected before a result is returned.
 */
object TopologyAwareLoopCut {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val splitFaceCount: Int
    )

    private data class Pending(val faceIndex: Int, val incomingEdgeKey: Long?, val incomingVertex: Int?)
    private fun edgeKey(a: Int, b: Int): Long {
        val low = minOf(a, b)
        val high = maxOf(a, b)
        return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
    }

    private fun samePoint(a: Vector3, b: Vector3, epsilon: Float = 0.0001f) =
        abs(a.x - b.x) <= epsilon && abs(a.y - b.y) <= epsilon && abs(a.z - b.z) <= epsilon

    fun cut(
        source: FloatArray,
        topology: MeshTopology,
        selectedFace: FloatArray,
        position: Float = 0.5f
    ): Result? {
        if (!topology.isValid() || topology.faces.isEmpty() ||
            topology.faces.any { it.vertices.size != 4 } ||
            source.size < 18 || source.size % 9 != 0 || source.any { !it.isFinite() } ||
            selectedFace.size != 12 || selectedFace.any { !it.isFinite() } ||
            !position.isFinite() || position !in 0.05f..0.95f
        ) return null

        val expectedRenderSize = topology.faces.size * 18
        if (source.size != expectedRenderSize) return null

        val selected = (0 until 12 step 3).map { i ->
            Vector3(selectedFace[i], selectedFace[i + 1], selectedFace[i + 2])
        }
        val selectedIndex = topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 &&
                face.vertices.map { topology.vertices[it] }.all { point -> selected.any { samePoint(it, point) } } &&
                selected.all { point -> face.vertices.any { samePoint(topology.vertices[it], point) } }
        }
        if (selectedIndex < 0) return null

        val adjacency = HashMap<Long, MutableList<Int>>()
        topology.faces.forEachIndexed { faceIndex, face ->
            face.vertices.indices.forEach { i ->
                val key = edgeKey(face.vertices[i], face.vertices[(i + 1) % 4])
                adjacency.getOrPut(key) { mutableListOf() }.add(faceIndex)
            }
        }
        if (adjacency.values.any { it.size !in 1..2 }) return null
        if (topology.edges.size != adjacency.size || topology.edges.any { edgeKey(it.a, it.b) !in adjacency }) return null

        val vertices = topology.vertices.toMutableList()
        val splitVertices = HashMap<Long, Int>()
        val splitFaces = LinkedHashMap<Int, Pair<Int, Int>>()
        val pending = ArrayDeque<Pending>()
        pending.addLast(Pending(selectedIndex, null, null))

        fun pointOnEdge(aId: Int, bId: Int, t: Float): Vector3 {
            val a = vertices[aId]
            val b = vertices[bId]
            return Vector3(
                a.x + (b.x - a.x) * t,
                a.y + (b.y - a.y) * t,
                a.z + (b.z - a.z) * t
            )
        }

        fun getOrCreateSplit(a: Int, b: Int, tFromA: Float): Int? {
            if (!tFromA.isFinite() || tFromA <= 0.0001f || tFromA >= 0.9999f) return null
            val key = edgeKey(a, b)
            val canonicalT = if (a < b) tFromA else 1f - tFromA
            val candidate = pointOnEdge(if (a < b) a else b, if (a < b) b else a, canonicalT)
            val existing = splitVertices[key]
            if (existing != null) return if (samePoint(vertices[existing], candidate)) existing else null
            vertices.add(candidate)
            return vertices.lastIndex.also { splitVertices[key] = it }
        }

        var processedCount = 0
        while (pending.isNotEmpty()) {
            val task = pending.removeFirst()
            val face = topology.faces[task.faceIndex]
            val ids = face.vertices
            if (task.faceIndex in splitFaces) {
                val incomingKey = task.incomingEdgeKey ?: continue
                val expectedVertex = task.incomingVertex ?: return null
                if (splitVertices[incomingKey] != expectedVertex) return null
                continue
            }

            val entryIndex: Int
            val entryVertex: Int
            val entryT: Float
            if (task.incomingEdgeKey == null) {
                entryIndex = 0
                entryT = position
                entryVertex = getOrCreateSplit(ids[0], ids[1], entryT) ?: return null
            } else {
                entryIndex = ids.indices.firstOrNull { i ->
                    edgeKey(ids[i], ids[(i + 1) % 4]) == task.incomingEdgeKey
                } ?: return null
                entryVertex = task.incomingVertex ?: return null
                val a = vertices[ids[entryIndex]]
                val b = vertices[ids[(entryIndex + 1) % 4]]
                val p = vertices[entryVertex]
                val dx = b.x - a.x; val dy = b.y - a.y; val dz = b.z - a.z
                val length2 = dx * dx + dy * dy + dz * dz
                if (length2 <= 0.000001f) return null
                entryT = ((p.x - a.x) * dx + (p.y - a.y) * dy + (p.z - a.z) * dz) / length2
                if (entryT !in 0.0001f..0.9999f || !samePoint(pointOnEdge(ids[entryIndex], ids[(entryIndex + 1) % 4], entryT), p)) return null
            }

            val exitIndex = (entryIndex + 2) % 4
            val exitVertex = getOrCreateSplit(
                ids[exitIndex],
                ids[(exitIndex + 1) % 4],
                1f - entryT
            ) ?: return null

            // Store the two cut points by the two perimeter edges crossed by this face.
            splitFaces[task.faceIndex] = entryVertex to exitVertex
            processedCount++

            for (edgeIndex in listOf(entryIndex, exitIndex)) {
                val a = ids[edgeIndex]
                val b = ids[(edgeIndex + 1) % 4]
                val key = edgeKey(a, b)
                val neighbor = adjacency[key].orEmpty().firstOrNull { it != task.faceIndex } ?: continue
                if (neighbor in splitFaces) {
                    if (splitVertices[key] != splitVertexForEdge(neighbor, topology, splitFaces, key, ids, edgeIndex, entryVertex, exitVertex)) {
                        // The neighboring strip already crossed this edge; its shared split must match.
                        val known = splitVertices[key]
                        if (known == null) return null
                    }
                } else {
                    pending.addLast(Pending(neighbor, key, splitVertices[key] ?: return null))
                }
            }
        }

        if (processedCount == 0) return null

        val updatedFaces = ArrayList<MeshFace>(topology.faces.size + processedCount)
        topology.faces.forEachIndexed { faceIndex, face ->
            val split = splitFaces[faceIndex]
            if (split == null) {
                updatedFaces += face
            } else {
                val ids = face.vertices
                val entryIndex = ids.indices.firstOrNull { i ->
                    splitVertices[edgeKey(ids[i], ids[(i + 1) % 4])] == split.first
                } ?: return null
                val exitIndex = (entryIndex + 2) % 4
                val rotated = (0..3).map { ids[(entryIndex + it) % 4] }
                updatedFaces += MeshFace(listOf(rotated[0], split.first, split.second, rotated[3]))
                updatedFaces += MeshFace(listOf(split.first, rotated[1], rotated[2], split.second))
            }
        }

        val edgeMap = LinkedHashMap<Long, MeshEdge>()
        updatedFaces.forEach { face ->
            face.vertices.indices.forEach { i ->
                val a = face.vertices[i]
                val b = face.vertices[(i + 1) % face.vertices.size]
                edgeMap.putIfAbsent(edgeKey(a, b), MeshEdge(minOf(a, b), maxOf(a, b)))
            }
        }

        fun splitMetadataEdges(input: List<MeshEdge>): List<MeshEdge> {
            val out = LinkedHashMap<Long, MeshEdge>()
            input.forEach { edge ->
                val middle = splitVertices[edgeKey(edge.a, edge.b)]
                val segments = if (middle == null) listOf(edge.a to edge.b)
                else listOf(edge.a to middle, middle to edge.b)
                segments.forEach { (a, b) ->
                    out.putIfAbsent(edgeKey(a, b), MeshEdge(minOf(a, b), maxOf(a, b)))
                }
            }
            return out.values.toList()
        }

        val cutMap = LinkedHashMap<Long, MeshEdge>()
        splitMetadataEdges(topology.cutEdges).forEach { cutMap[edgeKey(it.a, it.b)] = it }
        splitFaces.forEach { (faceIndex, pair) ->
            val ids = topology.faces[faceIndex].vertices
            val entry = pair.first
            val exit = pair.second
            val edge = MeshEdge(minOf(entry, exit), maxOf(entry, exit))
            cutMap[edgeKey(edge.a, edge.b)] = edge
        }
        val updated = MeshTopology(
            vertices = vertices,
            edges = edgeMap.values.toList(),
            faces = updatedFaces,
            cutEdges = cutMap.values.toList(),
            subdivisionEdges = splitMetadataEdges(topology.subdivisionEdges)
        )
        if (!updated.isValid()) return null
        val integrity = MeshTopologyIntegrity.inspect(updated)
        if (integrity.nonManifoldEdges != 0 || integrity.windingConflicts != 0 || integrity.degenerateFaces != 0) return null

        val render = ArrayList<Float>(updatedFaces.size * 18)
        updatedFaces.forEach { face ->
            val p = face.vertices.map { updated.vertices[it] }
            for (i in 1 until p.lastIndex) {
                listOf(p[0], p[i], p[i + 1]).forEach {
                    render += it.x; render += it.y; render += it.z
                }
            }
        }
        return Result(render.toFloatArray(), updated, processedCount)
    }

    // The split vertex is stored per undirected edge; this helper only confirms that
    // a face already processed through another route has a split on the shared edge.
    private fun splitVertexForEdge(
        faceIndex: Int,
        original: MeshTopology,
        splitFaces: Map<Int, Pair<Int, Int>>,
        edgeKey: Long,
        currentIds: List<Int>,
        currentEdgeIndex: Int,
        currentEntry: Int,
        currentExit: Int
    ): Int? = splitFaces[faceIndex]?.let { pair ->
        val face = original.faces[faceIndex]
        face.vertices.indices.firstOrNull { i ->
            val a = face.vertices[i]
            val b = face.vertices[(i + 1) % 4]
            val low = minOf(a, b); val high = maxOf(a, b)
            ((low.toLong() shl 32) or (high.toLong() and 0xffffffffL)) == edgeKey
        }?.let { edgeIndex ->
            val a = face.vertices[edgeIndex]
            val b = face.vertices[(edgeIndex + 1) % 4]
            when {
                a == currentIds[currentEdgeIndex] && b == currentIds[(currentEdgeIndex + 1) % 4] -> pair.first
                b == currentIds[currentEdgeIndex] && a == currentIds[(currentEdgeIndex + 1) % 4] -> pair.first
                else -> null
            }
        }
    }
}
