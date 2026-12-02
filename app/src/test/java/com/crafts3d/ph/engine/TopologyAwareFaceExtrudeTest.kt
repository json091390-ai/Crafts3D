package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareFaceExtrudeTest {
    private fun cubePositions(): FloatArray {
        val buffer=PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private val frontFace=floatArrayOf(
        -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f
    )

    @Test fun extrudesCubeFaceAndPreservesQuadConnectivity() {
        val source=cubePositions()
        val topology=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val result=TopologyAwareFaceExtrude.extrude(source,topology,frontFace,0.5f)
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(12,result.topology.vertices.size)
        assertEquals(20,result.topology.edges.size)
        assertEquals(10,result.topology.faces.size)
        assertEquals(20*9,result.positions.size)
        assertEquals(12,result.extrudedFace.size)
        assertEquals(1.5f,result.extrudedFace[2],0.0001f)
    }

    @Test fun rejectsAmbiguousOrUnsupportedFaceWithoutChangingMesh() {
        val source=cubePositions()
        val topology=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        assertNull(TopologyAwareFaceExtrude.extrude(source,topology,FloatArray(12),0.5f))
        assertNull(TopologyAwareFaceExtrude.extrude(source,topology,frontFace,Float.NaN))
        assertNull(TopologyAwareFaceExtrude.extrude(source.copyOfRange(0,source.size-9),topology,frontFace,0.5f))
    }
}
