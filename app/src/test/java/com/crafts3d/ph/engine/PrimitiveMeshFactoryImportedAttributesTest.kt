package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrimitiveMeshFactoryImportedAttributesTest {
    @Test
    fun importedNormalsAreNormalizedAndUvCoordinatesReachMeshData() {
        val positions = listOf(
            0f, 0f, 0f,
            1f, 0f, 0f,
            0f, 1f, 0f
        )
        val normals = List(3) { listOf(0f, 0f, 2f) }.flatten()
        val uvs = listOf(0f, 0f, 1f, 0f, 0f, 1f)

        val mesh = PrimitiveMeshFactory.createFromPositions(
            PrimitiveMesh.CUBE, positions, normals, uvs
        )

        assertEquals(3, mesh.vertexCount)
        assertEquals(0f, mesh.normals.get(0), 0.00001f)
        assertEquals(0f, mesh.normals.get(1), 0.00001f)
        assertEquals(1f, mesh.normals.get(2), 0.00001f)
        assertNotNull(mesh.uvs)
        assertEquals(1f, mesh.uvs!!.get(2), 0.00001f)
        assertEquals(1f, mesh.uvs!!.get(5), 0.00001f)
    }

    @Test
    fun rejectsUvDataThatDoesNotMatchExpandedTriangleVertices() {
        val result = runCatching {
            PrimitiveMeshFactory.createFromPositions(
                PrimitiveMesh.CUBE,
                listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
                null,
                listOf(0f, 0f)
            )
        }
        assertTrue(result.isFailure)
    }
}
