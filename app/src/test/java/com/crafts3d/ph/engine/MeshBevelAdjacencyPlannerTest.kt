package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshBevelAdjacencyPlannerTest {
    private val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test
    fun plansSelectedCubeEdgeWithItsTwoAdjacentFaces() {
        val result = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 4)
        assertNotNull(result)
        assertEquals(1, result!!.edges.size)
        assertTrue(result.edges[0].firstFaceIndex != result.edges[0].secondFaceIndex)
        assertTrue(result.edges[0].maximumSafeRadius >= 0.1f)
    }

    @Test
    fun planAllIncludesEveryCubeEdge() {
        val result = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 3)
        assertNotNull(result)
        assertEquals(cube.edges.size, result!!.edges.size)
    }

    @Test
    fun recordsPermanentExtrusionCutEdgeMetadata() {
        val selected = cube.edges.first()
        val edited = cube.copy(cutEdges = listOf(selected))
        val result = MeshBevelAdjacencyPlanner.plan(edited, listOf(selected), 0.1f, 2)
        assertNotNull(result)
        assertTrue(result!!.edges.single().isPermanentCutEdge)
        assertEquals(listOf(selected), edited.cutEdges)
    }

    @Test
    fun rejectsRadiusThatWouldConsumeAdjacentFaces() {
        assertNull(MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.9f, 4))
    }

    @Test
    fun rejectsZeroRadiusAndInvalidSegmentCount() {
        assertNull(MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0f, 4))
        assertNull(MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 0))
        assertNull(MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 13))
    }

    @Test
    fun rejectsDuplicateAndMissingEdgesWithoutGuessing() {
        val edge = cube.edges.first()
        assertNull(MeshBevelAdjacencyPlanner.plan(cube, listOf(edge, edge), 0.1f, 3))
        assertNull(MeshBevelAdjacencyPlanner.plan(cube, listOf(MeshEdge(100, 101)), 0.1f, 3))
    }

    @Test
    fun rejectsOpenOrNonManifoldTopology() {
        val open = cube.copy(faces = cube.faces.dropLast(1))
        assertNull(MeshBevelAdjacencyPlanner.plan(open, listOf(cube.edges.first()), 0.1f, 3))

        val nonManifold = cube.copy(faces = cube.faces + cube.faces.first())
        assertNull(MeshBevelAdjacencyPlanner.plan(nonManifold, listOf(cube.edges.first()), 0.1f, 3))
    }

    @Test
    fun planDoesNotModifyOriginalTopology() {
        val beforeVertices = cube.vertices.toList()
        val beforeFaces = cube.faces.toList()
        val beforeEdges = cube.edges.toList()
        MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 4)
        assertEquals(beforeVertices, cube.vertices)
        assertEquals(beforeFaces, cube.faces)
        assertEquals(beforeEdges, cube.edges)
    }
}
