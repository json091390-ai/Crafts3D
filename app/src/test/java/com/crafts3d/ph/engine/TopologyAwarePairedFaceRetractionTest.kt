package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwarePairedFaceRetractionTest {
    private val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
    private val source = run {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun face(index: Int): FloatArray {
        val polygon = topology.faces[index]
        return FloatArray(12).also { out ->
            polygon.vertices.forEachIndexed { pointIndex, vertexId ->
                val point = topology.vertices[vertexId]
                out[pointIndex * 3] = point.x
                out[pointIndex * 3 + 1] = point.y
                out[pointIndex * 3 + 2] = point.z
            }
        }
    }

    private data class FrozenStage(
        val positions: FloatArray,
        val topology: com.crafts3d.ph.scene.MeshTopology,
        val firstFace: FloatArray,
        val secondFace: FloatArray
    )

    /** Simulates the user's free Gizmo move/scale adjustments after Extrude 1. */
    private fun adjustFirstStage(stage: TopologyAwareTwoSidedOutwardExtrude.Result): FrozenStage {
        fun x(v: Float) = v * 1.2f + 0.35f
        fun y(v: Float) = v * 0.85f - 0.2f
        fun z(v: Float) = v * 1.1f + 0.4f
        val adjustedTopology = stage.topology.copy(vertices = stage.topology.vertices.map {
            Vector3(x(it.x), y(it.y), z(it.z))
        })
        val adjustedPositions = FloatArray(stage.positions.size)
        for (i in stage.positions.indices step 3) {
            adjustedPositions[i] = x(stage.positions[i])
            adjustedPositions[i + 1] = y(stage.positions[i + 1])
            adjustedPositions[i + 2] = z(stage.positions[i + 2])
        }
        fun adjustFace(face: FloatArray) = FloatArray(face.size).also { out ->
            for (i in face.indices step 3) {
                out[i] = x(face[i])
                out[i + 1] = y(face[i + 1])
                out[i + 2] = z(face[i + 2])
            }
        }
        return FrozenStage(
            adjustedPositions,
            adjustedTopology,
            adjustFace(stage.firstFace),
            adjustFace(stage.secondFace)
        )
    }

    private fun vertexCoordinates(topology: com.crafts3d.ph.scene.MeshTopology, count: Int): FloatArray =
        FloatArray(count * 3).also { out ->
            for (i in 0 until count) {
                val v = topology.vertices[i]
                out[i * 3] = v.x
                out[i * 3 + 1] = v.y
                out[i * 3 + 2] = v.z
            }
        }

    private fun createFrozenFirstStage(): FrozenStage {
        val first = face(1)
        val second = face(0)
        val stageOne = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            source, topology, first, second, 0.5f
        )!!
        return adjustFirstStage(stageOne)
    }

    @Test
    fun secondExtrudeStartsFromTheGizmoAdjustedFirstStageSnapshot() {
        val frozen = createFrozenFirstStage()
        val second = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace, 0.5f
        )!!
        val rebuilt = TopologyAwarePairedFaceRetraction.rebuild(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace,
            0f, second.appliedDepth, 0f
        )
        assertNotNull(rebuilt)
        assertArrayEquals(second.positions, rebuilt!!.positions, 0.0001f)
        assertArrayEquals(
            vertexCoordinates(frozen.topology, frozen.topology.vertices.size),
            vertexCoordinates(rebuilt.topology, frozen.topology.vertices.size),
            0.0001f
        )
    }

    @Test
    fun inwardDragRetractsOnlySecondExtensionAndFreezesEveryFirstStageVertex() {
        val frozen = createFrozenFirstStage()
        val second = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace, 0.5f
        )!!
        val travel = second.appliedDepth * 0.5f
        val preview = TopologyAwarePairedFaceRetraction.rebuild(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace,
            0f, second.appliedDepth, travel
        )
        assertNotNull(preview)
        preview!!
        assertEquals(second.appliedDepth - travel, preview.remainingSecondOutwardDepth, 0.0001f)
        assertEquals(0f, preview.remainingFirstOutwardDepth, 0.0001f)
        assertEquals(0f, preview.inwardDepth, 0.0001f)
        assertArrayEquals(
            vertexCoordinates(frozen.topology, frozen.topology.vertices.size),
            vertexCoordinates(preview.topology, frozen.topology.vertices.size),
            0.0001f
        )
    }

    @Test
    fun afterSecondExtensionRetractsFurtherTravelMovesItsFacesInwardWithoutRebuildingStageOne() {
        val frozen = createFrozenFirstStage()
        val second = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace, 0.5f
        )!!
        val extraInward = 0.35f
        val preview = TopologyAwarePairedFaceRetraction.rebuild(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace,
            0f, second.appliedDepth, second.appliedDepth + extraInward
        )
        assertNotNull(preview)
        preview!!
        assertEquals(0f, preview.remainingSecondOutwardDepth, 0.0001f)
        assertEquals(extraInward, preview.inwardDepth, 0.0001f)
        assertArrayEquals(
            vertexCoordinates(frozen.topology, frozen.topology.vertices.size),
            vertexCoordinates(preview.topology, frozen.topology.vertices.size),
            0.0001f
        )
        assertTrue(MeshTopologyIntegrity.inspect(preview.topology).isValidClosedSurface)
    }

    @Test
    fun fullSecondStageRetractionRestoresTheExactFrozenFirstStageGeometry() {
        val frozen = createFrozenFirstStage()
        val second = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace, 0.5f
        )!!
        val preview = TopologyAwarePairedFaceRetraction.rebuild(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace,
            0f, second.appliedDepth, second.appliedDepth
        )
        assertNotNull(preview)
        assertArrayEquals(frozen.positions, preview!!.positions, 0.0001f)
    }

    @Test
    fun throughCutUsesTheFrozenFirstStageMeshAndPreservesItsAlignment() {
        val frozen = createFrozenFirstStage()
        val cut = TopologyAwareThroughCut.cutThrough(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace
        )
        assertNotNull(cut)
        cut!!
        assertTrue(MeshTopologyIntegrity.inspect(cut.topology).isValidClosedSurface)
        assertArrayEquals(
            vertexCoordinates(frozen.topology, frozen.topology.vertices.size),
            vertexCoordinates(cut.topology, frozen.topology.vertices.size),
            0.0001f
        )
    }

    @Test
    fun rejectsAttemptsToRetractTheFrozenFirstStage() {
        val frozen = createFrozenFirstStage()
        assertEquals(null, TopologyAwarePairedFaceRetraction.rebuild(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace,
            0.5f, 0.5f, 0.1f
        ))
        assertEquals(null, TopologyAwarePairedFaceRetraction.rebuild(
            frozen.positions, frozen.topology, frozen.firstFace, frozen.secondFace,
            0f, 0.5f, Float.NaN
        ))
    }
}
