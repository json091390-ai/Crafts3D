package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceSelectionSetTest {
    private val front = floatArrayOf(
        -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f
    )
    private val right = floatArrayOf(
        1f,-1f,1f, 1f,-1f,-1f, 1f,1f,-1f, 1f,1f,1f
    )

    @Test
    fun addKeepsSeparateFaceLoopsAndAccumulatesSelection() {
        val selected = FaceSelectionSet.empty("cube").add(front).add(right)
        assertEquals(2, selected.faces.size)
        assertEquals(6, selected.uniqueVertices.size / 3)
    }

    @Test
    fun duplicateFaceIsNotAddedEvenWhenVertexOrderIsReversed() {
        val reversed = floatArrayOf(
            front[9],front[10],front[11], front[6],front[7],front[8],
            front[3],front[4],front[5], front[0],front[1],front[2]
        )
        val selected = FaceSelectionSet.empty("cube").add(front).add(reversed)
        assertEquals(1, selected.faces.size)
        assertTrue(selected.contains(reversed))
    }

    @Test
    fun malformedOrNonFiniteFacesAreRejected() {
        val selected = FaceSelectionSet.empty("cube").add(floatArrayOf(0f,0f,0f,1f,1f,1f))
        assertEquals(0, selected.faces.size)
        assertFalse(selected.contains(floatArrayOf(0f,0f,0f, Float.NaN,1f,0f, 1f,0f,0f)))
    }
}
