package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshBevelFaceTrimmerTest {
    private val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test
    fun allCubeEdgesProduceSixInsetQuadFaceBoundaries() {
        val plan = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        val result = MeshBevelFaceTrimmer.build(cube, profiles)
        assertNotNull(result)
        assertEquals(6, result!!.patches.size)
        assertEquals(6, result.modifiedFaceCount)
        result.patches.forEach { patch ->
            assertTrue(patch.wasModified)
            assertEquals(4, patch.boundary.size)
        }
    }

    @Test
    fun singleSelectedEdgeTrimsOnlyItsTwoAdjacentFaces() {
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        val result = MeshBevelFaceTrimmer.build(cube, profiles)
        assertNotNull(result)
        assertEquals(2, result!!.modifiedFaceCount)
        assertEquals(2, result.patches.count { it.boundary.size == 6 })
        assertEquals(4, result.patches.count { it.boundary.size == 4 })
    }

    @Test
    fun rejectsProfileWhoseFaceAdjacencyDoesNotMatchItsEdge() {
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 3)!!
        val profile = MeshBevelProfileBuilder.build(cube, plan)!!.single()
        val wrongFace = (0 until cube.faces.size).first {
            it != profile.firstFaceIndex && it != profile.secondFaceIndex
        }
        assertNull(MeshBevelFaceTrimmer.build(
            cube,
            listOf(profile.copy(secondFaceIndex = wrongFace))
        ))
    }

    @Test
    fun sourceTopologyAndCutEdgesAreNotMutated() {
        val before = cube.copy(
            vertices = cube.vertices.toList(),
            edges = cube.edges.toList(),
            faces = cube.faces.toList(),
            cutEdges = cube.cutEdges.toList()
        )
        val plan = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        MeshBevelFaceTrimmer.build(cube, profiles)
        assertEquals(before, cube)
    }
}
