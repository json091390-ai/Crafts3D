package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PairedInwardDepthTest {
    private val firstFace = floatArrayOf(
        -1f, -0.5f, -0.5f,
        -1f, 0.5f, -0.5f,
        -1f, 0.5f, 0.5f,
        -1f, -0.5f, 0.5f
    )
    private val secondFace = floatArrayOf(
        1f, -0.5f, -0.5f,
        1f, 0.5f, -0.5f,
        1f, 0.5f, 0.5f,
        1f, -0.5f, 0.5f
    )

    @Test
    fun inwardDepthContinuesBeyondCenterAndOppositeEnds() {
        assertEquals(1f, PairedInwardDepth.calculate(firstFace, secondFace, 50)!!, 0.0001f)
        assertEquals(2f, PairedInwardDepth.calculate(firstFace, secondFace, 100)!!, 0.0001f)
        assertEquals(3f, PairedInwardDepth.calculate(firstFace, secondFace, 150)!!, 0.0001f)
        assertEquals(4f, PairedInwardDepth.calculate(firstFace, secondFace, 200)!!, 0.0001f)
    }

    @Test
    fun rejectsMalformedFaces() {
        assertNull(PairedInwardDepth.calculate(FloatArray(9), secondFace, 200))
        assertNotNull(PairedInwardDepth.calculate(firstFace, secondFace, 200))
    }
}
