package com.crafts3d.ph.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairedFaceScaleDragTest {
    private val identity = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    @Test
    fun acceptsAxisAlignedWithFaceNormal() {
        val face = floatArrayOf(
            -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f
        )
        val delta = PairedFaceScaleDrag.inwardDelta(
            face, identity, 0f, 0f, 1f, 0f, 10f, 0f, 1f
        )
        assertEquals(-10f, delta!!, 0.0001f)
    }

    @Test
    fun rejectsGizmoAxisNotAlignedWithSelectedFace() {
        val face = floatArrayOf(
            -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f
        )
        assertNull(PairedFaceScaleDrag.inwardDelta(
            face, identity, 1f, 0f, 0f, 0f, 10f, 0f, 1f
        ))
    }

    @Test
    fun usesTransformedFacePlaneForRotationAndNonUniformScale() {
        // Rz(90 degrees) * Scale(4, 1, 2). The local face normal is
        // proportional to (1, 1, 0); its correct world normal is proportional
        // to (-1, 4, 0), not the result of directly transforming the normal.
        val matrix = floatArrayOf(
            0f, 4f, 0f, 0f,
            -1f, 0f, 0f, 0f,
            0f, 0f, 2f, 0f,
            0f, 0f, 0f, 1f
        )
        val face = floatArrayOf(
            0f, 0f, 0f,
            1f, -1f, 0f,
            1f, -1f, 1f,
            0f, 0f, 1f
        )
        val delta = PairedFaceScaleDrag.inwardDelta(
            face, matrix, 4f, -1f, 0f, 0f, 8f, 0f, 1f
        )
        assertEquals(-8f, delta!!, 0.0001f)
    }

    @Test
    fun rejectsMalformedOrNonFiniteInputs() {
        val face = floatArrayOf(0f, 0f, 0f)
        assertNull(PairedFaceScaleDrag.inwardDelta(
            face, identity, 0f, 0f, 1f, 0f, 1f, 0f, 1f
        ))
        val badMatrix = identity.copyOf().also { it[0] = Float.NaN }
        assertNull(PairedFaceScaleDrag.inwardDelta(
            FloatArray(12), badMatrix, 0f, 0f, 1f, 0f, 1f, 0f, 1f
        ))
    }
}
