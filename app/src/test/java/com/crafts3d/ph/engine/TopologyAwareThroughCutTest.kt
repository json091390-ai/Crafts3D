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
        assertEquals(16, result.topology.faces.size)
        assertEquals(8, result.topology.cutEdges.size)
        assertEquals(source.size + 180, result.positions.size)
        assertEquals(topology.vertices.size + 8, result.topology.vertices.size)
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
        assertEquals(inward.topology.faces.size + 10, result.topology.faces.size)
        assertEquals(24, result.topology.cutEdges.size)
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
    fun throughCutCreatesNearFullSizeOpeningInsteadOfSmallCenterHole() {
        val first = face(topology, 1)
        val second = face(topology, 0)
        val result = TopologyAwareThroughCut.cutThrough(source, topology, first, second)!!
        val firstCenter = com.crafts3d.ph.scene.Vector3(
            (first[0] + first[3] + first[6] + first[9]) / 4f,
            (first[1] + first[4] + first[7] + first[10]) / 4f,
            (first[2] + first[5] + first[8] + first[11]) / 4f
        )
        val secondCenter = com.crafts3d.ph.scene.Vector3(
            (second[0] + second[3] + second[6] + second[9]) / 4f,
            (second[1] + second[4] + second[7] + second[10]) / 4f,
            (second[2] + second[5] + second[8] + second[11]) / 4f
        )
        val axis = com.crafts3d.ph.scene.Vector3(
            secondCenter.x - firstCenter.x,
            secondCenter.y - firstCenter.y,
            secondCenter.z - firstCenter.z
        )
        val length = kotlin.math.sqrt(axis.x * axis.x + axis.y * axis.y + axis.z * axis.z)
        val nx = axis.x / length
        val ny = axis.y / length
        val nz = axis.z / length
        val originalX = first[0] - firstCenter.x
        val originalY = first[1] - firstCenter.y
        val originalZ = first[2] - firstCenter.z
        val openingX = result.firstOpening[0] - firstCenter.x
        val openingY = result.firstOpening[1] - firstCenter.y
        val openingZ = result.firstOpening[2] - firstCenter.z
        val originalAxial = originalX * nx + originalY * ny + originalZ * nz
        val openingAxial = openingX * nx + openingY * ny + openingZ * nz
        val originalTx = originalX - nx * originalAxial
        val originalTy = originalY - ny * originalAxial
        val originalTz = originalZ - nz * originalAxial
        val openingTx = openingX - nx * openingAxial
        val openingTy = openingY - ny * openingAxial
        val openingTz = openingZ - nz * openingAxial
        val originalWidth = kotlin.math.sqrt(originalTx * originalTx + originalTy * originalTy + originalTz * originalTz)
        val openingWidth = kotlin.math.sqrt(openingTx * openingTx + openingTy * openingTy + openingTz * openingTz)
        assertTrue("The opening must occupy nearly the entire locked face", openingWidth / originalWidth > 0.97f)
        assertEquals("Both caps are replaced by transition and tunnel walls", 16, result.topology.faces.size)
        assertEquals("Only narrow transition loops are added", topology.vertices.size + 8, result.topology.vertices.size)
        assertTrue("The opening must remain a closed manifold", MeshTopologyIntegrity.inspect(result.topology).isValidClosedSurface)
    }
}
