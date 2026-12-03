package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareTwoSidedOutwardExtrudeTest {
    private val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
    private val source = run {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun face(index: Int): FloatArray {
        val polygon = topology.faces[index]
        return FloatArray(12).also { out ->
            polygon.vertices.forEachIndexed { vertexIndex, topologyIndex ->
                val point = topology.vertices[topologyIndex]
                out[vertexIndex * 3] = point.x
                out[vertexIndex * 3 + 1] = point.y
                out[vertexIndex * 3 + 2] = point.z
            }
        }
    }

    @Test
    fun extrudesBothLockedFacesOutwardAndKeepsClosedConsistentTopology() {
        val result = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            source, topology, face(1), face(0), 0.25f
        )
        assertNotNull(result)
        result!!
        assertEquals(14, result.topology.faces.size)
        assertEquals(16, result.topology.cutEdges.size)
        assertEquals(0.25f, result.appliedDepth, 0.0001f)
        assertEquals(1.25f, result.firstFace[2], 0.0001f)
        assertEquals(-1.25f, result.secondFace[2], 0.0001f)
        val report = MeshTopologyIntegrity.inspect(result.topology)
        assertTrue("Outward extrusion must remain closed", report.closedManifold)
        assertTrue("Outward extrusion must keep consistent winding", report.consistentWinding)
        assertTrue("Outward extrusion must not create degenerate faces", report.nonDegenerateFaces)
        assertEquals(0, report.windingConflicts)
        assertEquals(0, report.degenerateFaces)
    }

    @Test
    fun rejectsAdjacentOrDuplicateFacePairs() {
        assertNull(TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            source, topology, face(1), face(3), 0.25f
        ))
        assertNull(TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            source, topology, face(1), face(1), 0.25f
        ))
    }
}
