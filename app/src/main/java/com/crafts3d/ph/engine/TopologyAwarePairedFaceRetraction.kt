package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology

/**
 * Rebuilds a locked opposite-face preview from the untouched source mesh.
 *
 * Retraction consumes the second outward stage first, then the first stage.
 * Once both outward extensions are fully retracted, any remaining travel is
 * represented as a two-sided inward extrusion from the original source faces.
 * Rebuilding from the source prevents stale outward side walls from protruding.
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
        if (!firstOutwardDepth.isFinite() || !secondOutwardDepth.isFinite() ||
            !travelDepth.isFinite() || firstOutwardDepth < 0f ||
            secondOutwardDepth < 0f || travelDepth < 0f
        ) return null

        val secondRemaining = (secondOutwardDepth - travelDepth).coerceAtLeast(0f)
        val firstConsumed = (travelDepth - secondOutwardDepth).coerceAtLeast(0f)
        val firstRemaining = (firstOutwardDepth - firstConsumed).coerceAtLeast(0f)
        val totalOutward = firstOutwardDepth + secondOutwardDepth
        val inwardDepth = (travelDepth - totalOutward).coerceAtLeast(0f)

        var currentPositions = source.copyOf()
        var currentTopology = topology
        var currentFirstFace = firstFace.copyOf()
        var currentSecondFace = secondFace.copyOf()

        if (firstRemaining > 0.0001f) {
            val firstStage = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                currentPositions,
                currentTopology,
                currentFirstFace,
                currentSecondFace,
                firstRemaining
            ) ?: return null
            currentPositions = firstStage.positions
            currentTopology = firstStage.topology
            currentFirstFace = firstStage.firstFace
            currentSecondFace = firstStage.secondFace
        }

        if (secondRemaining > 0.0001f) {
            val secondStage = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                currentPositions,
                currentTopology,
                currentFirstFace,
                currentSecondFace,
                secondRemaining
            ) ?: return null
            currentPositions = secondStage.positions
            currentTopology = secondStage.topology
            currentFirstFace = secondStage.firstFace
            currentSecondFace = secondStage.secondFace
        }

        if (inwardDepth > 0.0001f) {
            val inward = TopologyAwareTwoSidedExtrude.extrude(
                source,
                topology,
                firstFace,
                secondFace,
                inwardDepth
            ) ?: return null
            currentPositions = inward.positions
            currentTopology = inward.topology
            currentFirstFace = inward.firstFace
            currentSecondFace = inward.secondFace
        }

        return Result(
            positions = currentPositions,
            topology = currentTopology,
            firstFace = currentFirstFace,
            secondFace = currentSecondFace,
            remainingFirstOutwardDepth = firstRemaining,
            remainingSecondOutwardDepth = secondRemaining,
            inwardDepth = inwardDepth
        )
    }
}
