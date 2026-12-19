package com.crafts3d.ph.scene

import org.junit.Assert.*
import org.junit.Test

class TwoBoneIkSolverTest {
    @Test fun preservesBothSegmentLengthsAndUsesPoleSide() {
        val root = IkVector3(0f, 0f, 0f)
        val middle = IkVector3(0f, 1f, 0f)
        val end = IkVector3(0f, 2f, 0f)
        val result = TwoBoneIkSolver.solve(root, middle, end, IkVector3(1f, 1f, 0f), IkVector3(0f, 0f, 2f))
        assertNotNull(result)
        result!!
        assertEquals(1f, (result.middlePosition - root).length(), 1e-4f)
        assertEquals(1f, (result.endPosition - result.middlePosition).length(), 1e-4f)
        assertTrue("pole should select positive Z bend", result.middlePosition.z > 0f)
    }

    @Test fun clampsUnreachableTargetWithoutChangingBoneLengths() {
        val root = IkVector3(0f, 0f, 0f)
        val middle = IkVector3(0f, 1f, 0f)
        val end = IkVector3(0f, 2f, 0f)
        val result = TwoBoneIkSolver.solve(root, middle, end, IkVector3(0f, 8f, 0f), IkVector3(1f, 0f, 0f))
        assertNotNull(result)
        result!!
        assertEquals(1f, (result.middlePosition - root).length(), 1e-4f)
        assertEquals(1f, (result.endPosition - result.middlePosition).length(), 1e-4f)
        assertFalse(result.reachable)
    }

    @Test fun rejectsZeroLengthSegments() {
        assertNull(TwoBoneIkSolver.solve(
            IkVector3(0f, 0f, 0f), IkVector3(0f, 0f, 0f), IkVector3(0f, 1f, 0f),
            IkVector3(1f, 1f, 0f), IkVector3(0f, 0f, 1f)
        ))
    }
}
