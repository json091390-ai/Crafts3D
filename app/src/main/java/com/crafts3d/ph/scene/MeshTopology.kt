package com.crafts3d.ph.scene

/**
 * Explicit editable polygon topology stored independently from the render triangle list.
 * Vertex indices are stable within this mesh snapshot; edges and faces reference them.
 */
data class MeshEdge(val a: Int, val b: Int)

data class MeshFace(val vertices: List<Int>)

data class MeshTopology(
    val vertices: List<Vector3>,
    val edges: List<MeshEdge>,
    val faces: List<MeshFace>,
    /** Permanent black boundary overlay retained across topology edits; depth occlusion is handled by the renderer. */
    val cutEdges: List<MeshEdge> = emptyList(),
    /** Temporary subdivision grid overlay; hidden when smoothSurface is enabled. */
    val subdivisionEdges: List<MeshEdge> = emptyList(),
    /** Number of whole-mesh quad subdivision passes applied; drives adaptive Smooth quality. */
    val subdivisionLevel: Int = 0
) {
    fun isValid(): Boolean {
        if (subdivisionLevel !in 0..8 || vertices.size < 3 || vertices.size > MAX_VERTICES ||
            edges.size > MAX_EDGES || faces.isEmpty() || faces.size > MAX_FACES
        ) return false
        if (vertices.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() }) return false
        val edgeKeys = HashSet<Long>()
        for (edge in edges) {
            if (edge.a !in vertices.indices || edge.b !in vertices.indices || edge.a == edge.b) return false
            val low = minOf(edge.a, edge.b)
            val high = maxOf(edge.a, edge.b)
            val key = (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
            if (!edgeKeys.add(key)) return false
        }
        for (edge in cutEdges + subdivisionEdges) {
            if (edge.a !in vertices.indices || edge.b !in vertices.indices || edge.a == edge.b) return false
            if (edges.none { (it.a == edge.a && it.b == edge.b) || (it.a == edge.b && it.b == edge.a) }) return false
        }
        for (face in faces) {
            if (face.vertices.size < 3 || face.vertices.distinct().size != face.vertices.size ||
                face.vertices.any { it !in vertices.indices }
            ) return false
            for (i in face.vertices.indices) {
                val a = face.vertices[i]
                val b = face.vertices[(i + 1) % face.vertices.size]
                val low = minOf(a, b)
                val high = maxOf(a, b)
                val key = (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
                if (key !in edgeKeys) return false
            }
        }
        return true
    }

    companion object {
        const val MAX_VERTICES = 300_000
        const val MAX_EDGES = 600_000
        const val MAX_FACES = 300_000
    }
}
