package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshBevelProfileBuilderTest {
    private val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test
    fun buildsOneProfileAtEachEndpointForEverySegment() {
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 4)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)
        assertNotNull(profiles)
        val profile = profiles!!.single()
        assertEquals(5, profile.pointsAtA.size)
        assertEquals(5, profile.pointsAtB.size)
        val origin = cube.vertices[profile.edge.a]
        val first = profile.pointsAtA.first()
        val dx = first.x - origin.x
        val dy = first.y - origin.y
        val dz = first.z - origin.z
        assertEquals(0.1f, kotlin.math.sqrt(dx * dx + dy * dy + dz * dz), 0.0001f)
    }

    @Test
    fun profileRadiusRemainsConstantAtEverySample() {
        val radius = 0.12f
        val plan = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), radius, 6)!!
        val profile = MeshBevelProfileBuilder.build(cube, plan)!!.single()
        val origin = cube.vertices[profile.edge.a]
        profile.pointsAtA.forEach { point ->
            val dx = point.x - origin.x
            val dy = point.y - origin.y
            val dz = point.z - origin.z
            val distance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            assertEquals(radius, distance, 0.0001f)
        }
    }

    @Test
    fun planAllBuildsAProfileForEveryCubeEdge() {
        val plan = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 3)!!
        val profiles = MeshBevelProfileBuilder.build(cube, plan)
        assertNotNull(profiles)
        assertEquals(cube.edges.size, profiles!!.size)
    }

    @Test
    fun rejectsEmptyOrInvalidPlanWithoutPartialProfiles() {
        val valid = MeshBevelAdjacencyPlanner.plan(cube, listOf(cube.edges.first()), 0.1f, 3)!!
        assertNull(MeshBevelProfileBuilder.build(cube, valid.copy(edges = emptyList())))
        assertNull(MeshBevelProfileBuilder.build(cube, valid.copy(segments = 0)))
        assertNull(MeshBevelProfileBuilder.build(cube, valid.copy(requestedRadius = Float.NaN)))
    }

    @Test
    fun doesNotMutateSourceTopology() {
        val verticesBefore = cube.vertices.toList()
        val edgesBefore = cube.edges.toList()
        val facesBefore = cube.faces.toList()
        val plan = MeshBevelAdjacencyPlanner.planAll(cube, 0.1f, 4)!!
        MeshBevelProfileBuilder.build(cube, plan)
        assertTrue(verticesBefore == cube.vertices)
        assertTrue(edgesBefore == cube.edges)
        assertTrue(facesBefore == cube.faces)
    }
}
