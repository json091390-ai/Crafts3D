package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceBoxSelectionTest {
    private fun rect(a: Float, b: Float, c: Float, d: Float) =
        VertexSelectionRect.fromDrag(a, b, c, d)!!

    private fun face(localOffset: Float, screen: FloatArray) = ProjectedMeshFace(
        localPositions = floatArrayOf(
            localOffset,0f,0f, localOffset+1f,0f,0f, localOffset+1f,1f,0f, localOffset,1f,0f
        ),
        screenPositions = screen,
        clipDepths = floatArrayOf(0f,0f,0f,0f)
    )

    @Test fun selectsFacesWhoseVerticesAreInsideRectangle() {
        val selected = FaceBoxSelection.select(
            listOf(face(0f, floatArrayOf(10f,10f,20f,10f,20f,20f,10f,20f))),
            rect(5f,5f,25f,25f)
        )
        assertEquals(1, selected.size)
        assertEquals(12, selected.single().size)
    }

    @Test fun selectsFaceWhenRectangleIntersectsPolygonWithoutContainingVertices() {
        val selected = FaceBoxSelection.select(
            listOf(face(0f, floatArrayOf(0f,0f,100f,0f,100f,100f,0f,100f))),
            rect(45f,45f,55f,55f)
        )
        assertEquals(1, selected.size)
    }

    @Test fun supportsReverseDragAndDeduplicatesSameFace() {
        val polygon = face(0f, floatArrayOf(10f,10f,20f,10f,20f,20f,10f,20f))
        val selected = FaceBoxSelection.select(listOf(polygon, polygon), rect(25f,25f,5f,5f))
        assertEquals(1, selected.size)
        assertTrue(selected.single().all { it.isFinite() })
    }

    @Test fun ignoresFacesOutsideClipDepthAndMalformedFaces() {
        val outside = face(0f, floatArrayOf(10f,10f,20f,10f,20f,20f,10f,20f))
            .copy(clipDepths = floatArrayOf(2f,2f,2f,2f))
        val malformed = face(1f, floatArrayOf(10f,10f,20f,10f,20f,20f,10f,20f))
            .copy(screenPositions = floatArrayOf(1f,2f))
        assertTrue(FaceBoxSelection.select(listOf(outside, malformed), rect(0f,0f,30f,30f)).isEmpty())
    }
}
