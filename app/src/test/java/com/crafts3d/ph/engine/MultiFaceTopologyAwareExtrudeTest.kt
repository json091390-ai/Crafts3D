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

    @Test
    fun negativeDistanceExtrudesSelectedFacesInward() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val originalFace = facePositions(topology, 0)
        val result = MultiFaceTopologyAwareExtrude.extrude(
            source, topology, listOf(originalFace), -0.25f
        )

        assertNotNull(result)
        val movedFace = result!!.extrudedFaces.single()
        val originalCenter = FloatArray(3) { axis ->
            (0 until 4).sumOf { originalFace[it * 3 + axis].toDouble() }.toFloat() / 4f
        }
        val movedCenter = FloatArray(3) { axis ->
            (0 until 4).sumOf { movedFace[it * 3 + axis].toDouble() }.toFloat() / 4f
        }
        val ax = originalFace[3] - originalFace[0]
        val ay = originalFace[4] - originalFace[1]
        val az = originalFace[5] - originalFace[2]
        val bx = originalFace[6] - originalFace[0]
        val by = originalFace[7] - originalFace[1]
        val bz = originalFace[8] - originalFace[2]
        val nx = ay * bz - az * by
        val ny = az * bx - ax * bz
        val nz = ax * by - ay * bx
        val dot = (movedCenter[0] - originalCenter[0]) * nx +
            (movedCenter[1] - originalCenter[1]) * ny +
            (movedCenter[2] - originalCenter[2]) * nz

        assertTrue("Negative distance must move the cap opposite its normal", dot < 0f)
        assertTrue(result.topology.isValid())
    }


    @Test
    fun extrudesDisjointFacesAsSeparateRegions() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = facePositions(topology, 0)
        val oppositeIndex = topology.faces.indices.first { index ->
            index != 0 && topology.faces[index].vertices.intersect(topology.faces[0].vertices.toSet()).isEmpty()
        }
        val opposite = facePositions(topology, oppositeIndex)

        val result = MultiFaceTopologyAwareExtrude.extrude(
            source, topology, listOf(first, opposite), 0.25f
        )

        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(16, result.topology.vertices.size)
        assertEquals(14, result.topology.faces.size)
        assertEquals(2, result.extrudedFaces.size)
        assertEquals(16, result.topology.cutEdges.size)
        assertEquals(252, result.positions.size)
    }

}
