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
    @Test
    fun solvesSecondRootBranchWithoutMovingFirstRootOrItsBones() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Left Bone 1")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Left Bone 2")!!
            .addRootJoint(Vector3(5f, 0f, 0f), "Right Root")!!
        val rightRoot = rig.rootJoints.single { it.name == "Right Root" }
        val withRightChain = rig.appendJointTo(rightRoot.id, Vector3(5f, 1f, 0f), "Right Bone 1")!!
            .appendJointTo(rig.joints.last().id, Vector3(5f, 2f, 0f), "Right Bone 2")!!
        val leftBranchBefore = withRightChain.joints.filter { it.id !in withRightChain.rootJoints.map { root -> root.id } &&
            it.id !in withRightChain.joints.filter { joint -> joint.name.startsWith("Right") }.map { joint -> joint.id }
        }.associate { it.id to it.position }
        val targetId = withRightChain.joints.single { it.name == "Right Bone 2" }.id

        val result = ManualRigSolver.solveToTarget(withRightChain, targetId, Vector3(6f, 1f, 0f))

        assertNotNull(result)
        val solved = result!!.rig
        assertEquals(Vector3(0f, 0f, 0f), solved.rootJoints.single { it.name == "Root Joint" }.position)
        assertEquals(Vector3(5f, 0f, 0f), solved.rootJoints.single { it.name == "Right Root" }.position)
        leftBranchBefore.forEach { (id, position) ->
            assertEquals(position, solved.joints.single { it.id == id }.position)
        }
        assertTrue(solved.isValid())
    }

    @Test
    fun movingWristHandleCarriesUnlockedHandAndFingerDescendants() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Arm")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Wrist")!!
        val wrist = rig.joints.last()
        val withHand = rig.appendJointTo(wrist.id, Vector3(0f, 2.5f, 0f), "Hand")!!
        val hand = withHand.joints.last()
        val withFinger = withHand.appendJointTo(hand.id, Vector3(0.5f, 2.5f, 0f), "Finger")!!
        val finger = withFinger.joints.last()
        val oldHandOffset = Vector3(hand.position.x - wrist.position.x, hand.position.y - wrist.position.y, hand.position.z - wrist.position.z)
        val oldFingerOffset = Vector3(finger.position.x - hand.position.x, finger.position.y - hand.position.y, finger.position.z - hand.position.z)

        val result = ManualRigSolver.solveToTarget(withFinger, wrist.id, Vector3(0.5f, 1.8f, 0f))

        assertNotNull(result)
        val solved = result!!.rig
        val movedWrist = solved.joints.single { it.id == wrist.id }
        val movedHand = solved.joints.single { it.id == hand.id }
        val movedFinger = solved.joints.single { it.id == finger.id }
        assertEquals(oldHandOffset.x, movedHand.position.x - movedWrist.position.x, 0.0001f)
        assertEquals(oldHandOffset.y, movedHand.position.y - movedWrist.position.y, 0.0001f)
        assertEquals(oldFingerOffset.x, movedFinger.position.x - movedHand.position.x, 0.0001f)
        assertEquals(oldFingerOffset.y, movedFinger.position.y - movedHand.position.y, 0.0001f)
        assertTrue(solved.isValid())
    }

    @Test
    fun lockedSelectedBoneCannotBeMovedByItsHandle() {
        val rig = rigWithHandle(Vector3(1f, 1f, 0f))
        val lockedRig = rig.copy(joints = rig.joints.map { joint ->
            if (joint.id == rig.joints.last().id) joint.copy(locked = true) else joint
        })
        assertEquals(null, ManualRigSolver.solveToTarget(lockedRig, lockedRig.joints.last().id, Vector3(1f, 1f, 0f)))
    }

    @Test
    fun unlockedRootStillActsAsStableSolverAnchor() {
        val rig = rigWithHandle(Vector3(1f, 1f, 0f))
        val unlockedRoot = rig.copy(joints = rig.joints.map { joint ->
            if (joint.role == RigJointRole.ROOT) joint.copy(locked = false) else joint
        })
        val originalRoot = unlockedRoot.rootJoint!!.position

        val result = ManualRigSolver.solveToTarget(
            unlockedRoot,
            unlockedRoot.joints.last().id,
            Vector3(1f, 1f, 0f)
        )

        assertNotNull(result)
        assertEquals(originalRoot, result!!.rig.rootJoint!!.position)
        assertTrue(result.rig.isValid())
    }

    @Test
    fun lockedIntermediateBoneAnchorsOnlyTheDescendantChain() {
        val rig = rigWithHandle(Vector3(1f, 1f, 0f))
        val middle = rig.joints[1]
        val lockedRig = rig.copy(joints = rig.joints.map { joint ->
            if (joint.id == middle.id) joint.copy(locked = true) else joint
        })
        val lockedPosition = middle.position

        val result = ManualRigSolver.solveToTarget(
            lockedRig,
            lockedRig.joints.last().id,
            Vector3(1f, 1.5f, 0f)
        )

        assertNotNull(result)
        assertEquals(lockedPosition, result!!.rig.joints.single { it.id == middle.id }.position)
        assertTrue(result.rig.isValid())
    }

}
