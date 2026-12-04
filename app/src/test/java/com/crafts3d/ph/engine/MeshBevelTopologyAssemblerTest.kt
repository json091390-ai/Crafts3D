package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.*
import org.junit.Test

class MeshBevelTopologyAssemblerTest {
    private val cube=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test fun allEdgeCubeBevelStitchesIntoClosedManifoldTopology() {
        val plan=MeshBevelAdjacencyPlanner.planAll(cube,0.1f,3)!!
        val profiles=MeshBevelProfileBuilder.build(cube,plan)!!
        val result=MeshBevelTopologyAssembler.build(cube,profiles)
        assertNotNull("All-edge cube should assemble when every corner has a complete junction",result)
        assertTrue(result!!.isValid())
        assertTrue(MeshTopologyIntegrity.inspect(result).isValidClosedSurface)
        assertEquals(0,MeshTopologyIntegrity.inspect(result).boundaryEdges)
        assertEquals(0,MeshTopologyIntegrity.inspect(result).nonManifoldEdges)
        assertEquals(cube.faces.size+cube.edges.size*plan.segments+cube.vertices.size,result.faces.size)
    }

    @Test fun partialEdgeSelectionFailsClosedUntilEndpointTransitionPatchesExist() {
        val plan=MeshBevelAdjacencyPlanner.plan(cube,listOf(cube.edges.first()),0.1f,3)!!
        val profiles=MeshBevelProfileBuilder.build(cube,plan)!!
        assertNull(MeshBevelTopologyAssembler.build(cube,profiles))
    }

    @Test fun rejectsBevelThatWouldDiscardPermanentCutEdgeMetadata() {
        val edge=cube.edges.first()
        val withCut=cube.copy(cutEdges=listOf(MeshEdge(edge.a,edge.b)))
        val plan=MeshBevelAdjacencyPlanner.planAll(withCut,0.1f,2)!!
        val profiles=MeshBevelProfileBuilder.build(withCut,plan)!!
        assertNull(MeshBevelTopologyAssembler.build(withCut,profiles))
    }

    @Test fun sourceMeshIsNeverMutatedDuringAssembly() {
        val before=cube.copy(vertices=cube.vertices.toList(),edges=cube.edges.toList(),faces=cube.faces.toList(),cutEdges=cube.cutEdges.toList())
        val profiles=MeshBevelProfileBuilder.build(cube,MeshBevelAdjacencyPlanner.planAll(cube,0.1f,2)!!)!!
        MeshBevelTopologyAssembler.build(cube,profiles)
        assertEquals(before,cube)
    }
}