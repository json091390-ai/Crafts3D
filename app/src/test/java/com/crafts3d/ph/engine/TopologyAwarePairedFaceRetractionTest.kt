package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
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

    private fun centerZ(face: FloatArray): Float =
        (face[2] + face[5] + face[8] + face[11]) / 4f

    @Test
    fun zeroTravelRebuildsBothOriginalOutwardStagesWithoutChangingTheMesh() {
        val first = face(1)
        val second = face(0)
        val stageOne = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            source, topology, first, second, 0.5f
        )!!
        val stageTwo = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            stageOne.positions, stageOne.topology, stageOne.firstFace, stageOne.secondFace, 0.5f
        )!!
        val rebuilt = TopologyAwarePairedFaceRetraction.rebuild(
            source, topology, first, second, stageOne.appliedDepth, stageTwo.appliedDepth, 0f
        )
        assertNotNull(rebuilt)
        assertArrayEquals(stageTwo.positions, rebuilt!!.positions, 0.0001f)
        assertEquals(2f, centerZ(rebuilt.firstFace), 0.0001f)
        assertEquals(-2f, centerZ(rebuilt.secondFace), 0.0001f)
    }

    @Test
    fun inwardTravelRetractsSecondExtensionBeforeFirstExtension() {
        val first = face(1)
        val second = face(0)
        val rebuilt = TopologyAwarePairedFaceRetraction.rebuild(
            source, topology, first, second, 0.5f, 0.5f, 0.75f
        )
        assertNotNull(rebuilt)
        rebuilt!!
        assertEquals(0.25f, rebuilt.remainingFirstOutwardDepth, 0.0001f)
        assertEquals(0f, rebuilt.remainingSecondOutwardDepth, 0.0001f)
        assertEquals(0f, rebuilt.inwardDepth, 0.0001f)
        assertEquals(1.25f, centerZ(rebuilt.firstFace), 0.0001f)
        assertEquals(-1.25f, centerZ(rebuilt.secondFace), 0.0001f)
        assertTrue(MeshTopologyIntegrity.inspect(rebuilt.topology).isValidClosedSurface)
    }

    @Test
    fun completedRetractionLeavesNoOutwardExtension() {
        val first = face(1)
        val second = face(0)
        val rebuilt = TopologyAwarePairedFaceRetraction.rebuild(
            source, topology, first, second, 0.5f, 0.5f, 1f
        )
        assertNotNull(rebuilt)
        rebuilt!!
        assertEquals(0f, rebuilt.remainingFirstOutwardDepth, 0.0001f)
        assertEquals(0f, rebuilt.remainingSecondOutwardDepth, 0.0001f)
        assertEquals(0f, rebuilt.inwardDepth, 0.0001f)
        assertArrayEquals(source, rebuilt.positions, 0.0001f)
    }

    @Test
    fun inwardTravelContinuesThroughCenterToTheOppositeEnds() {
        val first = face(1)
        val second = face(0)
        val rebuilt = TopologyAwarePairedFaceRetraction.rebuild(
            source, topology, first, second, 0.5f, 0.5f, 3f
        )
        assertNotNull(rebuilt)
        rebuilt!!
        assertEquals(2f, rebuilt.inwardDepth, 0.0001f)
        assertEquals(-1f, centerZ(rebuilt.firstFace), 0.0001f)
        assertEquals(1f, centerZ(rebuilt.secondFace), 0.0001f)
        assertTrue(MeshTopologyIntegrity.inspect(rebuilt.topology).isValidClosedSurface)
    }

    @Test
    fun completedRetractionCanCommitACleanThroughCutFromTheUntouchedSource() {
        val first = face(1)
        val second = face(0)
        val preview = TopologyAwarePairedFaceRetraction.rebuild(
            source, topology, first, second, 0.5f, 0.5f, 3f
        )!!
        assertEquals(-1f, centerZ(preview.firstFace), 0.0001f)
        assertEquals(1f, centerZ(preview.secondFace), 0.0001f)

        // Face Delete commits from the original source, not the temporary preview.
        val cut = TopologyAwareThroughCut.cutThrough(source, topology, first, second)
        assertNotNull(cut)
        cut!!
        assertTrue(MeshTopologyIntegrity.inspect(cut.topology).isValidClosedSurface)
        assertEquals(8, cut.topology.cutEdges.size)
        assertEquals(source.size + 180, cut.positions.size)
    }

    @Test
    fun rejectsInvalidTravelInputs() {
        assertEquals(null, TopologyAwarePairedFaceRetraction.rebuild(
            source, topology, face(1), face(0), 0.5f, 0.5f, Float.NaN
        ))
        assertEquals(null, TopologyAwarePairedFaceRetraction.rebuild(
            source, topology, face(1), face(0), -0.5f, 0.5f, 0f
        ))
    }
}
