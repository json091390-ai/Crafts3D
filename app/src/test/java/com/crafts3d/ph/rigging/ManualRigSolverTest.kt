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
    fun updatesMovableBoneOrientationToFollowSolvedSegmentButKeepsRootAnchored() {
        // Offset the target in both axes so FABRIK must bend the intermediate joint.
        // The earlier (1, 1, 0) target allowed the initial middle joint to remain
        // on the same incoming segment, so it did not exercise orientation updates.
        val target = Vector3(1.5f, 0.5f, 0f)
        val rig = rigWithHandle(target)
        val rootBefore = rig.joints.first()
        val upperBefore = rig.joints[1]
        val result = ManualRigSolver.solveToTarget(
            rig, rig.joints.last().id, target
        )

        assertNotNull(result)
        val solved = result!!.rig
        val rootAfter = solved.joints.single { it.id == rootBefore.id }
        val upperAfter = solved.joints.single { it.id == upperBefore.id }

        assertEquals(rootBefore.position, rootAfter.position)
        assertEquals(rootBefore.rotation, rootAfter.rotation)
        assertTrue(upperAfter.rotation != upperBefore.rotation)
        assertTrue(solved.isValid())
    }

    @Test
    fun selectedArmHandleDoesNotTranslateTorsoOrOppositeLimbs() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val spineRig = root.appendJoint(Vector3(0f, 1f, 0f), "Spine")!!
        val spine = spineRig.joints.single { it.name == "Spine" }
        val chestRig = spineRig.appendJoint(Vector3(0f, 2f, 0f), "Chest")!!
        val chest = chestRig.joints.single { it.name == "Chest" }
        val neckRig = chestRig.appendJointTo(chest.id, Vector3(0f, 3f, 0f), "Neck")!!
        val neck = neckRig.joints.single { it.name == "Neck" }
        val leftRig = neckRig.appendJointTo(chest.id, Vector3(-1f, 2f, 0f), "Left Shoulder")!!
        val left = leftRig.joints.single { it.name == "Left Shoulder" }
        val rightRig = leftRig.appendJointTo(chest.id, Vector3(1f, 2f, 0f), "Right Shoulder")!!
        val right = rightRig.joints.single { it.name == "Right Shoulder" }
        val elbowRig = rightRig.appendJointTo(right.id, Vector3(2f, 2f, 0f), "Elbow")!!
        val elbow = elbowRig.joints.single { it.name == "Elbow" }
        val wristRig = elbowRig.appendJointTo(elbow.id, Vector3(3f, 2f, 0f), "Wrist")!!
        val wrist = wristRig.joints.single { it.name == "Wrist" }
        val before = wristRig.joints.associate { it.id to it.position }

        val result = ManualRigSolver.solveToTarget(wristRig, wrist.id, Vector3(2.6f, 2.7f, 0f))

        assertNotNull(result)
        val solved = result!!.rig
        for (fixed in listOf(spine, chest, neck, left)) {
            assertEquals(before.getValue(fixed.id), solved.joints.single { it.id == fixed.id }.position)
        }
        assertTrue(distance(before.getValue(right.id), solved.joints.single { it.id == right.id }.position) > 0.0001f)
        assertTrue(distance(before.getValue(elbow.id), solved.joints.single { it.id == elbow.id }.position) > 0.0001f)
        assertTrue(solved.isValid())
    }

    @Test
    fun lockedChildBoneBlocksIkSolveWithoutChangingRigPose() {
        val base = rigWithHandle(Vector3(1f, 1f, 0f))
        val wrist = base.joints.last()
        val lockedRig = base.copy(joints = base.joints.map {
            if (it.id == wrist.id) it.copy(locked = true) else it
        })
        val result = ManualRigSolver.solve(lockedRig, lockedRig.ikHandles.single().id)
        assertEquals(null, result)
    }

    @Test
    fun lockedIntermediateBoneBecomesFixedAnchorForUnlockedDescendants() {
        val base = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Shoulder")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Elbow")!!
            .appendJoint(Vector3(0f, 3f, 0f), "Wrist")!!
        val elbow = base.joints.single { it.name == "Elbow" }
        val wrist = base.joints.single { it.name == "Wrist" }
        fun bindMatrix(position: Vector3): List<Float> = listOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            position.x, position.y, position.z, 1f
        )
        val lockedElbow = elbow.copy(
            locked = true,
            rotation = Vector3(12f, 23f, 34f),
            scale = Vector3(1.1f, 0.9f, 1.2f),
            bindWorldMatrix = bindMatrix(elbow.position),
            bindPoseMatrix = bindMatrix(elbow.position)
        )
        val lockedRig = base.copy(joints = base.joints.map {
            if (it.id == elbow.id) lockedElbow else it
        })
        val originalRoot = lockedRig.rootJoint!!.position

        val result = ManualRigSolver.solveToTarget(
            lockedRig, wrist.id, Vector3(1f, 2.5f, 0f)
        )

        assertNotNull(result)
        val solved = result!!.rig
        assertEquals(originalRoot, solved.rootJoint!!.position)
        // Locking preserves the entire world-space joint record, including the
        // imported bind matrices consumed by glTF skinning—not only its position.
        assertEquals(lockedElbow, solved.joints.single { it.id == elbow.id })
        assertTrue(distance(solved.joints.single { it.id == wrist.id }.position, wrist.position) > 0.0001f)
        assertTrue(solved.isValid())
    }

    @Test
    fun branchingJointAnchorsItsSiblingBranchWhileSelectedLimbMoves() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val spineRig = root.appendJoint(Vector3(0f, 1f, 0f), "Spine")!!
        val spine = spineRig.joints.single { it.name == "Spine" }
        val chestRig = spineRig.appendJoint(Vector3(0f, 2f, 0f), "Chest")!!
        val chest = chestRig.joints.single { it.name == "Chest" }
        val neckRig = chestRig.appendJointTo(chest.id, Vector3(0f, 3f, 0f), "Neck")!!
        val neck = neckRig.joints.single { it.name == "Neck" }
        val oppositeArmRig = neckRig.appendJointTo(chest.id, Vector3(-1f, 2f, 0f), "Opposite Arm")!!
        val oppositeArm = oppositeArmRig.joints.single { it.name == "Opposite Arm" }
        val shoulderRig = oppositeArmRig.appendJointTo(chest.id, Vector3(1f, 2f, 0f), "Shoulder")!!
        val shoulder = shoulderRig.joints.single { it.name == "Shoulder" }
        val elbowRig = shoulderRig.appendJointTo(shoulder.id, Vector3(2f, 2f, 0f), "Elbow")!!
        val elbow = elbowRig.joints.single { it.name == "Elbow" }
        val wristRig = elbowRig.appendJointTo(elbow.id, Vector3(3f, 2f, 0f), "Wrist")!!
        val wrist = wristRig.joints.single { it.name == "Wrist" }
        val legRig = wristRig.appendJointTo(root.joints.first().id, Vector3(0f, -1f, 0f), "Leg")!!
        val leg = legRig.joints.single { it.name == "Leg" }
        val footRig = legRig.appendJointTo(leg.id, Vector3(0f, -2f, 0f), "Foot")!!
        val foot = footRig.joints.single { it.name == "Foot" }
        val before = footRig.joints.associate { it.id to it.position }

        val result = ManualRigSolver.solveToTarget(
            footRig, wrist.id, Vector3(2.6f, 2.7f, 0f)
        )

        assertNotNull(result)
        val solved = result!!.rig
        for (fixed in listOf(spine, chest, neck, oppositeArm, leg, foot)) {
            assertEquals(before.getValue(fixed.id), solved.joints.single { it.id == fixed.id }.position)
        }
        assertTrue(distance(before.getValue(shoulder.id), solved.joints.single { it.id == shoulder.id }.position) > 0.0001f)
        assertTrue(distance(before.getValue(elbow.id), solved.joints.single { it.id == elbow.id }.position) > 0.0001f)
        assertTrue(solved.isValid())
    }

    @Test
    fun lockedSideBranchAndItsDescendantsStayFixedDuringIkSolve() {
        val base = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Shoulder")!!
        val shoulder = base.joints.single { it.name == "Shoulder" }
        val branched = base.appendJointTo(shoulder.id, Vector3(0f, 2f, 0f), "Wrist")!!
            .appendJointTo(shoulder.id, Vector3(1f, 1f, 0f), "Locked Side")!!
        val wrist = branched.joints.single { it.name == "Wrist" }
        val side = branched.joints.single { it.name == "Locked Side" }
        val withTip = branched.appendJointTo(side.id, Vector3(2f, 1f, 0f), "Side Tip")!!
        val sideTip = withTip.joints.single { it.name == "Side Tip" }
        val lockedRig = withTip.copy(joints = withTip.joints.map {
            if (it.id == side.id) it.copy(locked = true) else it
        })

        val result = ManualRigSolver.solveToTarget(lockedRig, wrist.id, Vector3(1f, 1.5f, 0f))

        assertNotNull(result)
        assertEquals(side.position, result!!.rig.joints.single { it.id == side.id }.position)
        assertEquals(sideTip.position, result.rig.joints.single { it.id == sideTip.id }.position)
        assertTrue(result.rig.isValid())
    }

    @Test
    fun clampsUnreachableTargetToMaximumChainReach() {
        val rig = rigWithHandle(Vector3(10f, 0f, 0f))
        val handle = rig.ikHandles.single()

        val result = ManualRigSolver.solve(rig, handle.id)

        assertNotNull(result)
        assertFalse(result!!.reachedTarget)
        val solvedReach = distance(result.rig.rootJoint!!.position, result.rig.joints.last().position)
        assertTrue("full extension must retain a small stability margin", solvedReach < 2f)
        assertTrue(solvedReach > 1.98f)
        assertTrue(result.rig.isValid())
    }

    @Test
    fun poleTargetControlsElbowBendPlaneWithoutChangingArmSegmentLengths() {
        val base = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Elbow")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Wrist")!!
        val elbow = base.joints.single { it.name == "Elbow" }
        val wrist = base.joints.single { it.name == "Wrist" }
        val rig = base.copy(poleTargets = listOf(
            RigPoleTarget(targetJointId = wrist.id, position = Vector3(1f, 0f, 0f))
        ))

        val result = ManualRigSolver.solveToTarget(rig, wrist.id, Vector3(1f, 1f, 0f))

        assertNotNull(result)
        val solved = result!!.rig
        val solvedRoot = solved.rootJoint!!.position
        val solvedElbow = solved.joints.single { it.id == elbow.id }.position
        val solvedWrist = solved.joints.single { it.id == wrist.id }.position
        assertTrue("elbow should bend toward the pole side", solvedElbow.x > 0.5f)
        assertEquals(1f, distance(solvedRoot, solvedElbow), 0.0001f)
        assertEquals(1f, distance(solvedElbow, solvedWrist), 0.0001f)
        assertTrue(solved.isValid())
    }

    @Test
    fun mirroredLegChainsKeepTheSameRestPoseKneeBendSideWhenHandlesMoveUpward() {
        fun makeLeg(side: String, x: Float): ManualRig {
            return ManualRig.create(Vector3(x, 2f, 0f), "$side Root")
                ?.appendJoint(Vector3(x, 1f, 0f), "$side Thigh")
                ?.appendJoint(Vector3(x, 0.15f, 0.25f), "$side Knee")
                ?.appendJoint(Vector3(x, 0f, 0f), "$side Foot")
                ?: error("leg rig creation failed")
        }
        val left = makeLeg("Left", 0.2f)
        val right = makeLeg("Right", -0.2f)
        val results = listOf(left, right).map { rig ->
            val foot = rig.endJoints.single()
            ManualRigSolver.solveToTarget(rig, foot.id, Vector3(foot.position.x, 0.8f, 0f))
        }
        assertTrue(results.all { it != null })
        results.filterNotNull().forEachIndexed { index, result ->
            val original = if (index == 0) left else right
            val originalThigh = original.joints.single { it.name.endsWith("Thigh") }.position
            val originalKnee = original.joints.single { it.name.endsWith("Knee") }.position
            val originalFoot = original.joints.single { it.name.endsWith("Foot") }.position
            val knee = result.rig.joints.single { it.name.endsWith("Knee") }.position
            assertTrue("both knees must retain the authored forward bend side", knee.z > 0f)
            val thigh = result.rig.joints.single { it.name.endsWith("Thigh") }.position
            val foot = result.rig.joints.single { it.name.endsWith("Foot") }.position
            assertEquals(distance(originalThigh, originalKnee), distance(thigh, knee), 0.0002f)
            assertEquals(distance(originalKnee, originalFoot), distance(knee, foot), 0.0002f)
            assertTrue(result.rig.isValid())
        }
    }

    @Test
    fun independentHandHandleSolvesUnlockedBip001StyleArmWithoutMovingTorsoOrOppositeBranch() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val spineRig = root.appendJoint(Vector3(0f, 1f, 0f), "Bip001 Spine")!!
        val spine = spineRig.joints.single { it.name == "Bip001 Spine" }
        val chestRig = spineRig.appendJoint(Vector3(0f, 2f, 0f), "Bip001 Spine2")!!
        val chest = chestRig.joints.single { it.name == "Bip001 Spine2" }
        val neckRig = chestRig.appendJointTo(chest.id, Vector3(0f, 3f, 0f), "Bip001 Neck")!!
        val neck = neckRig.joints.single { it.name == "Bip001 Neck" }
        val oppositeArmRig = neckRig.appendJointTo(chest.id, Vector3(1f, 2f, 0f), "Bip001 R UpperArm")!!
        val oppositeArm = oppositeArmRig.joints.single { it.name == "Bip001 R UpperArm" }
        val clavicleRig = oppositeArmRig.appendJointTo(chest.id, Vector3(-1f, 2f, 0f), "Bip001 L Clavicle")!!
        val clavicle = clavicleRig.joints.single { it.name == "Bip001 L Clavicle" }
        val upperArmRig = clavicleRig.appendJointTo(clavicle.id, Vector3(-2f, 2f, 0f), "Bip001 L UpperArm")!!
        val upperArm = upperArmRig.joints.single { it.name == "Bip001 L UpperArm" }
        val forearmRig = upperArmRig.appendJointTo(upperArm.id, Vector3(-3f, 2f, 0f), "Bip001 L Forearm")!!
        val forearm = forearmRig.joints.single { it.name == "Bip001 L Forearm" }
        val handRig = forearmRig.appendJointTo(forearm.id, Vector3(-4f, 2f, 0f), "Bip001 L Hand")!!
        val hand = handRig.joints.single { it.name == "Bip001 L Hand" }
        val original = handRig.joints.associate { it.id to it.position }
        val lengths = listOf(
            distance(chest.position, clavicle.position),
            distance(clavicle.position, upperArm.position),
            distance(upperArm.position, forearm.position),
            distance(forearm.position, hand.position)
        )
        val withHandle = handRig.createBoneHandleForJoint(
            hand.id, hand.position, "Bip001LHand_12HandleBone"
        )!!
        val withPole = withHandle.copy(poleTargets = listOf(
            RigPoleTarget(targetJointId = hand.id, position = Vector3(-3f, 3f, 0f))
        ))

        // Only the root is locked by default. The clavicle, upper arm, forearm,
        // and hand remain unlocked, matching the user's no-lock reproduction.
        assertTrue(withPole.joints.single { it.id == upperArm.id }.locked.not())
        assertTrue(withPole.joints.single { it.id == forearm.id }.locked.not())
        val result = ManualRigSolver.solveToTarget(
            withPole, hand.id, Vector3(-3.4f, 2.8f, 0f)
        )

        assertNotNull(result)
        val solved = result!!.rig
        for (fixed in listOf(spine, chest, neck, oppositeArm)) {
            assertEquals(original.getValue(fixed.id), solved.joints.single { it.id == fixed.id }.position)
        }
        assertTrue(distance(original.getValue(upperArm.id), solved.joints.single { it.id == upperArm.id }.position) > 0.0001f)
        assertTrue(distance(original.getValue(forearm.id), solved.joints.single { it.id == forearm.id }.position) > 0.0001f)
        val solvedClavicle = solved.joints.single { it.id == clavicle.id }.position
        val solvedUpperArm = solved.joints.single { it.id == upperArm.id }.position
        val solvedForearm = solved.joints.single { it.id == forearm.id }.position
        val solvedHand = solved.joints.single { it.id == hand.id }.position
        assertEquals(lengths[0], distance(chest.position, solvedClavicle), 0.0001f)
        assertEquals(lengths[1], distance(solvedClavicle, solvedUpperArm), 0.0001f)
        assertEquals(lengths[2], distance(solvedUpperArm, solvedForearm), 0.0001f)
        assertEquals(lengths[3], distance(solvedForearm, solvedHand), 0.0001f)
        assertTrue("hand should approach the requested target", distance(solvedHand, Vector3(-3.4f, 2.8f, 0f)) < 0.01f)
        assertTrue(solved.isValid())
    }

    @Test
    fun rejectsMissingHandleAndInvalidIterationSettings() {
        val rig = rigWithHandle(Vector3(1f, 1f, 0f))
        assertEquals(null, ManualRigSolver.solve(rig, "missing"))
        assertEquals(null, ManualRigSolver.solve(rig, rig.ikHandles.single().id, maxIterations = 0))
    }

    @Test
    fun movingWristHandleCarriesHandAndFingerDescendantsWithWrist() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val upper = root.appendJoint(Vector3(0f, 1f, 0f), "Upper Arm")!!
        val wristRig = upper.appendJoint(Vector3(0f, 2f, 0f), "Wrist")!!
        val wrist = wristRig.joints.single { it.name == "Wrist" }
        val handRig = wristRig.appendJointTo(wrist.id, Vector3(0.25f, 2f, 0f), "Palm")!!
        val palm = handRig.joints.single { it.name == "Palm" }
        val fingerRig = handRig.appendJointTo(palm.id, Vector3(0.5f, 2f, 0f), "Finger 1")!!
        val finger = fingerRig.joints.single { it.name == "Finger 1" }
        val completeRig = fingerRig.appendJointTo(finger.id, Vector3(0.75f, 2f, 0f), "Finger Tip")!!
        val withHandle = completeRig.createBoneHandleForJoint(
            wrist.id, Vector3(0.4f, 2f, 0f), "Wrist Handle"
        )!!
        val originalPositions = withHandle.joints.associate { it.id to it.position }

        val result = ManualRigSolver.solveToTarget(withHandle, wrist.id, Vector3(1f, 1.5f, 0f))

        assertNotNull(result)
        val solved = result!!.rig
        val solvedWrist = solved.joints.single { it.id == wrist.id }.position
        val solvedPalm = solved.joints.single { it.id == palm.id }.position
        val solvedFinger = solved.joints.single { it.id == finger.id }.position
        val solvedTip = solved.joints.single { it.name == "Finger Tip" }.position

        // The hand and fingers must move as a rigid child branch of the wrist,
        // not merely translate while the forearm changes direction.
        assertEquals(
            distance(originalPositions.getValue(wrist.id), originalPositions.getValue(palm.id)),
            distance(solvedWrist, solvedPalm), 0.0001f
        )
        assertEquals(
            distance(originalPositions.getValue(palm.id), originalPositions.getValue(finger.id)),
            distance(solvedPalm, solvedFinger), 0.0001f
        )
        assertEquals(
            distance(originalPositions.getValue(finger.id), originalPositions.getValue(completeRig.joints.last().id)),
            distance(solvedFinger, solvedTip), 0.0001f
        )
        assertTrue(distance(originalPositions.getValue(palm.id), solvedPalm) > 0.0001f)
        assertTrue(solved.isValid())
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
    fun movingOneLegHandleKeepsPelvisSpineAndOppositeLegStableAndPreservesSegmentLengths() {
        val base = ManualRig.create(Vector3(0f, 0f, 0f), rootName = "Hips")!!
        val spineRig = base.appendJointTo(base.rootJoint!!.id, Vector3(0f, 1f, 0f), "Spine")!!
        val spine = spineRig.joints.single { it.name == "Spine" }
        val leftThighRig = spineRig.appendJointTo(base.rootJoint!!.id, Vector3(-0.5f, -1f, 0f), "Left Thigh")!!
        val leftThigh = leftThighRig.joints.single { it.name == "Left Thigh" }
        val leftKneeRig = leftThighRig.appendJointTo(leftThigh.id, Vector3(-0.5f, -2f, 0f), "Left Knee")!!
        val leftKnee = leftKneeRig.joints.single { it.name == "Left Knee" }
        val leftAnkleRig = leftKneeRig.appendJointTo(leftKnee.id, Vector3(-0.5f, -3f, 0f), "Left Ankle")!!
        val leftAnkle = leftAnkleRig.joints.single { it.name == "Left Ankle" }
        val rightThighRig = leftAnkleRig.appendJointTo(base.rootJoint!!.id, Vector3(0.5f, -1f, 0f), "Right Thigh")!!
        val rightThigh = rightThighRig.joints.single { it.name == "Right Thigh" }
        val rightKneeRig = rightThighRig.appendJointTo(rightThigh.id, Vector3(0.5f, -2f, 0f), "Right Knee")!!
        val rightKnee = rightKneeRig.joints.single { it.name == "Right Knee" }
        val rightAnkleRig = rightKneeRig.appendJointTo(rightKnee.id, Vector3(0.5f, -3f, 0f), "Right Ankle")!!
        val rightAnkle = rightAnkleRig.joints.single { it.name == "Right Ankle" }
        val before = rightAnkleRig.joints.associate { it.id to it.position }
        val lengths = listOf(
            distance(base.rootJoint!!.position, leftThigh.position),
            distance(leftThigh.position, leftKnee.position),
            distance(leftKnee.position, leftAnkle.position)
        )
        val rig = rightAnkleRig.copy(poleTargets = listOf(
            RigPoleTarget(targetJointId = leftAnkle.id, position = Vector3(-1.5f, -1.5f, 0f))
        ))

        val result = ManualRigSolver.solveToTarget(rig, leftAnkle.id, Vector3(-1.2f, -2.2f, 0f))

        assertNotNull(result)
        val solved = result!!.rig
        for (fixed in listOf(base.rootJoint!!, spine, rightThigh, rightKnee, rightAnkle)) {
            assertEquals(before.getValue(fixed.id), solved.joints.single { it.id == fixed.id }.position)
        }
        val solvedThigh = solved.joints.single { it.id == leftThigh.id }.position
        val solvedKnee = solved.joints.single { it.id == leftKnee.id }.position
        val solvedAnkle = solved.joints.single { it.id == leftAnkle.id }.position
        assertTrue(distance(before.getValue(leftThigh.id), solvedThigh) > 0.0001f)
        assertEquals(lengths[0], distance(base.rootJoint!!.position, solvedThigh), 0.0001f)
        assertEquals(lengths[1], distance(solvedThigh, solvedKnee), 0.0001f)
        assertEquals(lengths[2], distance(solvedKnee, solvedAnkle), 0.0001f)
        assertTrue(solved.isValid())
    }


    @Test
    fun namedHumanoidKneeKeepsForwardBendWhenFootHandleMovesSideways() {
        fun makeLeg(side: String, hipX: Float): ManualRig {
            val root = ManualRig.create(Vector3(hipX, 2f, 0f), "$side Hips")!!
            val thighRig = root.appendJoint(Vector3(hipX, 1f, 0f), "$side UpLeg")!!
            val thigh = thighRig.joints.single { it.name == "$side UpLeg" }
            val kneeRig = thighRig.appendJointTo(
                thigh.id, Vector3(hipX, 0.1f, 0.3f), "$side Leg"
            )!!
            val knee = kneeRig.joints.single { it.name == "$side Leg" }
            return kneeRig.appendJointTo(
                knee.id, Vector3(hipX, -1f, 0f), "$side Foot"
            )!!
        }

        val left = makeLeg("Left", -0.2f)
        val right = makeLeg("Right", 0.2f)
        listOf(left, right).forEachIndexed { index, rig ->
            val foot = rig.endJoints.single()
            val targetX = foot.position.x + if (index == 0) 0.45f else -0.45f
            val result = ManualRigSolver.solveToTarget(
                rig, foot.id, Vector3(targetX, foot.position.y, foot.position.z)
            )
            assertNotNull("sideways foot-handle movement must solve", result)
            val solved = result!!.rig
            // Match the complete side-qualified joint names. "UpLeg" also
            // ends with "Leg", so endsWith("Leg") is ambiguous and single()
            // throws IllegalArgumentException before the IK assertions run.
            val knee = solved.joints.single { it.name == if (index == 0) "Left Leg" else "Right Leg" }.position
            val thigh = solved.joints.single { it.name == if (index == 0) "Left UpLeg" else "Right UpLeg" }.position
            val solvedFoot = solved.joints.single { it.name == if (index == 0) "Left Foot" else "Right Foot" }.position
            val restKnee = rig.joints.single { it.name == if (index == 0) "Left Leg" else "Right Leg" }.position
            val restFoot = rig.joints.single { it.name == if (index == 0) "Left Foot" else "Right Foot" }.position

            // Compare against the solved thigh-to-foot axis, not world Z alone:
            // sideways handle motion can rotate that axis without reversing the bend.
            val axisMidpoint = Vector3(
                (thigh.x + solvedFoot.x) * 0.5f,
                (thigh.y + solvedFoot.y) * 0.5f,
                (thigh.z + solvedFoot.z) * 0.5f
            )
            assertTrue(
                "knee must remain on the authored forward side; knee=$knee midpoint=$axisMidpoint",
                knee.z - axisMidpoint.z > 0f
            )
            val restThigh = rig.joints.single {
                it.name == if (index == 0) "Left UpLeg" else "Right UpLeg"
            }.position
            assertEquals(
                distance(restThigh, restKnee),
                distance(thigh, knee), 0.0002f
            )
            assertEquals(
                distance(restKnee, restFoot),
                distance(knee, solvedFoot), 0.0002f
            )
            assertTrue(solved.isValid())
        }
    }



    @Test
    fun humanoidKneeBendSideStaysStableForVerticalAndDiagonalFootHandleMotion() {
        fun makeLeg(): ManualRig {
            val root = ManualRig.create(Vector3(0f, 2f, 0f), "Hips")!!
            val thighRig = root.appendJoint(Vector3(0f, 1f, 0f), "UpLeg")!!
            val thigh = thighRig.joints.single { it.name == "UpLeg" }
            val kneeRig = thighRig.appendJointTo(thigh.id, Vector3(0f, 0.1f, 0.3f), "Knee")!!
            val knee = kneeRig.joints.single { it.name == "Knee" }
            return kneeRig.appendJointTo(knee.id, Vector3(0f, -1f, 0f), "Foot")!!
        }

        val offsets = listOf(
            Vector3(0f, 0.35f, 0f),
            Vector3(0.3f, 0.2f, 0f),
            Vector3(-0.3f, 0.2f, 0f),
            Vector3(0.25f, -0.1f, 0f)
        )
        offsets.forEach { offset ->
            val rig = makeLeg()
            val foot = rig.endJoints.single()
            val target = Vector3(
                foot.position.x + offset.x,
                foot.position.y + offset.y,
                foot.position.z + offset.z
            )
            val result = ManualRigSolver.solveToTarget(rig, foot.id, target)
            assertNotNull("IK must solve for handle offset $offset", result)
            val solved = result!!.rig
            val knee = solved.joints.single { it.name == "Knee" }.position
            val thigh = solved.joints.single { it.name == "UpLeg" }.position
            val solvedFoot = solved.joints.single { it.name == "Foot" }.position
            val axisMidpoint = Vector3(
                (thigh.x + solvedFoot.x) * 0.5f,
                (thigh.y + solvedFoot.y) * 0.5f,
                (thigh.z + solvedFoot.z) * 0.5f
            )
            assertTrue(
                "knee must retain authored forward bend for offset $offset; knee=$knee midpoint=$axisMidpoint",
                knee.z - axisMidpoint.z > 0f
            )
            assertEquals(distance(rig.joints.single { it.name == "UpLeg" }.position,
                rig.joints.single { it.name == "Knee" }.position), distance(thigh, knee), 0.0002f)
            assertEquals(distance(rig.joints.single { it.name == "Knee" }.position,
                foot.position), distance(knee, solvedFoot), 0.0002f)
            assertTrue(solved.isValid())
        }
    }


    @Test
    fun importedLegKeepsBindPoseKneePlaneAcrossSequentialBoneHandleDragsWithLockedPelvis() {
        fun bindMatrix(position: Vector3): List<Float> = listOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            position.x, position.y, position.z, 1f
        )

        val base = ManualRig.create(Vector3(0f, 2f, 0f), "Bip001 Pelvis")!!
        val thighRig = base.appendJoint(Vector3(0f, 1f, 0f), "Bip001 L UpLeg")!!
        val thigh = thighRig.joints.single { it.name == "Bip001 L UpLeg" }
        val kneeRig = thighRig.appendJointTo(thigh.id, Vector3(0f, 0.1f, 0.35f), "Bip001 L Leg")!!
        val knee = kneeRig.joints.single { it.name == "Bip001 L Leg" }
        val footRig = kneeRig.appendJointTo(knee.id, Vector3(0f, -1f, 0f), "Bip001 L Foot")!!
        val foot = footRig.joints.single { it.name == "Bip001 L Foot" }
        val importedRig = footRig.copy(joints = footRig.joints.map { joint ->
            joint.copy(
                bindWorldMatrix = bindMatrix(joint.position),
                bindPoseMatrix = bindMatrix(joint.position)
            )
        })
        val originalPelvis = importedRig.rootJoint!!.position

        // Mimic continuous handle movement: each drag starts from the previous
        // solved pose while the imported bind matrices remain unchanged.
        val first = ManualRigSolver.solveToTarget(
            importedRig, foot.id, Vector3(0.35f, -0.55f, 0.05f)
        )
        assertNotNull(first)
        val second = ManualRigSolver.solveToTarget(
            first!!.rig, foot.id, Vector3(-0.3f, -0.25f, 0.1f)
        )
        assertNotNull(second)
        val third = ManualRigSolver.solveToTarget(
            second!!.rig, foot.id, Vector3(0.2f, -0.1f, -0.15f)
        )
        assertNotNull(third)

        val solved = third!!.rig
        val solvedThigh = solved.joints.single { it.id == thigh.id }.position
        val solvedKnee = solved.joints.single { it.id == knee.id }.position
        val solvedFoot = solved.joints.single { it.id == foot.id }.position
        val axisMidpoint = Vector3(
            (solvedThigh.x + solvedFoot.x) * 0.5f,
            (solvedThigh.y + solvedFoot.y) * 0.5f,
            (solvedThigh.z + solvedFoot.z) * 0.5f
        )
        assertTrue(
            "knee must remain on the imported bind-pose forward side; knee=$solvedKnee midpoint=$axisMidpoint",
            solvedKnee.z - axisMidpoint.z > 0f
        )
        assertEquals(originalPelvis, solved.rootJoint!!.position)
        assertEquals(distance(thigh.position, knee.position), distance(solvedThigh, solvedKnee), 0.0002f)
        assertEquals(distance(knee.position, foot.position), distance(solvedKnee, solvedFoot), 0.0002f)
        assertTrue(solved.isValid())
    }


    @Test
    fun bothImportedLegsKeepBindPoseForwardBendAfterCharacterYawRotationAndLockedPelvisDrags() {
        fun rotateY(v: Vector3) = Vector3(v.z, v.y, -v.x)
        val forward = Vector3(1f, 0f, 0f) // Character's +Z forward rotated +90 degrees around Y.
        fun bindMatrix(p: Vector3): List<Float> = listOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            p.x, p.y, p.z, 1f
        )
        fun addLeg(rig: ManualRig, side: String, hipX: Float): ManualRig {
            val hip = rig.appendJointTo(rig.rootJoint!!.id, rotateY(Vector3(hipX, 1.8f, 0f)), "$side Hip")!!
            val hipJoint = hip.joints.single { it.name == "$side Hip" }
            val thigh = hip.appendJointTo(hipJoint.id, rotateY(Vector3(hipX, 1f, 0f)), "$side UpLeg")!!
            val thighJoint = thigh.joints.single { it.name == "$side UpLeg" }
            val knee = thigh.appendJointTo(thighJoint.id, rotateY(Vector3(hipX, 0.1f, 0.35f)), "$side Knee")!!
            val kneeJoint = knee.joints.single { it.name == "$side Knee" }
            return knee.appendJointTo(kneeJoint.id, rotateY(Vector3(hipX, -1f, 0f)), "$side Foot")!!
        }

        var rig = ManualRig.create(rotateY(Vector3(0f, 2f, 0f)), "Bip001 Pelvis")!!
        rig = addLeg(rig, "Left", -0.2f)
        rig = addLeg(rig, "Right", 0.2f)
        rig = rig.copy(joints = rig.joints.map { joint ->
            joint.copy(bindWorldMatrix = bindMatrix(joint.position), bindPoseMatrix = bindMatrix(joint.position))
        })
        val pelvisBefore = rig.rootJoint!!.position

        listOf("Left", "Right").forEachIndexed { index, side ->
            val foot = rig.joints.single { it.name == "$side Foot" }
            val originalFoot = foot.position
            val target = Vector3(
                originalFoot.x + if (index == 0) 0.32f else -0.32f,
                originalFoot.y + 0.35f,
                originalFoot.z - 0.08f
            )
            val result = ManualRigSolver.solveToTarget(rig, foot.id, target)
            assertNotNull("$side leg must solve with the pelvis locked", result)
            rig = result!!.rig
            val thigh = rig.joints.single { it.name == "$side UpLeg" }.position
            val knee = rig.joints.single { it.name == "$side Knee" }.position
            val solvedFoot = rig.joints.single { it.name == "$side Foot" }.position
            val midpoint = Vector3(
                (thigh.x + solvedFoot.x) * 0.5f,
                (thigh.y + solvedFoot.y) * 0.5f,
                (thigh.z + solvedFoot.z) * 0.5f
            )
            val forwardBend = (knee.x - midpoint.x) * forward.x +
                (knee.y - midpoint.y) * forward.y + (knee.z - midpoint.z) * forward.z
            assertTrue("$side knee must bend toward the character's rotated forward axis: $knee", forwardBend > 0f)
            assertEquals(pelvisBefore, rig.rootJoint!!.position)
            assertTrue(rig.isValid())
        }
    }


    @Test
    fun straightImportedLegsUseRotatedBindForwardThroughSessionBoneHandleDrag() {
        fun rotateY(v: Vector3) = Vector3(v.z, v.y, -v.x)
        fun bindMatrix(p: Vector3): List<Float> = listOf(
            0f, 0f, -1f, 0f,
            0f, 1f, 0f, 0f,
            1f, 0f, 0f, 0f,
            p.x, p.y, p.z, 1f
        )

        var rig = ManualRig.create(rotateY(Vector3(0f, 2f, 0f)), rootName = "Bip001 Pelvis")!!
        fun addStraightLeg(side: String, hipX: Float) {
            val hipRig = rig.appendJointTo(
                rig.rootJoint!!.id, rotateY(Vector3(hipX, 1.8f, 0f)), "$side Hip"
            )!!
            val hip = hipRig.joints.single { it.name == "$side Hip" }
            val thighRig = hipRig.appendJointTo(
                hip.id, rotateY(Vector3(hipX, 1f, 0f)), "$side UpLeg"
            )!!
            val thigh = thighRig.joints.single { it.name == "$side UpLeg" }
            val kneeRig = thighRig.appendJointTo(
                thigh.id, rotateY(Vector3(hipX, 0f, 0f)), "$side Knee"
            )!!
            val knee = kneeRig.joints.single { it.name == "$side Knee" }
            rig = kneeRig.appendJointTo(
                knee.id, rotateY(Vector3(hipX, -1f, 0f)), "$side Foot"
            )!!
        }

        addStraightLeg("Left", -0.2f)
        addStraightLeg("Right", 0.2f)
        rig = rig.copy(joints = rig.joints.map { joint ->
            joint.copy(
                bindWorldMatrix = bindMatrix(joint.position),
                bindPoseMatrix = bindMatrix(joint.position)
            )
        })
        val pelvisBefore = rig.rootJoint!!.position
        listOf("Left", "Right").forEach { side ->
            val foot = rig.joints.single { it.name == "$side Foot" }
            rig = rig.createBoneHandleForJoint(
                foot.id, Vector3(foot.position.x + 0.1f, foot.position.y, foot.position.z), "$side Foot Handle"
            )!!
        }

        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        listOf("Left", "Right").forEach { side ->
            val before = session.snapshot()!!
            val foot = before.joints.single { it.name == "$side Foot" }
            val handle = before.boneHandles.single { it.sourceJointId == foot.id }
            val target = Vector3(foot.position.x + 0.22f, foot.position.y + 0.28f, foot.position.z)

            assertTrue(
                "$side Bone Handle drag must solve a straight imported leg",
                session.moveBoneHandle(handle.id, target)
            )
            val solved = session.snapshot()!!
            val thigh = solved.joints.single { it.name == "$side UpLeg" }.position
            val knee = solved.joints.single { it.name == "$side Knee" }.position
            val solvedFoot = solved.joints.single { it.name == "$side Foot" }.position
            val midpoint = Vector3(
                (thigh.x + solvedFoot.x) * 0.5f,
                (thigh.y + solvedFoot.y) * 0.5f,
                (thigh.z + solvedFoot.z) * 0.5f
            )
            assertTrue(
                "$side knee must use the rotated bind-local forward axis; knee=$knee midpoint=$midpoint",
                knee.x - midpoint.x > 0f
            )
            assertEquals(pelvisBefore, solved.rootJoint!!.position)
            assertTrue(solved.isValid())
        }
    }


    @Test
    fun unnamedImportedLimbUsesBindPoseGeometryAfterCurrentPoseIsDistorted() {
        fun matrix(p: Vector3): List<Float> = listOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            p.x, p.y, p.z, 1f
        )
        val root = ManualRig.create(Vector3(0f, 2f, 0f), rootName = "joint_0")!!
        val hipRig = root.appendJoint(Vector3(0f, 1.8f, 0f), "joint_1")!!
        val hip = hipRig.joints.single { it.name == "joint_1" }
        val thighRig = hipRig.appendJointTo(hip.id, Vector3(0f, 1f, 0f), "joint_2")!!
        val thigh = thighRig.joints.single { it.name == "joint_2" }
        val kneeRig = thighRig.appendJointTo(thigh.id, Vector3(0f, 0.1f, 0.3f), "joint_3")!!
        val knee = kneeRig.joints.single { it.name == "joint_3" }
        val ankleRig = kneeRig.appendJointTo(knee.id, Vector3(0f, -0.8f, 0f), "joint_4")!!
        val ankle = ankleRig.joints.single { it.name == "joint_4" }
        val footRig = ankleRig.appendJointTo(ankle.id, Vector3(0f, -1f, 0.15f), "joint_5")!!
        val foot = footRig.joints.single { it.name == "joint_5" }
        val toeRig = footRig.appendJointTo(foot.id, Vector3(0f, -1.1f, 0.4f), "joint_6")!!
        val toe = toeRig.joints.single { it.name == "joint_6" }
        val bindPositions = toeRig.joints.associate { it.id to it.position }
        val imported = toeRig.copy(joints = toeRig.joints.map { joint ->
            joint.copy(
                bindWorldMatrix = matrix(bindPositions.getValue(joint.id)),
                bindPoseMatrix = matrix(bindPositions.getValue(joint.id))
            )
        })
        // Simulate a previously dragged/poor current pose that makes the helper
        // segments misleading. Hinge classification must still use the bind pose.
        val distorted = imported.copy(joints = imported.joints.map { joint ->
            when (joint.id) {
                knee.id -> joint.copy(position = Vector3(0.7f, -0.1f, -0.4f))
                ankle.id -> joint.copy(position = Vector3(0.72f, -0.18f, -0.35f))
                foot.id -> joint.copy(position = Vector3(0.74f, -0.2f, -0.3f))
                else -> joint
            }
        })
        val result = ManualRigSolver.solveToTarget(
            distorted, toe.id, Vector3(0.25f, -0.65f, 0.2f)
        )
        assertNotNull("unnamed imported limb must solve using bind-pose hinge geometry", result)
        val solved = result!!.rig
        val solvedKnee = solved.joints.single { it.id == knee.id }.position
        val solvedThigh = solved.joints.single { it.id == thigh.id }.position
        val solvedAnkle = solved.joints.single { it.id == ankle.id }.position
        // Compare the bend side relative to the limb axis instead of assuming
        // world +Z is forward. Imported characters may face any direction and
        // may use different coordinate conventions.
        fun bendOffset(rootPosition: Vector3, hinge: Vector3, endPosition: Vector3): Vector3 {
            val dx = endPosition.x - rootPosition.x
            val dy = endPosition.y - rootPosition.y
            val dz = endPosition.z - rootPosition.z
            val length = sqrt(dx * dx + dy * dy + dz * dz)
            require(length > 0.000001f)
            val ax = dx / length
            val ay = dy / length
            val az = dz / length
            val hx = hinge.x - rootPosition.x
            val hy = hinge.y - rootPosition.y
            val hz = hinge.z - rootPosition.z
            val projection = hx * ax + hy * ay + hz * az
            return Vector3(hx - ax * projection, hy - ay * projection, hz - az * projection)
        }
        fun bendDot(a: Vector3, b: Vector3): Float =
            a.x * b.x + a.y * b.y + a.z * b.z
        val bindThigh = bindPositions.getValue(thigh.id)
        val bindKnee = bindPositions.getValue(knee.id)
        val bindAnkle = bindPositions.getValue(ankle.id)
        val bindBend = bendOffset(bindThigh, bindKnee, bindAnkle)
        val solvedBend = bendOffset(solvedThigh, solvedKnee, solvedAnkle)
        assertTrue(
            "the anatomical knee must retain the imported bind-pose bend side",
            bendDot(bindBend, solvedBend) > 0f
        )
        assertEquals(distance(bindThigh, bindKnee), distance(solvedThigh, solvedKnee), 0.0003f)
        assertEquals(distance(bindKnee, bindAnkle), distance(solvedKnee, solvedAnkle), 0.0003f)
        assertTrue(solved.isValid())
    }

    @Test
    fun numberedImportedLegUsesLongLimbHingeInsteadOfAnkleFootOrToeHelper() {
        val root = ManualRig.create(Vector3(0f, 2f, 0f), rootName = "Bip001_33")!!
        val hipRig = root.appendJoint(Vector3(0f, 1.8f, 0f), "Bip001_34")!!
        val hip = hipRig.joints.single { it.name == "Bip001_34" }
        val thighRig = hipRig.appendJointTo(hip.id, Vector3(0f, 1f, 0f), "Bip001_35")!!
        val thigh = thighRig.joints.single { it.name == "Bip001_35" }
        val kneeRig = thighRig.appendJointTo(thigh.id, Vector3(0f, 0.1f, 0.3f), "Bip001_36")!!
        val knee = kneeRig.joints.single { it.name == "Bip001_36" }
        val ankleRig = kneeRig.appendJointTo(knee.id, Vector3(0f, -0.8f, 0f), "Bip001_37")!!
        val ankle = ankleRig.joints.single { it.name == "Bip001_37" }
        val footRig = ankleRig.appendJointTo(ankle.id, Vector3(0f, -1f, 0.15f), "Bip001_38")!!
        val foot = footRig.joints.single { it.name == "Bip001_38" }
        val toeRig = footRig.appendJointTo(foot.id, Vector3(0f, -1.1f, 0.4f), "Bip001_39")!!
        val toe = toeRig.joints.single { it.name == "Bip001_39" }

        val result = ManualRigSolver.solveToTarget(
            toeRig, toe.id, Vector3(0.28f, -0.72f, 0.32f)
        )

        assertNotNull("numbered imported leg chain must solve", result)
        val solved = result!!.rig
        val solvedThigh = solved.joints.single { it.id == thigh.id }.position
        val solvedKnee = solved.joints.single { it.id == knee.id }.position
        val solvedAnkle = solved.joints.single { it.id == ankle.id }.position
        val midpoint = Vector3(
            (solvedThigh.x + solvedAnkle.x) * 0.5f,
            (solvedThigh.y + solvedAnkle.y) * 0.5f,
            (solvedThigh.z + solvedAnkle.z) * 0.5f
        )
        assertTrue(
            "numbered knee must bend toward the authored forward side, not an ankle/toe helper: knee=$solvedKnee midpoint=$midpoint",
            solvedKnee.z - midpoint.z > 0f
        )
        assertEquals(distance(thigh.position, knee.position),
            distance(solvedThigh, solvedKnee), 0.0002f)
        assertEquals(distance(knee.position, ankle.position),
            distance(solvedKnee, solvedAnkle), 0.0002f)
        assertTrue(solved.isValid())
    }




    @Test
    fun straightImportedLimbUsesTorsoFacingInsteadOfArbitraryKneeBoneRoll() {
        fun matrix(position: Vector3, backwardForwardAxis: Boolean = false): List<Float> {
            // A 180-degree yaw on the knee makes its local +Z point backward.
            val x = if (backwardForwardAxis) -1f else 1f
            val z = if (backwardForwardAxis) -1f else 1f
            return listOf(
                x, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, z, 0f,
                position.x, position.y, position.z, 1f
            )
        }

        val base = ManualRig.create(Vector3(0f, 2f, 0f), "Pelvis")!!
        val pelvis = base.rootJoint!!
        val spineRig = base.appendJointTo(pelvis.id, Vector3(0f, 2.4f, 0f), "Spine")!!
        val hipRig = spineRig.appendJointTo(pelvis.id, Vector3(0f, 1.8f, 0f), "Left Hip")!!
        val hip = hipRig.joints.single { it.name == "Left Hip" }
        val thighRig = hipRig.appendJointTo(hip.id, Vector3(0f, 1f, 0f), "Left UpLeg")!!
        val thigh = thighRig.joints.single { it.name == "Left UpLeg" }
        val kneeRig = thighRig.appendJointTo(thigh.id, Vector3(0f, 0f, 0f), "Left Knee")!!
        val knee = kneeRig.joints.single { it.name == "Left Knee" }
        val ankleRig = kneeRig.appendJointTo(knee.id, Vector3(0f, -0.8f, 0f), "Left Ankle")!!
        val ankle = ankleRig.joints.single { it.name == "Left Ankle" }
        val footRig = ankleRig.appendJointTo(ankle.id, Vector3(0f, -1f, 0.1f), "Left Foot")!!
        val foot = footRig.joints.single { it.name == "Left Foot" }

        val imported = footRig.copy(joints = footRig.joints.map { joint ->
            val backwardKneeAxis = joint.id == knee.id
            val bind = matrix(joint.position, backwardKneeAxis)
            joint.copy(bindWorldMatrix = bind, bindPoseMatrix = bind)
        })
        val withHandle = imported.createBoneHandleForJoint(
            foot.id,
            Vector3(foot.position.x + 0.1f, foot.position.y, foot.position.z),
            "Left Foot Handle"
        )!!
        val session = ManualRigSession()
        assertTrue(session.setRig(withHandle))
        val handle = session.snapshot()!!.boneHandles.single { it.sourceJointId == foot.id }
        val pelvisBefore = session.snapshot()!!.rootJoint!!.position
        val spineBefore = session.snapshot()!!.joints.single { it.name == "Spine" }.position

        assertTrue(
            "foot handle should solve even when the knee joint has an arbitrary reversed local roll",
            session.moveBoneHandle(
                handle.id,
                Vector3(foot.position.x + 0.22f, foot.position.y + 0.25f, foot.position.z)
            )
        )

        val solved = session.snapshot()!!
        val solvedThigh = solved.joints.single { it.id == thigh.id }.position
        val solvedKnee = solved.joints.single { it.id == knee.id }.position
        val solvedAnkle = solved.joints.single { it.id == ankle.id }.position
        val midpoint = Vector3(
            (solvedThigh.x + solvedAnkle.x) * 0.5f,
            (solvedThigh.y + solvedAnkle.y) * 0.5f,
            (solvedThigh.z + solvedAnkle.z) * 0.5f
        )
        assertTrue(
            "straight leg must bend toward torso +Z, not the knee bone's reversed local +Z: knee=$solvedKnee midpoint=$midpoint",
            solvedKnee.z - midpoint.z > 0f
        )
        assertEquals(pelvisBefore, solved.rootJoint!!.position)
        assertEquals(spineBefore, solved.joints.single { it.name == "Spine" }.position)
        assertTrue(solved.isValid())
    }

    @Test
    fun footIkKeepsIntermediateHipConnectorBonesFixedWhetherTheyAreLockedOrUnlocked() {
        fun bindMatrix(position: Vector3): List<Float> = listOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            position.x, position.y, position.z, 1f
        )

        fun createImportedLeg(connectorsLocked: Boolean): ManualRig {
            var rig = ManualRig.create(Vector3(0f, 2f, 0f), "Pelvis")!!
            rig = rig.appendJoint(Vector3(0f, 1.8f, 0f), "Hip Connector A")!!
            rig = rig.appendJoint(Vector3(0f, 1.6f, 0f), "Hip Connector B")!!
            rig = rig.appendJoint(Vector3(0f, 1.4f, 0f), "Left Hip")!!
            rig = rig.appendJoint(Vector3(0f, 1f, 0f), "Left UpLeg")!!
            rig = rig.appendJoint(Vector3(0f, 0.2f, 0.3f), "Left Knee")!!
            rig = rig.appendJoint(Vector3(0f, -0.6f, 0f), "Left Ankle")!!
            rig = rig.appendJoint(Vector3(0f, -0.8f, 0.1f), "Left Foot")!!
            val connectorIds = rig.joints.filter {
                it.name == "Hip Connector A" || it.name == "Hip Connector B"
            }.map { it.id }.toSet()
            return rig.copy(joints = rig.joints.map { joint ->
                joint.copy(
                    locked = if (joint.id in connectorIds) connectorsLocked else joint.locked,
                    bindWorldMatrix = bindMatrix(joint.position),
                    bindPoseMatrix = bindMatrix(joint.position)
                )
            })
        }

        val results = listOf(false, true).map { connectorsLocked ->
            val rig = createImportedLeg(connectorsLocked)
            val connectorPositions = rig.joints.filter {
                it.name == "Hip Connector A" || it.name == "Hip Connector B"
            }.associate { it.id to it.position }
            val kneeBefore = rig.joints.single { it.name == "Left Knee" }
            val thighBefore = rig.joints.single { it.name == "Left UpLeg" }
            val foot = rig.joints.single { it.name == "Left Foot" }
            val target = Vector3(0.28f, -0.48f, 0.18f)

            val result = ManualRigSolver.solveToTarget(rig, foot.id, target)
            assertNotNull("foot IK must solve when connectorsLocked=$connectorsLocked", result)
            val solved = result!!.rig
            connectorPositions.forEach { (id, position) ->
                assertEquals(
                    "proximal hip connector $id must not slide when connectorsLocked=$connectorsLocked",
                    position,
                    solved.joints.single { it.id == id }.position
                )
            }
            val kneeAfter = solved.joints.single { it.id == kneeBefore.id }
            assertEquals(kneeBefore.bindWorldMatrix, kneeAfter.bindWorldMatrix)
            assertEquals(kneeBefore.bindPoseMatrix, kneeAfter.bindPoseMatrix)
            assertEquals("thigh is the fixed proximal anchor", thighBefore.position,
                solved.joints.single { it.id == thighBefore.id }.position)
            assertEquals("thigh orientation must not inherit foot-handle rotation",
                thighBefore.rotation, solved.joints.single { it.id == thighBefore.id }.rotation)
            assertTrue("foot should respond to its handle", distance(
                foot.position, solved.joints.single { it.id == foot.id }.position
            ) > 0.0001f)
            val thigh = solved.joints.single { it.name == "Left UpLeg" }.position
            val ankle = solved.joints.single { it.name == "Left Ankle" }.position
            assertEquals("thigh-to-knee segment length must remain unchanged",
                distance(thighBefore.position, kneeBefore.position), distance(thigh, kneeAfter.position), 0.0002f)
            assertEquals("knee-to-ankle segment length must remain unchanged",
                distance(kneeBefore.position, rig.joints.single { it.name == "Left Ankle" }.position),
                distance(kneeAfter.position, ankle), 0.0002f)
            val midpoint = Vector3(
                (thigh.x + ankle.x) * 0.5f,
                (thigh.y + ankle.y) * 0.5f,
                (thigh.z + ankle.z) * 0.5f
            )
            assertTrue("knee bend direction must remain forward", kneeAfter.position.z - midpoint.z > 0f)
            assertTrue(solved.isValid())
            solved
        }

        val unlocked = results[0]
        val locked = results[1]
        val unlockedKnee = unlocked.joints.single { it.name == "Left Knee" }.position
        val lockedKnee = locked.joints.single { it.name == "Left Knee" }.position
        assertEquals(unlockedKnee.x, lockedKnee.x, 0.0001f)
        assertEquals(unlockedKnee.y, lockedKnee.y, 0.0001f)
        assertEquals(unlockedKnee.z, lockedKnee.z, 0.0001f)
    }

    
    @Test
    fun genericImportedArmKeepsUnlockedShoulderAndWipConnectorsOutsideTheSolvedLimb() {
        fun bindMatrix(position: Vector3): List<Float> = listOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            position.x, position.y, position.z, 1f
        )

        var rig = ManualRig.create(Vector3(0f, 2.4f, 0f), rootName = "root")!!
        rig = rig.appendJoint(Vector3(0f, 2.2f, 0f), "joint_1")!!
        val torso = rig.joints.single { it.name == "joint_1" }
        rig = rig.appendJointTo(torso.id, Vector3(-0.25f, 1.9f, 0f), "joint_2")!!
        rig = rig.appendJointTo(torso.id, Vector3(0.25f, 2.05f, 0f), "joint_3")!!
        val shoulder = rig.joints.single { it.name == "joint_3" }
        rig = rig.appendJointTo(shoulder.id, Vector3(0.38f, 1.9f, 0.02f), "joint_4")!!
        val wip = rig.joints.single { it.name == "joint_4" }
        rig = rig.appendJointTo(wip.id, Vector3(0.55f, 1.45f, 0.04f), "joint_5")!!
        val upperArm = rig.joints.single { it.name == "joint_5" }
        rig = rig.appendJointTo(upperArm.id, Vector3(0.78f, 0.95f, 0.2f), "joint_6")!!
        val elbow = rig.joints.single { it.name == "joint_6" }
        rig = rig.appendJointTo(elbow.id, Vector3(0.95f, 0.5f, 0.02f), "joint_7")!!
        val forearm = rig.joints.single { it.name == "joint_7" }
        rig = rig.appendJointTo(forearm.id, Vector3(1.05f, 0.15f, 0f), "joint_8")!!
        val wrist = rig.joints.single { it.name == "joint_8" }

        val bindPositions = rig.joints.associate { it.id to it.position }
        rig = rig.copy(joints = rig.joints.map { joint ->
            joint.copy(
                bindWorldMatrix = bindMatrix(bindPositions.getValue(joint.id)),
                bindPoseMatrix = bindMatrix(bindPositions.getValue(joint.id))
            )
        })

        val shoulderBefore = rig.joints.single { it.id == shoulder.id }
        val wipBefore = rig.joints.single { it.id == wip.id }
        val upperArmBefore = rig.joints.single { it.id == upperArm.id }
        assertFalse(shoulderBefore.locked)
        assertFalse(wipBefore.locked)

        val result = ManualRigSolver.solveToTarget(
            rig, wrist.id, Vector3(1.18f, 0.22f, 0.42f)
        )
        assertNotNull("unnamed imported arm hierarchy must solve from its detected hinge", result)
        val solved = result!!.rig
        val shoulderAfter = solved.joints.single { it.id == shoulder.id }
        val wipAfter = solved.joints.single { it.id == wip.id }
        val upperArmAfter = solved.joints.single { it.id == upperArm.id }

        assertEquals("unlocked shoulder connector must remain anchored",
            shoulderBefore.position, shoulderAfter.position)
        assertEquals("unlocked shoulder orientation must remain stable",
            shoulderBefore.rotation, shoulderAfter.rotation)
        assertEquals("unlocked WIP connector must remain anchored",
            wipBefore.position, wipAfter.position)
        assertEquals("unlocked WIP orientation must remain stable",
            wipBefore.rotation, wipAfter.rotation)
        assertEquals("upper-arm proximal anchor must remain stable",
            upperArmBefore.position, upperArmAfter.position)
        assertTrue("the selected distal arm must respond to its IK target",
            distance(rig.joints.single { it.id == wrist.id }.position,
                solved.joints.single { it.id == wrist.id }.position) > 0.0001f)
        assertTrue(solved.isValid())
    }

}
