package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComponentGeometryTransformTest {
    private val mesh = floatArrayOf(
        1f, 0f, 0f,  0f, 1f, 0f,  0f, 0f, 0f,
        1f, 0f, 0f,  0f, 0f, 0f,  0f, 0f, 1f
    )
    private val edge = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)

    @Test
    fun rotateZChangesOnlySelectedEdgeAndSharedDuplicateVertices() {
        val result = ComponentGeometryTransform.rotate(mesh, edge, ComponentAxis.Z, 90f)!!
        assertEquals(1f, result.meshPositions[0], 0.0001f)
        assertEquals(1f, result.meshPositions[1], 0.0001f)
        assertEquals(0f, result.meshPositions[3], 0.0001f)
        assertEquals(0f, result.meshPositions[4], 0.0001f)
        assertEquals(result.meshPositions[0], result.meshPositions[9], 0.0001f)
        assertEquals(0f, result.meshPositions[6], 0.0001f)
        assertEquals(0f, result.meshPositions[7], 0.0001f)
    }

    @Test
    fun scaleXUsesSelectedComponentCentroidAndPreservesOtherVertices() {
        val result = ComponentGeometryTransform.scale(mesh, edge, 2f, 1f, 1f)!!
        assertEquals(1.5f, result.meshPositions[0], 0.0001f)
        assertEquals(-0.5f, result.meshPositions[3], 0.0001f)
        assertEquals(result.meshPositions[0], result.meshPositions[9], 0.0001f)
        assertEquals(0f, result.meshPositions[6], 0.0001f)
        assertEquals(0f, result.meshPositions[7], 0.0001f)
    }

    @Test
    fun rejectsNonPositiveScaleAndMalformedGeometry() {
        assertNull(ComponentGeometryTransform.scale(mesh, edge, 0f, 1f, 1f))
        assertNull(ComponentGeometryTransform.rotate(floatArrayOf(1f, 2f), edge, ComponentAxis.X, 30f))
    }
    private fun topology() = com.crafts3d.ph.scene.MeshTopology(
        vertices = listOf(
            com.crafts3d.ph.scene.Vector3(1f, 0f, 0f),
            com.crafts3d.ph.scene.Vector3(0f, 1f, 0f),
            com.crafts3d.ph.scene.Vector3(0f, 0f, 0f),
            com.crafts3d.ph.scene.Vector3(0f, 0f, 1f)
        ),
        edges = listOf(
            com.crafts3d.ph.scene.MeshEdge(0, 1),
            com.crafts3d.ph.scene.MeshEdge(1, 2),
            com.crafts3d.ph.scene.MeshEdge(2, 0),
            com.crafts3d.ph.scene.MeshEdge(0, 3),
            com.crafts3d.ph.scene.MeshEdge(3, 2)
        ),
        faces = listOf(
            com.crafts3d.ph.scene.MeshFace(listOf(0, 1, 2)),
            com.crafts3d.ph.scene.MeshFace(listOf(0, 3, 2))
        ),
        cutEdges = listOf(com.crafts3d.ph.scene.MeshEdge(0, 1))
    )

    @Test
    fun translateKeepsTopologyIndicesAndMovesPermanentBoundaryVertices() {
        val source = topology()
        val result = ComponentGeometryTransform.translate(
            mesh, edge, floatArrayOf(0f, 0f, 2f), source
        )!!
        val updated = result.meshTopology!!
        assertEquals(source.edges, updated.edges)
        assertEquals(source.faces, updated.faces)
        assertEquals(source.cutEdges, updated.cutEdges)
        assertEquals(2f, updated.vertices[0].z, 0.0001f)
        assertEquals(2f, updated.vertices[1].z, 0.0001f)
        assertEquals(0f, updated.vertices[2].z, 0.0001f)
        assertEquals(source.vertices.size, updated.vertices.size)
        assertEquals(true, updated.isValid())
    }

    @Test
    fun rotateAndScalePreservePermanentBoundaryReferences() {
        val source = topology()
        val rotated = ComponentGeometryTransform.rotate(
            mesh, edge, ComponentAxis.Z, 90f, source
        )!!.meshTopology!!
        assertEquals(source.edges, rotated.edges)
        assertEquals(source.faces, rotated.faces)
        assertEquals(source.cutEdges, rotated.cutEdges)
        assertEquals(1f, rotated.vertices[0].x, 0.0001f)
        assertEquals(1f, rotated.vertices[0].y, 0.0001f)
        assertEquals(0f, rotated.vertices[1].x, 0.0001f)
        assertEquals(0f, rotated.vertices[1].y, 0.0001f)

        val scaled = ComponentGeometryTransform.scale(
            mesh, edge, 2f, 1f, 1f, source
        )!!.meshTopology!!
        assertEquals(source.edges, scaled.edges)
        assertEquals(source.faces, scaled.faces)
        assertEquals(source.cutEdges, scaled.cutEdges)
        assertEquals(1.5f, scaled.vertices[0].x, 0.0001f)
        assertEquals(-0.5f, scaled.vertices[1].x, 0.0001f)
        assertEquals(true, scaled.isValid())
    }

}
