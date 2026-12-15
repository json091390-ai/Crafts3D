package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class ManualRigSolverTest {
    private fun rigWithHandle(target: Vector3): ManualRig =
        ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!
            .createIkHandle(target)!!

    private fun distance(a: Vector3, b: Vector3): Float {
        val x = a.x - b.x
        val y = a.y - b.y
        val z = a.z - b.z
        return sqrt(x * x + y * y + z * z)
    }

    @Test
    fun solvesReachableTargetWithoutMovingLockedRootOrChangingBoneLengths() {
        val rig = rigWithHandle(Vector3(1f, 1f, 0f))
        val originalLengths = listOf(
            distance(rig.joints[0].position, rig.joints[1].position),
            distance(rig.joints[1].position, rig.joints[2].position)
        )
        val handle = rig.ikHandles.single()

        val result = ManualRigSolver.solve(rig, handle.id)

        assertNotNull(result)
        val solved = result!!
        assertTrue(solved.reachedTarget)
        assertEquals(rig.rootJoint!!.position, solved.rig.rootJoint!!.position)
        assertEquals(originalLengths[0], distance(solved.rig.joints[0].position, solved.rig.joints[1].position), 0.0001f)
        assertEquals(originalLengths[1], distance(solved.rig.joints[1].position, solved.rig.joints[2].position), 0.0001f)
        assertTrue(distance(solved.rig.joints.last().position, handle.position) <= 0.001f)
        assertTrue(solved.rig.isValid())
    }

    @Test
    fun clampsUnreachableTargetToMaximumChainReach() {
        val rig = rigWithHandle(Vector3(10f, 0f, 0f))
        val handle = rig.ikHandles.single()

        val result = ManualRigSolver.solve(rig, handle.id)

        assertNotNull(result)
        assertFalse(result!!.reachedTarget)
        assertEquals(2f, distance(result.rig.rootJoint!!.position, result.rig.joints.last().position), 0.0001f)
        assertTrue(result.rig.isValid())
    }

    @Test
    fun rejectsMissingHandleAndInvalidIterationSettings() {
        val rig = rigWithHandle(Vector3(1f, 1f, 0f))
        assertEquals(null, ManualRigSolver.solve(rig, "missing"))
        assertEquals(null, ManualRigSolver.solve(rig, rig.ikHandles.single().id, maxIterations = 0))
    }
}
