package com.crafts3d.ph.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VertexBoxSelectionTest {
    @Test
    fun dragRectangleNormalizesAllDragDirections() {
        val leftToRight = VertexSelectionRect.fromDrag(10f, 20f, 90f, 80f)!!
        val rightToLeft = VertexSelectionRect.fromDrag(90f, 80f, 10f, 20f)!!
        assertEquals(leftToRight, rightToLeft)
        assertEquals(80f, leftToRight.width, 0f)
        assertEquals(60f, leftToRight.height, 0f)
    }

    @Test
    fun rectangleIncludesVerticesOnItsBoundary() {
        val rect = VertexSelectionRect.fromDrag(10f, 10f, 50f, 50f)!!
        assertTrue(rect.contains(10f, 10f))
        assertTrue(rect.contains(50f, 50f))
        assertTrue(rect.contains(30f, 30f))
    }

    @Test
    fun selectionReturnsOnlyContainedUniqueVertices() {
        val rect = VertexSelectionRect.fromDrag(10f, 10f, 50f, 50f)!!
        val vertices = listOf(
            ProjectedMeshVertex(-1f, 1f, 1f, 10f, 10f),
            ProjectedMeshVertex(-1f, 1f, 1f, 10f, 10f), // duplicate triangle-list copy
            ProjectedMeshVertex(1f, 1f, 1f, 50f, 10f),
            ProjectedMeshVertex(1f, -1f, 1f, 50f, 50f),
            ProjectedMeshVertex(-1f, -1f, 1f, 10f, 50f),
            ProjectedMeshVertex(2f, 2f, 2f, 51f, 50f) // outside
        )
        assertArrayEquals(
            floatArrayOf(-1f, 1f, 1f, 1f, 1f, 1f, 1f, -1f, 1f, -1f, -1f, 1f),
            VertexBoxSelection.select(vertices, rect),
            0f
        )
    }

    @Test
    fun selectionIgnoresVerticesOutsideClipDepth() {
        val rect = VertexSelectionRect.fromDrag(0f, 0f, 100f, 100f)!!
        val selected = VertexBoxSelection.select(
            listOf(
                ProjectedMeshVertex(0f, 0f, 0f, 50f, 50f, clipDepth = 1.1f),
                ProjectedMeshVertex(1f, 0f, 0f, 50f, 50f, clipDepth = 0f)
            ),
            rect
        )
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), selected, 0f)
    }

    @Test
    fun invalidDragCoordinatesAreRejected() {
        assertNull(VertexSelectionRect.fromDrag(Float.NaN, 0f, 10f, 10f))
        assertNull(VertexSelectionRect.fromDrag(0f, 0f, Float.POSITIVE_INFINITY, 10f))
    }

    @Test
    fun emptyRectangleSelectionReturnsEmptyPositions() {
        val rect = VertexSelectionRect.fromDrag(0f, 0f, 10f, 10f)!!
        assertTrue(VertexBoxSelection.select(emptyList(), rect).isEmpty())
    }
}
