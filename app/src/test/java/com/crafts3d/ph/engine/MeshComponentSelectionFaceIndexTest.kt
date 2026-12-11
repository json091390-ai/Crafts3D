package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshComponentSelectionFaceIndexTest {
    @Test
    fun faceSelectionRetainsStableTopologyIndex() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.FACE)
        val positions = floatArrayOf(0f,0f,0f, 1f,0f,0f, 1f,1f,0f, 0f,1f,0f)
        state.select("shape-a", positions, faceIndex = 7)
        val selected = state.snapshot()
        assertNotNull(selected)
        assertEquals(7, selected?.faceIndex)
        assertEquals("shape-a", selected?.objectId)
    }

    @Test
    fun selectionListenerRunsWhenFaceChanges() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.FACE)
        var calls = 0
        state.setSelectionChangeListener { calls++ }
        state.select("shape-a", floatArrayOf(0f,0f,0f, 1f,0f,0f, 1f,1f,0f, 0f,1f,0f), 2)
        assertTrue(calls > 0)
    }
}
