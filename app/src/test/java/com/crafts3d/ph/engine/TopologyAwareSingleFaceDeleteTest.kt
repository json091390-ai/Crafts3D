package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareSingleFaceDeleteTest {
    private fun cubePositions(): FloatArray {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private val frontFace = floatArrayOf(
        -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f
    )

    @Test
    fun deletesOneSelectedFaceAndKeepsItsOpeningBoundaryVisible() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val result = TopologyAwareSingleFaceDelete.delete(source, topology, frontFace)
        assertNotNull(result)
        result!!
        assertEquals(source.size - 18, result.positions.size)
        assertEquals(5, result.topology.faces.size)
        assertTrue(result.topology.isValid())
        assertEquals(4, result.topology.cutEdges.size)
        assertTrue(result.topology.cutEdges.all { edge ->
            result.topology.edges.any {
                (it.a == edge.a && it.b == edge.b) || (it.a == edge.b && it.b == edge.a)
            }
        })
    }

    @Test
    fun rejectsAmbiguousFaceWithoutChangingTheSource() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        assertNull(TopologyAwareSingleFaceDelete.delete(source, topology, FloatArray(12)))
        assertEquals(36 * 3, source.size)
        assertEquals(6, topology.faces.size)
    }
}
