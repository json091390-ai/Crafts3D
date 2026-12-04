package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshBevelStripBuilderTest {
    private val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test
    fun allCubeEdgesProduceOneQuadPerProfileSegment() {
        val plan = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        val result = MeshBevelStripBuilder.build(cube, profiles)
        assertNotNull(result)
        assertEquals(cube.edges.size, result!!.strips.size)
        assertEquals(cube.edges.size * plan.segments, result.quadCount)
        result.strips.forEach { strip ->
            assertEquals(plan.segments, strip.quads.size)
            strip.quads.forEach { quad ->
                assertEquals(4, quad.vertices.size)
                assertTrue(quad.vertices.all {
                    it.x.isFinite() && it.y.isFinite() && it.z.isFinite()
                })
            }
        }
    }

    @Test
    fun selectedEdgeProducesOnlyItsOwnStrip() {
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 2)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        val result = MeshBevelStripBuilder.build(cube, profiles)
        assertNotNull(result)
        assertEquals(1, result!!.strips.size)
        assertEquals(2, result.quadCount)
    }

    @Test
    fun rejectsDuplicateProfilesAndEmptyInput() {
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 2)!!
        val profile = MeshBevelProfileBuilder.build(cube, plan)!!.single()
        assertNull(MeshBevelStripBuilder.build(cube, listOf(profile, profile)))
        assertNull(MeshBevelStripBuilder.build(cube, emptyList()))
    }

    @Test
    fun rejectsProfileWithIncorrectAdjacentFaceReferences() {
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 2)!!
        val profile = MeshBevelProfileBuilder.build(cube, plan)!!.single()
        val wrongFace = cube.faces.indices.first {
            it != profile.firstFaceIndex && it != profile.secondFaceIndex
        }
        assertNull(MeshBevelStripBuilder.build(cube, listOf(profile.copy(secondFaceIndex = wrongFace))))
    }

    @Test
    fun sourceTopologyAndCutEdgesRemainUnchanged() {
        val before = cube.copy(
            vertices = cube.vertices.toList(),
            edges = cube.edges.toList(),
            faces = cube.faces.toList(),
            cutEdges = cube.cutEdges.toList()
        )
        val plan = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)!!
        MeshBevelStripBuilder.build(cube, profiles)
        assertEquals(before, cube)
    }
}
