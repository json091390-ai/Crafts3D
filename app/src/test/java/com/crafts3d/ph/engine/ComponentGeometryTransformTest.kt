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
}
