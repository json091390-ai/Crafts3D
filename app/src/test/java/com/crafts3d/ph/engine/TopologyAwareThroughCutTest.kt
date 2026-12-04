package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareThroughCutTest {
    private val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
    private val source = run {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun face(topology: com.crafts3d.ph.scene.MeshTopology, index: Int): FloatArray {
        val polygon = topology.faces[index]
        return FloatArray(12).also { out ->
            polygon.vertices.forEachIndexed { i, vertexId ->
                val point = topology.vertices[vertexId]
                out[i * 3] = point.x
                out[i * 3 + 1] = point.y
                out[i * 3 + 2] = point.z
            }
        }
    }

    @Test
    fun throughCutRemovesBothCapsAndBuildsConnectedTunnelWalls() {
        val result = TopologyAwareThroughCut.cutThrough(source, topology, face(topology, 1), face(topology, 0))
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(8, result.topology.faces.size)
        assertEquals(8, result.topology.cutEdges.size)
        assertEquals(source.size + 36, result.positions.size)
        assertEquals(topology.vertices.size, result.topology.vertices.size)
        assertTrue(result.topology.subdivisionEdges.isEmpty())
    }

    @Test
    fun throughCutProducesClosedManifoldTopologyAndNonDegenerateTriangles() {
        val result = TopologyAwareThroughCut.cutThrough(source, topology, face(topology, 1), face(topology, 0))!!
        val edgeUse = mutableMapOf<Pair<Int, Int>, Int>()
        result.topology.faces.forEach { polygon ->
            polygon.vertices.indices.forEach { index ->
                val a = polygon.vertices[index]
                val b = polygon.vertices[(index + 1) % polygon.vertices.size]
                val key = if (a < b) a to b else b to a
                edgeUse[key] = (edgeUse[key] ?: 0) + 1
            }
        }
        assertTrue("Every edge must have exactly two incident faces", edgeUse.values.all { it == 2 })
        assertEquals(result.topology.edges.size, edgeUse.size)

        for (offset in result.positions.indices step 9) {
            val ax = result.positions[offset + 3] - result.positions[offset]
            val ay = result.positions[offset + 4] - result.positions[offset + 1]
            val az = result.positions[offset + 5] - result.positions[offset + 2]
            val bx = result.positions[offset + 6] - result.positions[offset]
            val by = result.positions[offset + 7] - result.positions[offset + 1]
            val bz = result.positions[offset + 8] - result.positions[offset + 2]
            val nx = ay * bz - az * by
            val ny = az * bx - ax * bz
            val nz = ax * by - ay * bx
            assertTrue("Tunnel triangles must not be degenerate", kotlin.math.sqrt(nx * nx + ny * ny + nz * nz) > 0.00001f)
        }
    }

    @Test
    fun throughCutWorksAfterTwoSidedInwardExtrusion() {
        val first = face(topology, 1)
        val second = face(topology, 0)
        val inward = TopologyAwareTwoSidedExtrude.extrude(source, topology, first, second, 0.25f)!!
        val result = TopologyAwareThroughCut.cutThrough(
            inward.positions, inward.topology, inward.firstFace, inward.secondFace
        )
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(inward.topology.faces.size + 2, result.topology.faces.size)
        assertEquals(inward.topology.cutEdges.size + 8, result.topology.cutEdges.size)
    }

    @Test
    fun rejectsAdjacentDuplicateAndMalformedFacePairs() {
        assertNull(TopologyAwareThroughCut.cutThrough(source, topology, face(topology, 1), face(topology, 3)))
        assertNull(TopologyAwareThroughCut.cutThrough(source, topology, face(topology, 1), face(topology, 1)))
        assertNull(TopologyAwareThroughCut.cutThrough(source, topology, FloatArray(9), face(topology, 0)))
    }
    @Test
    fun throughCutHasConsistentFaceWindingAndNoDegeneratePolygons() {
        val result = TopologyAwareThroughCut.cutThrough(
            source, topology, face(topology, 1), face(topology, 0)
        )!!
        val report = MeshTopologyIntegrity.inspect(result.topology)
        assertTrue("Through-cut must remain a closed manifold", report.closedManifold)
        assertTrue("Adjacent faces must traverse shared edges in opposite directions", report.consistentWinding)
        assertTrue("All tunnel and ring faces must have non-zero area", report.nonDegenerateFaces)
        assertEquals(0, report.windingConflicts)
        assertEquals(0, report.degenerateFaces)
    }

    @Test
    fun throughCutAfterInwardExtrudeHasConsistentWinding() {
        val inward = TopologyAwareTwoSidedExtrude.extrude(
            source, topology, face(topology, 1), face(topology, 0), 0.25f
        )!!
        val result = TopologyAwareThroughCut.cutThrough(
            inward.positions, inward.topology, inward.firstFace, inward.secondFace
        )!!
        val report = MeshTopologyIntegrity.inspect(result.topology)
        assertTrue("Post-extrusion tunnel must remain closed", report.closedManifold)
        assertTrue("Post-extrusion tunnel winding must be consistent", report.consistentWinding)
        assertTrue("Post-extrusion tunnel faces must be non-degenerate", report.nonDegenerateFaces)
    }


    @Test
    fun throughCutFailsClosedForInvalidTopologyAndDegenerateRenderTriangles() {
        val first = face(topology, 1)
        val second = face(topology, 0)
        val open = topology.copy(faces = topology.faces.dropLast(1))
        assertNull(TopologyAwareThroughCut.cutThrough(source, open, first, second))

        val reversedFaces = topology.faces.toMutableList()
        reversedFaces[0] = com.crafts3d.ph.scene.MeshFace(reversedFaces[0].vertices.reversed())
        val reversed = topology.copy(faces = reversedFaces)
        assertNull(TopologyAwareThroughCut.cutThrough(source, reversed, first, second))

        val degenerateSource = source.copyOf().also {
            it[3] = it[0]
            it[4] = it[1]
            it[5] = it[2]
        }
        assertNull(TopologyAwareThroughCut.cutThrough(degenerateSource, topology, first, second))
    }


    @Test
    fun throughCutUsesTheEntireLockedFaceBoundaryWithoutInsetOrCenterCap() {
        val first = face(topology, 1)
        val second = face(topology, 0)
        val result = TopologyAwareThroughCut.cutThrough(source, topology, first, second)!!
        assertEquals("The opening must match the full first locked-face boundary", first.toList(), result.firstOpening.toList())
        assertEquals("The opening must match the full second locked-face boundary", second.toList(), result.secondOpening.toList())
        assertEquals("Only the two caps are replaced by four full-width tunnel walls", 8, result.topology.faces.size)
        assertEquals("No inset vertices or smaller inner opening may be created", topology.vertices.size, result.topology.vertices.size)
        assertEquals("Only four tunnel-wall quads are added", source.size + 36, result.positions.size)
        assertTrue("The full opening must remain a closed manifold", MeshTopologyIntegrity.inspect(result.topology).isValidClosedSurface)
    }
}
