package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiFaceTopologyAwareExtrudeTest {
    private fun cubePositions(): FloatArray {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun facePositions(
        topology: com.crafts3d.ph.scene.MeshTopology,
        faceIndex: Int
    ): FloatArray {
        val face = topology.faces[faceIndex]
        return FloatArray(face.vertices.size * 3).also { values ->
            face.vertices.forEachIndexed { index, vertexIndex ->
                val point = topology.vertices[vertexIndex]
                values[index * 3] = point.x
                values[index * 3 + 1] = point.y
                values[index * 3 + 2] = point.z
            }
        }
    }

    @Test
    fun extrudesAdjacentFacesAsOneContinuousRegionWithoutInternalWall() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val firstFace = topology.faces[0]
        val adjacentIndex = topology.faces.indices.first { index ->
            index != 0 && topology.faces[index].vertices.intersect(firstFace.vertices.toSet()).size == 2
        }
        val selected = listOf(facePositions(topology, 0), facePositions(topology, adjacentIndex))

        val result = MultiFaceTopologyAwareExtrude.extrude(source, topology, selected, 0.5f)

        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(14, result.topology.vertices.size) // six shared source vertices moved once
        assertEquals(12, result.topology.faces.size) // six remaining + two caps + six perimeter walls
        assertEquals(2, result.extrudedFaces.size)
        assertEquals(12, result.topology.cutEdges.size) // six-edge perimeter, before and after extrusion
        assertEquals(216, result.positions.size) // 40 triangles; no wall on the shared internal edge
        assertTrue(result.topology.cutEdges.all { cut ->
            result.topology.edges.any { edge ->
                (edge.a == cut.a && edge.b == cut.b) || (edge.a == cut.b && edge.b == cut.a)
            }
        })
    }

    @Test
    fun rejectsDuplicateSelectedFacesAndUnsupportedTriangles() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val face = facePositions(topology, 0)
        assertNull(MultiFaceTopologyAwareExtrude.extrude(source, topology, listOf(face, face.copyOf()), 0.5f))
        assertNull(MultiFaceTopologyAwareExtrude.extrude(source, topology, listOf(face.copyOfRange(0, 9)), 0.5f))
    }

    @Test
    fun singleFaceSelectionAlsoUsesMultiFacePath() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val result = MultiFaceTopologyAwareExtrude.extrude(
            source, topology, listOf(facePositions(topology, 0)), 0.25f
        )
        assertNotNull(result)
        assertEquals(1, result!!.extrudedFaces.size)
        assertTrue(result.topology.isValid())
    }
}
