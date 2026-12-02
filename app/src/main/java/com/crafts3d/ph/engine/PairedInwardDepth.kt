package com.crafts3d.ph.engine

import kotlin.math.sqrt

/**
 * Converts the Inward Scale slider percentage into a safe local-space extrusion depth.
 * The 45% gap ceiling leaves a gap between the two opposing caps; the through-cut is
 * deliberately handled by a separate geometry operation.
 */
object PairedInwardDepth {
    private const val SAFE_GAP_FRACTION = 0.45f
    private const val MINIMUM_OPERATION_DEPTH = 0.0001f

    fun calculate(firstFace: FloatArray, secondFace: FloatArray, percent: Int): Float? {
        if (firstFace.size != 12 || secondFace.size != 12 ||
            firstFace.any { !it.isFinite() } || secondFace.any { !it.isFinite() }
        ) return null

        fun center(face: FloatArray): DoubleArray = DoubleArray(3) { axis ->
            (0 until 4).sumOf { face[it * 3 + axis].toDouble() } / 4.0
        }

        val first = center(firstFace)
        val second = center(secondFace)
        val dx = second[0] - first[0]
        val dy = second[1] - first[1]
        val dz = second[2] - first[2]
        val distance = sqrt(dx * dx + dy * dy + dz * dz)
        if (!distance.isFinite() || distance <= MINIMUM_OPERATION_DEPTH) return null

        val safeDepth = distance * SAFE_GAP_FRACTION
        if (safeDepth <= MINIMUM_OPERATION_DEPTH) return null

        val clampedPercent = percent.coerceIn(1, 100)
        val requestedDepth = maxOf(
            MINIMUM_OPERATION_DEPTH.toDouble(),
            safeDepth * clampedPercent / 100.0
        )
        if (!requestedDepth.isFinite() || requestedDepth > safeDepth) return null
        return requestedDepth.toFloat()
    }
}
