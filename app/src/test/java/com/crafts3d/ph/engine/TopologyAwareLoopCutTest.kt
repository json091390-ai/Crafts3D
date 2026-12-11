package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareLoopCutTest {
    private val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
    private val source = run {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun face(index: Int): FloatArray {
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
    fun loopCutPropagatesAcrossConnectedCubeQuadStrip() {
        val result = TopologyAwareLoopCut.cut(source, topology, face(1))
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertTrue("A loop cut should split more than the selected face", result.splitFaceCount > 1)
        assertEquals(topology.faces.size + result.splitFaceCount, result.topology.faces.size)
        assertTrue(result.topology.faces.all { it.vertices.size == 4 })
        assertTrue("Every generated loop segment is a permanent cut boundary", result.topology.cutEdges.isNotEmpty())
        assertEquals(result.splitFaceCount, result.loopEdges.size)
        assertEquals(0, result.topology.subdivisionEdges.size)
        assertEquals(result.topology.faces.size * 18, result.positions.size)

        val integrity = MeshTopologyIntegrity.inspect(result.topology)
        assertEquals(0, integrity.nonManifoldEdges)
        assertEquals(0, integrity.windingConflicts)
        assertEquals(0, integrity.degenerateFaces)

        // Render triangulation diagonals must not be inserted as editable edges.
        result.topology.faces.forEach { face ->
            val diagonalA = face.vertices[0]
            val diagonalB = face.vertices[2]
            assertFalse(result.topology.edges.any { edge ->
                (edge.a == diagonalA && edge.b == diagonalB) ||
                    (edge.a == diagonalB && edge.b == diagonalA)
            })
        }
    }

    @Test
    fun topFaceAndFrontFaceUseTheirRequestedCutDirections() {
        val topResult = TopologyAwareLoopCut.cut(source, topology, face(4), 0.5f, 1)
        assertNotNull(topResult)
        topResult!!
        topResult.loopEdges.forEach { edge ->
            val a = topResult.topology.vertices[edge.a]
            val b = topResult.topology.vertices[edge.b]
            assertEquals(a.x, b.x, 0.0001f)
        }

        val frontResult = TopologyAwareLoopCut.cut(source, topology, face(1), 0.5f, 1)
        assertNotNull(frontResult)
        frontResult!!
        frontResult.loopEdges.forEach { edge ->
            val a = frontResult.topology.vertices[edge.a]
            val b = frontResult.topology.vertices[edge.b]
            assertEquals(a.y, b.y, 0.0001f)
        }
        assertTrue(topResult.topology.isValid())
        assertTrue(frontResult.topology.isValid())
    }

    @Test
    fun loopCutRejectsUnsupportedOrMismatchedGeometry() {
        assertNull(TopologyAwareLoopCut.cut(source, topology, FloatArray(9)))
        assertNull(TopologyAwareLoopCut.cut(source.copyOf(source.size - 9), topology, face(1)))
        assertNull(TopologyAwareLoopCut.cut(source, topology, face(1), 0f))
        assertNull(TopologyAwareLoopCut.cut(source, topology, FloatArray(12) { 99f }))
        val triangleTopology = topology.copy(
            faces = listOf(com.crafts3d.ph.scene.MeshFace(listOf(0, 1, 2))) + topology.faces.drop(1)
        )
        assertNull(TopologyAwareLoopCut.cut(source, triangleTopology, face(1)))
    }

    @Test
    fun loopCutKeepsExistingPermanentBoundariesAndAddsOnlyCutLines() {
        val base = topology
        val cut = TopologyAwareLoopCut.cut(source, base, face(1))!!
        assertTrue(cut.topology.cutEdges.size >= cut.splitFaceCount)
        cut.topology.cutEdges.forEach { edge ->
            assertTrue(cut.topology.edges.any {
                (it.a == edge.a && it.b == edge.b) || (it.a == edge.b && it.b == edge.a)
            })
        }
    }
    @Test
    fun selectedEdgeResolvesToIncidentQuadFaceAndEntryBoundary() {
        topology.edges.forEach { edge ->
            val a = topology.vertices[edge.a]
            val b = topology.vertices[edge.b]
            val selected = floatArrayOf(a.x, a.y, a.z, b.x, b.y, b.z)
            val anchor = TopologyAwareLoopCut.resolveSelectedEdge(topology, selected)
            assertNotNull("Every cube edge belongs to a quad face", anchor)
            anchor!!
            assertEquals(12, anchor.facePositions.size)
            assertTrue(anchor.entryEdgeIndex in 0..3)
            val resolved = TopologyAwareLoopCut.cut(
                source, topology, anchor.facePositions, 0.5f, anchor.entryEdgeIndex
            )
            assertNotNull("Resolved edge should produce a valid preview", resolved)
            assertTrue(resolved!!.topology.isValid())
        }
    }

    @Test
    fun selectedEdgeResolutionRejectsInvalidOrNonTopologyEdges() {
        assertNull(TopologyAwareLoopCut.resolveSelectedEdge(topology, FloatArray(3)))
        assertNull(TopologyAwareLoopCut.resolveSelectedEdge(topology, FloatArray(6) { Float.NaN }))
        assertNull(
            TopologyAwareLoopCut.resolveSelectedEdge(
                topology, floatArrayOf(99f, 99f, 99f, 100f, 100f, 100f)
            )
        )
    }

}
