package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshBevelJunctionBuilderTest {
    private val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test
    fun allEdgeProfilesProduceOneClosedJunctionPerCubeVertex() {
        val plan = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        val result = MeshBevelJunctionBuilder.build(cube, profiles)
        assertNotNull(result)
        assertEquals(cube.vertices.size, result!!.loops.size)
        assertTrue(result.incompleteVertexIndices.isEmpty())
        result.loops.forEach { loop ->
            assertTrue(loop.boundary.size >= 3)
            assertEquals(3, loop.incidentFaceIndices.size)
        }
    }

    @Test
    fun partialSingleEdgeSelectionIsNotInventedIntoCornerCaps() {
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        val result = MeshBevelJunctionBuilder.build(cube, profiles)
        assertNotNull(result)
        assertTrue(result!!.loops.isEmpty())
        assertEquals(2, result.incompleteVertexIndices.size)
    }

    @Test
    fun rejectsDuplicateOrMalformedProfileInput() {
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 3)!!
        val profile = MeshBevelProfileBuilder.build(cube, plan)!!.single()
        assertNull(MeshBevelJunctionBuilder.build(cube, listOf(profile, profile)))
        assertNull(MeshBevelJunctionBuilder.build(cube, emptyList()))
    }

    @Test
    fun doesNotMutateTopologyOrPermanentCutEdges() {
        val topologyBefore = cube.copy(
            vertices = cube.vertices.toList(),
            edges = cube.edges.toList(),
            faces = cube.faces.toList(),
            cutEdges = cube.cutEdges.toList()
        )
        val plan = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        MeshBevelJunctionBuilder.build(cube, profiles)
        assertEquals(topologyBefore, cube)
    }
}
