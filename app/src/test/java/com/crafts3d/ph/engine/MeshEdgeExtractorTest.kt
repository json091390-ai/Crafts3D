package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class MeshEdgeExtractorTest {
    @Test
    fun suppressesCoplanarTriangleDiagonal() {
        val square = floatArrayOf(
            0f,0f,0f, 1f,0f,0f, 1f,1f,0f,
            0f,0f,0f, 1f,1f,0f, 0f,1f,0f
        )
        val edges = MeshEdgeExtractor.extract(square)!!
        // Four perimeter edges = 8 endpoints; the shared diagonal is omitted.
        assertEquals(24, edges.size)
    }

    @Test
    fun keepsSharedEdgeBetweenNonCoplanarFaces() {
        val corner = floatArrayOf(
            0f,0f,0f, 1f,0f,0f, 0f,1f,0f,
            0f,0f,0f, 0f,0f,1f, 1f,0f,0f
        )
        val edges = MeshEdgeExtractor.extract(corner)
        assertNotNull(edges)
        // Five distinct hard/boundary edges, including the shared 90-degree edge.
        assertEquals(30, edges!!.size)
    }
}
