package com.crafts3d.ph.engine

/**
 * One polygon projected into Android view coordinates while retaining its local-space vertices.
 * localPositions and screenPositions contain xyz and xy triples respectively; clipDepths is
 * one OpenGL NDC depth value per polygon vertex.
 */
data class ProjectedMeshFace(
    val localPositions: FloatArray,
    val screenPositions: FloatArray,
    val clipDepths: FloatArray
)

/** Rectangle-overlap selection for polygon faces. The rectangle is normalized by VertexSelectionRect. */
object FaceBoxSelection {
    fun select(faces: Iterable<ProjectedMeshFace>, rect: VertexSelectionRect): List<FloatArray> {
        val selected = ArrayList<FloatArray>()
        val seen = HashSet<List<Long>>()
        for (face in faces) {
            val count = face.localPositions.size / 3
            if (count < 3 || face.localPositions.size % 3 != 0 ||
                face.screenPositions.size != count * 2 || face.clipDepths.size != count ||
                face.localPositions.any { !it.isFinite() } ||
                face.screenPositions.any { !it.isFinite() } ||
                face.clipDepths.any { !it.isFinite() || it < -1f || it > 1f }
            ) continue
            if (!overlapsRectangle(face.screenPositions, rect)) continue
            val key = face.localPositions.toList().chunked(3)
                .map { p -> p.map { kotlin.math.round(it * 100_000f).toLong() } }
                .sortedWith(compareBy<List<Long>>({ it[0] }, { it[1] }, { it[2] })).flatten()
            if (seen.add(key)) selected += face.localPositions.copyOf()
        }
        return selected
    }

    private fun overlapsRectangle(points: FloatArray, rect: VertexSelectionRect): Boolean {
        val count = points.size / 2
        for (i in 0 until count) {
            val x = points[i * 2]
            val y = points[i * 2 + 1]
            if (rect.contains(x, y)) return true
        }
        val corners = arrayOf(
            0 to 0, 1 to 0, 1 to 1, 0 to 1
        ).map { (x, y) ->
            (if (x == 0) rect.left else rect.right) to
                (if (y == 0) rect.top else rect.bottom)
        }
        if (corners.any { pointInPolygon(it.first, it.second, points) }) return true
        for (i in 0 until count) {
            val next = (i + 1) % count
            val ax = points[i * 2]; val ay = points[i * 2 + 1]
            val bx = points[next * 2]; val by = points[next * 2 + 1]
            if (segmentIntersectsRect(ax, ay, bx, by, rect)) return true
        }
        return false
    }

    private fun pointInPolygon(x: Float, y: Float, p: FloatArray): Boolean {
        var inside = false
        val n = p.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val xi = p[i * 2]; val yi = p[i * 2 + 1]
            val xj = p[j * 2]; val yj = p[j * 2 + 1]
            if ((yi > y) != (yj > y) &&
                x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { kotlin.math.abs(it) > 1e-7f } ?: 1e-7f) + xi
            ) inside = !inside
            j = i
        }
        return inside
    }

    private fun segmentIntersectsRect(ax: Float, ay: Float, bx: Float, by: Float, r: VertexSelectionRect): Boolean {
        if (maxOf(ax, bx) < r.left || minOf(ax, bx) > r.right ||
            maxOf(ay, by) < r.top || minOf(ay, by) > r.bottom
        ) return false
        fun orient(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float) =
            (qx - px) * (ry - py) - (qy - py) * (rx - px)
        fun intersects(cx: Float, cy: Float, dx: Float, dy: Float): Boolean {
            val o1 = orient(ax, ay, bx, by, cx, cy)
            val o2 = orient(ax, ay, bx, by, dx, dy)
            val o3 = orient(cx, cy, dx, dy, ax, ay)
            val o4 = orient(cx, cy, dx, dy, bx, by)
            return (o1 == 0f || o2 == 0f || (o1 > 0f) != (o2 > 0f)) &&
                (o3 == 0f || o4 == 0f || (o3 > 0f) != (o4 > 0f))
        }
        return intersects(r.left, r.top, r.right, r.top) ||
            intersects(r.right, r.top, r.right, r.bottom) ||
            intersects(r.right, r.bottom, r.left, r.bottom) ||
            intersects(r.left, r.bottom, r.left, r.top)
    }
}
