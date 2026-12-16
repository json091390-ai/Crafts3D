package com.crafts3d.ph.engine

import kotlin.math.sqrt

/**
 * Face extrusion for triangle-list meshes whose selected face is a quad.
 * The selected cap is translated along its geometric normal and four quad walls
 * are emitted as two triangles each. Internal face diagonals are not treated as
 * boundary edges; explicit edge topology is added separately by the renderer work.
 */
object FaceExtrudeGeometry {
    private const val EPSILON_SQUARED = 0.000001f

    data class Result(
        val meshPositions: FloatArray,
        val extrudedFace: FloatArray
    )

    fun extrude(
        meshPositions: FloatArray,
        selectedFace: FloatArray,
        distance: Float
    ): Result? {
        if (meshPositions.size < 18 || meshPositions.size % 9 != 0 ||
            meshPositions.any { !it.isFinite() } ||
            selectedFace.size != 12 || selectedFace.any { !it.isFinite() } ||
            !distance.isFinite() || distance <= 0f
        ) return null

        fun point(i: Int) = floatArrayOf(selectedFace[i], selectedFace[i + 1], selectedFace[i + 2])
        val q0 = point(0)
        val q1 = point(3)
        val q2 = point(6)
        val q3 = point(9)
        val ab = floatArrayOf(q1[0] - q0[0], q1[1] - q0[1], q1[2] - q0[2])
        val ac = floatArrayOf(q2[0] - q0[0], q2[1] - q0[1], q2[2] - q0[2])
        val normal = floatArrayOf(
            ab[1] * ac[2] - ab[2] * ac[1],
            ab[2] * ac[0] - ab[0] * ac[2],
            ab[0] * ac[1] - ab[1] * ac[0]
        )
        val length = sqrt(normal.sumOf { (it * it).toDouble() }).toFloat()
        if (length <= 0.0001f) return null
        for (i in normal.indices) normal[i] /= length

        fun matches(x: Float, y: Float, z: Float): Boolean =
            (0 until 12 step 3).any { i ->
                val dx = x - selectedFace[i]
                val dy = y - selectedFace[i + 1]
                val dz = z - selectedFace[i + 2]
                dx * dx + dy * dy + dz * dz <= EPSILON_SQUARED
            }

        val kept = ArrayList<Float>(meshPositions.size + 72)
        for (i in meshPositions.indices step 9) {
            val isCap = matches(meshPositions[i], meshPositions[i + 1], meshPositions[i + 2]) &&
                matches(meshPositions[i + 3], meshPositions[i + 4], meshPositions[i + 5]) &&
                matches(meshPositions[i + 6], meshPositions[i + 7], meshPositions[i + 8])
            if (!isCap) for (j in 0 until 9) kept += meshPositions[i + j]
        }

        val moved = Array(4) { index ->
            val q = arrayOf(q0, q1, q2, q3)[index]
            floatArrayOf(q[0] + normal[0] * distance, q[1] + normal[1] * distance, q[2] + normal[2] * distance)
        }
        fun tri(a: FloatArray, b: FloatArray, c: FloatArray) {
            for (p in arrayOf(a, b, c)) for (v in p) kept += v
        }

        // New cap retains the selected quad's original winding.
        tri(moved[0], moved[1], moved[2])
        tri(moved[0], moved[2], moved[3])
        // Four connecting quad walls; each is explicitly triangulated without
        // adding the triangulation diagonal to the future visible-edge topology.
        for (i in 0..3) {
            val next = (i + 1) % 4
            tri(arrayOf(q0, q1, q2, q3)[i], arrayOf(q0, q1, q2, q3)[next], moved[next])
            tri(arrayOf(q0, q1, q2, q3)[i], moved[next], moved[i])
        }
        return Result(kept.toFloatArray(), moved.flatMap { it.asIterable() }.toFloatArray())
    }
}
