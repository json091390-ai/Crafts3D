package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.PrimitiveMesh
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareFaceDrivenThroughCutTest {
    private fun cubePositions(): FloatArray {
        val b=PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(b.remaining()).also { b.get(it) }
    }
    private val front=floatArrayOf(-1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f)

    private fun extrudedAndDraggedThroughCube(): Pair<MeshTopology,FloatArray> {
        val initial=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extrusion=TopologyAwareFaceExtrude.extrude(cubePositions(),initial,front,0.5f)!!
        // Simulate dragging the cap inward beyond the opposite face (z=-1).
        val cap=extrusion.extrudedFace.copyOf()
        for(i in 0..3) cap[i*3+2] = -1.5f
        val capIds=extrusion.topology.faces.single { face -> face.vertices.size==4 && face.vertices.all { it >= 8 } }.vertices
        val vertices=extrusion.topology.vertices.toMutableList()
        capIds.forEachIndexed { i,id -> vertices[id]=Vector3(cap[i*3],cap[i*3+1],cap[i*3+2]) }
        return extrusion.topology.copy(vertices=vertices) to cap
    }

    @Test fun commitsCongruentFullFaceThroughCutAsClosedManifold() {
        val (topology,cap)=extrudedAndDraggedThroughCube()
        val result=TopologyAwareFaceDrivenThroughCut.commit(topology,cap)
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        val report=MeshTopologyIntegrity.inspect(result.topology)
        assertTrue(report.toString(),report.isValidClosedSurface)
        assertEquals(8,result.topology.vertices.size)
        assertEquals(8,result.topology.faces.size)
        assertEquals(12,result.topology.edges.size)
        assertEquals(0,result.topology.faces.count { f -> f.vertices.any { it >= 8 } })
        assertTrue(result.positions.isNotEmpty())
    }

    @Test fun rejectsCapThatHasNotPassedTargetFace() {
        val initial=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extrusion=TopologyAwareFaceExtrude.extrude(cubePositions(),initial,front,0.5f)!!
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(extrusion.topology,extrusion.extrudedFace))
    }

    @Test fun rejectsAmbiguousOrMalformedCap() {
        val (topology,cap)=extrudedAndDraggedThroughCube()
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(topology,FloatArray(12)))
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(topology,cap.copyOfRange(0,9)))
    }
}
