package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology

/**
 * Rebuilds only the second outward stage from the frozen first-stage mesh.
 *
 * The caller captures [source] and [topology] immediately before the second
 * Extrude. That snapshot already contains every first-stage Gizmo adjustment.
 * While travel is within the second extension, only that extension is shortened.
 * After it reaches zero, additional travel moves the same paired caps inward
 * from the frozen first-stage boundary. The first-stage mesh is never rebuilt.
 */
object TopologyAwarePairedFaceRetraction {
    data class Result(
        val positions: FloatArray,
        val topology: MeshTopology,
        val firstFace: FloatArray,
        val secondFace: FloatArray,
        val remainingFirstOutwardDepth: Float,
        val remainingSecondOutwardDepth: Float,
        val inwardDepth: Float
    )

    fun rebuild(
        source: FloatArray,
        topology: MeshTopology,
        firstFace: FloatArray,
        secondFace: FloatArray,
        firstOutwardDepth: Float,
        secondOutwardDepth: Float,
        travelDepth: Float
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } ||
            firstFace.size != 12 || secondFace.size != 12 ||
            firstFace.any { !it.isFinite() } || secondFace.any { !it.isFinite() } ||
            !firstOutwardDepth.isFinite() || !secondOutwardDepth.isFinite() ||
            !travelDepth.isFinite() || firstOutwardDepth < 0f ||
            secondOutwardDepth <= 0f || travelDepth < 0f
        ) return null

        // firstOutwardDepth is retained in the result for compatibility, but
        // must be zero for this second-stage-only operation. Never retract stage 1.
        if (firstOutwardDepth > 0.0001f) return null

        val remainingSecond = (secondOutwardDepth - travelDepth).coerceAtLeast(0f)
        val inwardDepth = (travelDepth - secondOutwardDepth).coerceAtLeast(0f)

        if (remainingSecond > 0.0001f) {
            val outward = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                source, topology, firstFace, secondFace, remainingSecond
            ) ?: return null
            return Result(
                positions = outward.positions,
                topology = outward.topology,
                firstFace = outward.firstFace,
                secondFace = outward.secondFace,
                remainingFirstOutwardDepth = 0f,
                remainingSecondOutwardDepth = outward.appliedDepth,
                inwardDepth = 0f
            )
        }

        if (inwardDepth > 0.0001f) {
            val inward = TopologyAwareTwoSidedExtrude.extrude(
                source, topology, firstFace, secondFace, inwardDepth
            ) ?: return null
            return Result(
                positions = inward.positions,
                topology = inward.topology,
                firstFace = inward.firstFace,
                secondFace = inward.secondFace,
                remainingFirstOutwardDepth = 0f,
                remainingSecondOutwardDepth = 0f,
                inwardDepth = inward.appliedDepth
            )
        }

        return Result(
            positions = source.copyOf(),
            topology = topology,
            firstFace = firstFace.copyOf(),
            secondFace = secondFace.copyOf(),
            remainingFirstOutwardDepth = 0f,
            remainingSecondOutwardDepth = 0f,
            inwardDepth = 0f
        )
    }
}
