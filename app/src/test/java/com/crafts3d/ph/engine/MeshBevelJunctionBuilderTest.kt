package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.*
import org.junit.Test

class MeshBevelJunctionBuilderTest {
    private val cube=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test fun allEdgeProfilesProduceOneClosedJunctionPerCubeVertex() {
        val profiles=MeshBevelProfileBuilder.build(cube,MeshBevelAdjacencyPlanner.planAll(cube,0.1f,3)!!)!!
        val result=MeshBevelJunctionBuilder.build(cube,profiles)
        assertNotNull(result); assertEquals(cube.vertices.size,result!!.loops.size)
        assertTrue(result.incompleteVertexIndices.isEmpty())
        result.loops.forEach{assertTrue(it.boundary.size>=3);assertEquals(3,it.incidentFaceIndices.size)}
    }

    @Test fun singleSelectedEdgeBuildsSampledEndpointTransitions() {
        val plan=MeshBevelAdjacencyPlanner.plan(cube,listOf(cube.edges.first()),0.1f,3)!!
        val profiles=MeshBevelProfileBuilder.build(cube,plan)!!
        val result=MeshBevelJunctionBuilder.build(cube,profiles)
        assertNotNull(result)
        assertTrue(result!!.incompleteVertexIndices.isEmpty())
        assertEquals(2,result.loops.size)
        result.loops.forEach { junction ->
            assertEquals(profiles.single().pointsAtA.size + 1,junction.boundary.size)
            assertEquals(2,junction.incidentFaceIndices.size)
        }
    }

    @Test fun rejectsDuplicateMalformedAndIncorrectFaceAdjacency() {
        val plan=MeshBevelAdjacencyPlanner.plan(cube,listOf(cube.edges.first()),0.1f,3)!!
        val profile=MeshBevelProfileBuilder.build(cube,plan)!!.single()
        assertNull(MeshBevelJunctionBuilder.build(cube,listOf(profile,profile)))
        assertNull(MeshBevelJunctionBuilder.build(cube,emptyList()))
        val wrongFace=(cube.faces.indices).first{it!=profile.firstFaceIndex&&it!=profile.secondFaceIndex}
        assertNull(MeshBevelJunctionBuilder.build(cube,listOf(profile.copy(secondFaceIndex=wrongFace))))
    }

    @Test fun doesNotMutateTopologyOrPermanentCutEdges() {
        val before=cube.copy(vertices=cube.vertices.toList(),edges=cube.edges.toList(),faces=cube.faces.toList(),cutEdges=cube.cutEdges.toList())
        val profiles=MeshBevelProfileBuilder.build(cube,MeshBevelAdjacencyPlanner.planAll(cube,0.1f,3)!!)!!
        MeshBevelJunctionBuilder.build(cube,profiles)
        assertEquals(before,cube)
    }
}