package com.crafts3d.ph.engine

/**
 * A normalized screen-space rectangle used by Vertex Mode box selection.
 * Coordinates use Android view space (origin at top-left), so dragging works
 * in every direction without changing the selection result.
 */
data class VertexSelectionRect private constructor(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun contains(x: Float, y: Float): Boolean =
        x.isFinite() && y.isFinite() &&
            x >= left && x <= right && y >= top && y <= bottom

    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        fun fromDrag(startX: Float, startY: Float, endX: Float, endY: Float): VertexSelectionRect? {
            if (!startX.isFinite() || !startY.isFinite() ||
                !endX.isFinite() || !endY.isFinite()
            ) return null
            return VertexSelectionRect(
                left = minOf(startX, endX),
                top = minOf(startY, endY),
                right = maxOf(startX, endX),
                bottom = maxOf(startY, endY)
            )
        }
    }
}

/** One mesh vertex projected into viewport coordinates while retaining its local position. */
data class ProjectedMeshVertex(
    val localX: Float,
    val localY: Float,
    val localZ: Float,
    val screenX: Float,
    val screenY: Float,
    /** OpenGL normalized-device depth; values outside [-1, 1] are behind the clip volume. */
    val clipDepth: Float = 0f
)

/** Pure selection math; rendering and camera projection remain in Renderer3D. */
object VertexBoxSelection {
    /**
     * Returns unique local-space vertex positions inside the inclusive rectangle.
     * Duplicate triangle-list vertices are collapsed so a shared mesh vertex is
     * transformed once logically, while the mesh updater can still move all copies.
     */
    fun select(
        vertices: Iterable<ProjectedMeshVertex>,
        rect: VertexSelectionRect
    ): FloatArray {
        val selected = ArrayList<Float>()
        val seen = HashSet<VertexKey>()
        for (vertex in vertices) {
            if (!vertex.localX.isFinite() || !vertex.localY.isFinite() || !vertex.localZ.isFinite() ||
                !vertex.clipDepth.isFinite() || vertex.clipDepth < -1f || vertex.clipDepth > 1f ||
                !rect.contains(vertex.screenX, vertex.screenY)
            ) continue
            val key = VertexKey(
                (vertex.localX * POSITION_QUANTIZATION).toLong(),
                (vertex.localY * POSITION_QUANTIZATION).toLong(),
                (vertex.localZ * POSITION_QUANTIZATION).toLong()
            )
            if (seen.add(key)) {
                selected += vertex.localX
                selected += vertex.localY
                selected += vertex.localZ
            }
        }
        return selected.toFloatArray()
    }

    private data class VertexKey(val x: Long, val y: Long, val z: Long)

    private const val POSITION_QUANTIZATION = 100_000f
}
