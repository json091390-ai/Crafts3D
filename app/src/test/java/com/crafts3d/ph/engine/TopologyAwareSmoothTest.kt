package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareSmoothTest {
    @Test fun smoothChangesVertexPositionsButPreservesConnectivity() {
        val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val subdivided = TopologyAwareSubdivide.subdivide(cube)!!
        val result = TopologyAwareSmooth.smooth(subdivided.topology)
        assertNotNull(result)
        result!!
        assertEquals(subdivided.topology.edges, result.topology.edges)
        assertEquals(subdivided.topology.faces, result.topology.faces)
        assertEquals(subdivided.topology.cutEdges, result.topology.cutEdges)
        assertEquals(subdivided.topology.vertices.size, result.topology.vertices.size)
        assertNotEquals(subdivided.topology.vertices, result.topology.vertices)
        assertEquals(1, result.cyclesApplied)
        assertEquals(1, result.topology.subdivisionLevel)
        assertEquals(subdivided.topology.faces.sumOf { (it.vertices.size - 2) * 9 }, result.positions.size)
    }

    @Test fun repeatedPassesContinueToChangeTheMesh() {
        val subdivided = TopologyAwareSubdivide.subdivide(
            MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        )!!
        val secondSubdivision = TopologyAwareSubdivide.subdivide(subdivided.topology)!!
        assertEquals(2, secondSubdivision.topology.subdivisionLevel)
        val first = TopologyAwareSmooth.smooth(subdivided.topology)!!
        val second = TopologyAwareSmooth.smooth(secondSubdivision.topology)!!
        assertEquals(2, second.cyclesApplied)
        assertNotEquals(first.topology.vertices, second.topology.vertices)
        assertEquals(first.topology.edges, second.topology.edges)
        assertEquals(first.topology.faces, second.topology.faces)
    }

    @Test fun rejectsInvalidParametersAndNonManifoldTopology() {
        val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        assertNull(TopologyAwareSmooth.smooth(cube, 0f))
        assertNull(TopologyAwareSmooth.smooth(cube, 0.75f))
        val nonManifold = cube.copy(
            edges = cube.edges + MeshEdge(0, 2)
        )
        assertNull(TopologyAwareSmooth.smooth(nonManifold))
        assertTrue(cube.isValid())
    }
}
