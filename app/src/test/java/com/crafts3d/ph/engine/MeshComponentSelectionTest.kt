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
    fun doubleTapLocksOneFaceAndOneOppositeTapUpgradesToDualLock() {
        val state = MeshComponentSelectionState()

        assertEquals(FacePairStage.FIRST_FACE_SELECTED, state.recordFaceTap("cube", front).stage)
        assertEquals(FacePairStage.SINGLE_FACE_LOCKED, state.recordFaceTap("cube", front.copyOf()).stage)
        val locked = state.recordFaceTap("cube", back)
        assertEquals(FacePairStage.PAIR_LOCKED, locked.stage)
        assertNotNull(locked.firstFace)
        assertNotNull(locked.secondFace)
    }

    @Test
    fun doubleTapCompletesSingleFaceLockWithoutRequiringAnOppositeFace() {
        val state = MeshComponentSelectionState()

        assertEquals(FacePairStage.FIRST_FACE_SELECTED, state.recordFaceTap("cube", front).stage)
        val locked = state.recordFaceTap("cube", front.copyOf())
        assertEquals(FacePairStage.SINGLE_FACE_LOCKED, locked.stage)
        assertNotNull(locked.firstFace)
        assertNull(locked.secondFace)
    }

    @Test
    fun oneOppositeTapAfterDoubleTapCompletesDualFaceLock() {
        val state = MeshComponentSelectionState()
        state.recordFaceTap("cube", front)
        assertEquals(FacePairStage.SINGLE_FACE_LOCKED, state.recordFaceTap("cube", front.copyOf()).stage)

        val dualLocked = state.recordFaceTap("cube", back)
        assertEquals(FacePairStage.PAIR_LOCKED, dualLocked.stage)
        assertNotNull(dualLocked.firstFace)
        assertNotNull(dualLocked.secondFace)
    }

    @Test
    fun adjacentFaceIsRejectedAndSingleFaceLockRemainsActive() {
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
    fun triangleFaceCannotEnterQuadPairWorkflow() {
        val state = MeshComponentSelectionState()
        val triangle = floatArrayOf(0f, 0f, 1f, 1f, 0f, 1f, 0f, 1f, 1f)

        assertEquals(FacePairStage.EMPTY, state.recordFaceTap("cube", triangle).stage)
    }

    @Test
    fun tappingDifferentFaceBeforeLockRestartsFirstFaceSelection() {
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
}
