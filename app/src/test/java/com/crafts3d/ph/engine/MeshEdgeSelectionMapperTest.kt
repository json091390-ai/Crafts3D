package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshTopology
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class MeshEdgeSelectionMapperTest {
    private val cube = MeshTopologyFactory.create(com.crafts3d.ph.scene.PrimitiveMesh.CUBE)!!

    private fun selection(vararg coordinates: FloatArray) = MeshComponentSelection(
        objectId = "cube",
        mode = MeshSelectionMode.EDGE,
        positions = coordinates.flatMap { it.toList() }.toFloatArray()
    )

    @Test
    fun resolvesSelectedCubeEdgeToItsIndexedTopologyEdge() {
        val selected = selection(floatArrayOf(-1f, -1f, -1f, 1f, -1f, -1f))

        val result = MeshEdgeSelectionMapper.resolve(cube, selected)

        assertNotNull(result)
        assertEquals(1, result!!.size)
        assertEquals(true, cube.edges.any {
            (it.a == result[0].a && it.b == result[0].b) ||
                (it.a == result[0].b && it.b == result[0].a)
        })
    }

    @Test
    fun resolvesReversedEndpointOrderAndSmallCoordinateNoise() {
        val selected = selection(floatArrayOf(
            1.00002f, -1f, -1f,
            -1.00002f, -1f, -1f
        ))

        val result = MeshEdgeSelectionMapper.resolve(cube, selected, tolerance = 0.0001f)

        assertNotNull(result)
        assertEquals(1, result!!.size)
    }

    @Test
    fun resolvesMultipleSelectedEdgesWithoutLosingTheirIndices() {
        val selected = selection(
            floatArrayOf(-1f, -1f, -1f, 1f, -1f, -1f),
            floatArrayOf(1f, -1f, -1f, 1f, 1f, -1f)
        )

        val result = MeshEdgeSelectionMapper.resolve(cube, selected)

        assertNotNull(result)
        assertEquals(2, result!!.size)
    }

    @Test
    fun preservesExtrusionCutEdgeMetadataWhileResolvingItsUnderlyingEdge() {
        val edge = cube.edges.first()
        val edited = cube.copy(cutEdges = listOf(edge))
        val a = edited.vertices[edge.a]
        val b = edited.vertices[edge.b]
        val selected = selection(floatArrayOf(a.x, a.y, a.z, b.x, b.y, b.z))

        val result = MeshEdgeSelectionMapper.resolve(edited, selected)

        assertNotNull(result)
        assertEquals(listOf(edge), edited.cutEdges)
        assertEquals(listOf(edge), result)
    }

    @Test
    fun rejectsCoordinatesThatDoNotMatchAnyTopologyEdge() {
        val selected = selection(floatArrayOf(10f, 10f, 10f, 11f, 10f, 10f))

        assertNull(MeshEdgeSelectionMapper.resolve(cube, selected))
    }

    @Test
    fun rejectsAmbiguousCoincidentEdgesInsteadOfGuessing() {
        val vertices = cube.vertices + cube.vertices
        val duplicate = MeshEdge(cube.edges.first().a + cube.vertices.size, cube.edges.first().b + cube.vertices.size)
        val topology = cube.copy(vertices = vertices, edges = cube.edges + duplicate)
        val edge = cube.edges.first()
        val a = cube.vertices[edge.a]
        val b = cube.vertices[edge.b]
        val selected = selection(floatArrayOf(a.x, a.y, a.z, b.x, b.y, b.z))

        assertNull(MeshEdgeSelectionMapper.resolve(topology, selected))
    }

    @Test
    fun rejectsWrongSelectionModeAndMalformedSegments() {
        val faceSelection = MeshComponentSelection(
            "cube",
            MeshSelectionMode.FACE,
            floatArrayOf(-1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f)
        )
        val malformed = MeshComponentSelection(
            "cube",
            MeshSelectionMode.EDGE,
            floatArrayOf(-1f, -1f, -1f, 1f)
        )

        assertNull(MeshEdgeSelectionMapper.resolve(cube, faceSelection))
        assertNull(MeshEdgeSelectionMapper.resolve(cube, malformed))
    }
}
