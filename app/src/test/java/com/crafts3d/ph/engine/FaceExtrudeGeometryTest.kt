package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FaceExtrudeGeometryTest {
    private val quadFace = floatArrayOf(
        -1f, -1f, 0f,
         1f, -1f, 0f,
         1f,  1f, 0f,
        -1f,  1f, 0f
    )
    private val faceTriangles = floatArrayOf(
        -1f, -1f, 0f,  1f, -1f, 0f,  1f, 1f, 0f,
        -1f, -1f, 0f,  1f,  1f, 0f, -1f, 1f, 0f
    )

    @Test
    fun extrudeReplacesQuadCapAndBuildsFourWalls() {
        val result = FaceExtrudeGeometry.extrude(faceTriangles, quadFace, 2f)!!
        // 2 cap triangles + 8 wall triangles, with no duplicate original cap.
        assertEquals(30 * 3, result.meshPositions.size)
        assertEquals(12, result.extrudedFace.size)
        assertEquals(-1f, result.extrudedFace[0], 0.0001f)
        assertEquals(-1f, result.extrudedFace[1], 0.0001f)
        assertEquals(2f, result.extrudedFace[2], 0.0001f)
        assertEquals(1f, result.extrudedFace[3], 0.0001f)
        assertEquals(-1f, result.extrudedFace[4], 0.0001f)
        assertEquals(2f, result.extrudedFace[5], 0.0001f)
    }

    @Test
    fun rejectsInvalidFaceDistanceAndDegenerateQuad() {
        assertNull(FaceExtrudeGeometry.extrude(faceTriangles, quadFace, 0f))
        assertNull(FaceExtrudeGeometry.extrude(faceTriangles, quadFace, Float.NaN))
        assertNull(FaceExtrudeGeometry.extrude(faceTriangles, floatArrayOf(0f, 0f, 0f), 1f))
        val degenerate = FloatArray(12)
        assertNull(FaceExtrudeGeometry.extrude(faceTriangles, degenerate, 1f))
    }
}
