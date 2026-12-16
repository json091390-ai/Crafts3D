package com.crafts3d.ph.engine

import kotlin.math.sqrt

/**
 * Converts the paired inward Scale percentage into travel distance.
 * At 50% the opposing caps meet at the center; at 100% they reach the
 * opposite original ends; up to 200% allows visible pass-through beyond them.
 */
object PairedInwardDepth {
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

        val travelPercent = percent.coerceIn(1, 200)
        val requestedDepth = distance * travelPercent / 100.0
        if (!requestedDepth.isFinite() || requestedDepth <= MINIMUM_OPERATION_DEPTH) return null
        return requestedDepth.toFloat()
    }
}
