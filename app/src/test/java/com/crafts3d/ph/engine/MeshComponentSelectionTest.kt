package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MeshComponentSelectionTest {
    private val front = floatArrayOf(
        -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f
    )
    private val back = floatArrayOf(
        1f, -1f, -1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f
    )

    @Test
    fun doubleTapLocksSingleFaceThenOppositeTapUpgradesToDualLock() {
        val state = MeshComponentSelectionState()

        assertEquals(FacePairStage.FIRST_FACE_SELECTED, state.recordFaceTap("cube", front).stage)
        assertEquals(FacePairStage.SINGLE_FACE_LOCKED, state.recordFaceTap("cube", front.copyOf()).stage)
        val locked = state.recordFaceTap("cube", back)
        assertEquals(FacePairStage.PAIR_LOCKED, locked.stage)
        assertNotNull(locked.firstFace)
        assertNotNull(locked.secondFace)
    }

    @Test
    fun adjacentFaceIsRejectedAndSingleLockRemains() {
        val state = MeshComponentSelectionState()
        val right = floatArrayOf(
            1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f
        )

        state.recordFaceTap("cube", front)
        state.recordFaceTap("cube", front.copyOf())
        val result = state.recordFaceTap("cube", right)

        assertEquals(FacePairStage.SINGLE_FACE_LOCKED, result.stage)
        assertNull(result.secondFace)
        assertEquals("Single face remains locked — selected face is not opposite", result.message)
    }

    @Test
    fun singleFaceLockGeometryFollowsExtrudedCap() {
        val state = MeshComponentSelectionState()
        state.recordFaceTap("cube", front)
        state.recordFaceTap("cube", front.copyOf())
        val movedCap = front.copyOf().also {
            for (index in 2 until it.size step 3) it[index] += 0.5f
        }

        assertEquals(true, state.updateSingleLockedFaceGeometry(movedCap))
        val snapshot = state.facePairSnapshot()
        assertEquals(FacePairStage.SINGLE_FACE_LOCKED, snapshot.stage)
        assertEquals(movedCap.toList(), snapshot.firstFace!!.toList())
        assertNull(snapshot.secondFace)
    }

    @Test
    fun triangleFaceCannotEnterQuadPairWorkflow() {
        val state = MeshComponentSelectionState()
        val triangle = floatArrayOf(0f, 0f, 1f, 1f, 0f, 1f, 0f, 1f, 1f)

        assertEquals(FacePairStage.EMPTY, state.recordFaceTap("cube", triangle).stage)
    }

    @Test
    fun tappingDifferentFaceBeforeSingleLockRestartsFirstFaceSelection() {
        val state = MeshComponentSelectionState()
        state.recordFaceTap("cube", front)
        val next = state.recordFaceTap("cube", back)

        assertEquals(FacePairStage.FIRST_FACE_SELECTED, next.stage)
        assertEquals(back.toList(), next.firstFace!!.toList())
        assertNull(next.secondFace)
    }

    @Test
    fun lockedPairCanRefreshItsFaceGeometryAfterExtrusion() {
        val state = MeshComponentSelectionState()
        state.recordFaceTap("cube", front)
        state.recordFaceTap("cube", front)
        state.recordFaceTap("cube", back)
        val movedFront = front.copyOf().also { for (i in 2 until it.size step 3) it[i] -= 0.25f }
        val movedBack = back.copyOf().also { for (i in 2 until it.size step 3) it[i] += 0.25f }

        assertEquals(true, state.updateLockedFaceGeometry(movedFront, movedBack))
        val refreshed = state.facePairSnapshot()
        assertEquals(FacePairStage.PAIR_LOCKED, refreshed.stage)
        assertEquals(movedFront.toList(), refreshed.firstFace!!.toList())
        assertEquals(movedBack.toList(), refreshed.secondFace!!.toList())
    }

    @Test
    fun pairLockSurvivesSelectionModeChangesUntilExplicitUnlock() {
        val state = MeshComponentSelectionState()
        state.recordFaceTap("cube", front)
        state.recordFaceTap("cube", front)
        state.recordFaceTap("cube", back)

        state.setMode(MeshSelectionMode.EDGE)
        assertEquals(FacePairStage.PAIR_LOCKED, state.facePairSnapshot().stage)

        state.unlockFacePair()
        assertEquals(FacePairStage.EMPTY, state.facePairSnapshot().stage)
    }

    @Test
    fun tappingAnotherObjectStartsANewPairSequence() {
        val state = MeshComponentSelectionState()
        state.recordFaceTap("cube", front)
        state.recordFaceTap("cube", front)
        val next = state.recordFaceTap("other", back)

        assertEquals(FacePairStage.FIRST_FACE_SELECTED, next.stage)
        assertEquals("other", next.objectId)
    }
    @Test
    fun faceBoxSelectionAddsDistinctFacesAndDeduplicatesSharedVertices() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.FACE)
        val left = floatArrayOf(
            -1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, -1f, 1f, 1f
        )
        val right = floatArrayOf(
            0f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, 0f, 1f, 1f
        )

        state.selectFaces("cube", listOf(left))
        state.selectFaces("cube", listOf(right, left.copyOf()))

        val selected = state.faceSelectionSnapshot()!!
        assertEquals(2, selected.faces.size)
        // The two adjacent quads share two vertices, so six unique vertices remain.
        assertEquals(18, selected.uniqueVertices.size)
        assertEquals(selected.uniqueVertices.toList(), state.snapshot()!!.positions.toList())
    }

    @Test
    fun faceBoxSelectionAddsToPreviouslyTappedFace() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.FACE)
        val side = floatArrayOf(
            1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f
        )

        state.select("cube", front)
        state.selectFaces("cube", listOf(side))

        assertEquals(2, state.faceSelectionSnapshot()!!.faces.size)
    }

    @Test
    fun faceBoxSelectionIsIncludedInUndoHistorySnapshot() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.FACE)
        state.selectFaces("cube", listOf(front))
        val history = state.historySnapshot()

        state.clear()
        assertNull(state.snapshot())

        state.restoreHistorySnapshot(history)
        assertEquals(1, state.faceSelectionSnapshot()!!.faces.size)
        assertEquals(front.toList(), state.faceSelectionSnapshot()!!.faces.single().toList())
    }

    @Test
    fun vertexModeAcceptsMultipleBoxSelectedVertices() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.VERTEX)
        val fourTopVertices = floatArrayOf(
            -1f, 1f, -1f,
             1f, 1f, -1f,
             1f, 1f,  1f,
            -1f, 1f,  1f
        )

        state.select("cube", fourTopVertices)

        assertEquals(12, state.snapshot()!!.positions.size)
        assertEquals(MeshSelectionMode.VERTEX, state.snapshot()!!.mode)
    }

    @Test
    fun vertexModeRejectsIncompleteOrEmptyVertexPositionLists() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.VERTEX)

        state.select("cube", floatArrayOf(0f, 1f))
        assertNull(state.snapshot())

        state.select("cube", floatArrayOf())
        assertNull(state.snapshot())
    }

    @Test
    fun manualVertexTapTogglesOnlyThatVertexAndPreservesOtherSelections() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.VERTEX)

        state.toggleVertex("cube", floatArrayOf(0f, 0f, 0f))
        state.toggleVertex("cube", floatArrayOf(1f, 0f, 0f))
        assertEquals(
            listOf(0f, 0f, 0f, 1f, 0f, 0f),
            state.snapshot()!!.positions.toList()
        )

        state.toggleVertex("cube", floatArrayOf(0.000001f, 0f, 0f))
        assertEquals(listOf(1f, 0f, 0f), state.snapshot()!!.positions.toList())
    }

    @Test
    fun vertexSelectionIsClearedOnlyWhenComponentModeChanges() {
        val state = MeshComponentSelectionState()
        state.setMode(MeshSelectionMode.VERTEX)
        state.toggleVertex("cube", floatArrayOf(0f, 0f, 0f))

        assertNotNull(state.snapshot())
        state.setMode(MeshSelectionMode.FACE)
        assertNull(state.snapshot())
    }

}
