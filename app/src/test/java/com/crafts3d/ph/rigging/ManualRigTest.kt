package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualRigTest {
    @Test
    fun createsLockedRootAndAppendsConnectedSphereJointChain() {
        val rootPosition = Vector3(0f, 0f, 0f)
        val rig = ManualRig.create(rootPosition) ?: error("Rig creation failed")
        val root = rig.rootJoint ?: error("Root joint missing")

        assertEquals(RigJointRole.ROOT, root.role)
        assertTrue("Root must be anchored by default", root.locked)
        assertNull(root.parentJointId)

        val withMiddle = rig.appendJoint(Vector3(0f, 1f, 0f)) ?: error("First child failed")
        val middle = withMiddle.joints.last()
        assertEquals(root.id, middle.parentJointId)
        assertEquals(RigJointRole.END, middle.role)

        val withEnd = withMiddle.appendJoint(Vector3(0f, 2f, 0f)) ?: error("Second child failed")
        assertEquals(RigJointRole.MIDDLE, withEnd.joints[1].role)
        assertEquals(RigJointRole.END, withEnd.joints[2].role)
        assertEquals(withMiddle.joints[1].id, withEnd.joints[2].parentJointId)
        assertTrue(withEnd.isValid())
    }

    @Test
    fun resolvesOnlyTheSelectedRootToEndBranchForIkChainSelection() {
        val rig = ManualRig.create(Vector3(), rootName = "Body Root")!!
            .appendJoint(Vector3(0f, 1f, 0f), "Torso")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Head")!!
        val root = rig.rootJoint!!
        val endpoint = rig.endJoints.single()

        assertEquals(listOf("Body Root", "Torso", "Head"), rig.chainToEndpoint(endpoint.id)?.map { it.name })
        assertNull(rig.chainToEndpoint(root.id))
        assertNull(rig.chainToEndpoint("missing-endpoint"))
    }

    @Test
    fun resolvesIndependentBranchWithoutIncludingSiblingBones() {
        val rig = ManualRig.create(Vector3(), rootName = "Pelvis")!!
            .appendJoint(Vector3(0f, 1f, 0f), "Spine")!!
        val spine = rig.joints.single { it.name == "Spine" }
        val withArm = rig.appendJointTo(spine.id, Vector3(1f, 1f, 0f), "Arm End")!!
        val withLeg = withArm.appendJointTo(spine.id, Vector3(-1f, 1f, 0f), "Leg End")!!

        val armChain = withLeg.chainToEndpoint(withLeg.endJoints.single { it.name == "Arm End" }.id)
        assertEquals(listOf("Pelvis", "Spine", "Arm End"), armChain?.map { it.name })
        assertEquals(3, armChain?.size)
    }

    @Test
    fun createsExternalIkHandleLinkedToEndJoint() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!
        val handlePosition = Vector3(0.4f, 2.3f, 0.2f)

        val withHandle = rig.createIkHandle(handlePosition) ?: error("IK handle creation failed")
        val handle = withHandle.ikHandles.single()

        assertEquals(rig.endJoints.single().id, handle.targetJointId)
        assertEquals(handlePosition, handle.position)
        assertTrue(withHandle.isValid())
    }

    @Test
    fun rejectsNonFinitePositionsAndAllowsExplicitRootUnlock() {
        assertNull(ManualRig.create(Vector3(Float.NaN, 0f, 0f)))

        val rig = ManualRig.create(Vector3())!!
        val unlockedRoot = rig.copy(joints = rig.joints.map { it.copy(locked = false) })
        assertTrue(unlockedRoot.isValid())
        val relockedRoot = unlockedRoot.copy(joints = unlockedRoot.joints.map { it.copy(locked = true) })
        assertTrue(relockedRoot.isValid())
    }

    @Test
    fun visualDefaultsKeepLinesVisibleAndSelectionTargetsLargerThanJointGlyphs() {
        assertEquals(0xFFC4C9D1.toInt(), ManualRigVisuals.HIERARCHY_LINE_COLOR)
        assertTrue(ManualRigVisuals.HIERARCHY_LINE_WIDTH_PX > ManualRigVisuals.JOINT_DIAMETER_PX / 2f)
        assertTrue(ManualRigVisuals.JOINT_HIT_DIAMETER_DP > ManualRigVisuals.JOINT_DIAMETER_PX)
        assertTrue(ManualRigVisuals.IK_HANDLE_HIT_SIZE_DP >= 44f)
    }

    @Test
    fun invalidParentCycleIsRejected() {
        val root = RigJoint(id = "root", name = "Root", position = Vector3(), role = RigJointRole.ROOT)
        val first = RigJoint(
            id = "first", name = "First", position = Vector3(0f, 1f, 0f),
            parentJointId = "second", role = RigJointRole.MIDDLE
        )
        val second = RigJoint(
            id = "second", name = "Second", position = Vector3(0f, 2f, 0f),
            parentJointId = "first", role = RigJointRole.END
        )
        val invalid = ManualRig(joints = listOf(root, first, second))
        assertFalse(invalid.isValid())
    }
    @Test
    fun createsIndependentBoneHandlesForEverySelectedBoneAtomically() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Bone 1")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Bone 2")!!
            .appendJoint(Vector3(0f, 3f, 0f), "Bone 3")!!
        val bone1 = rig.joints.single { it.name == "Bone 1" }
        val bone3 = rig.joints.single { it.name == "Bone 3" }

        val updated = rig.createBoneHandlesForJoints(listOf(bone1.id, bone3.id))
        assertNotNull(updated)
        assertEquals(listOf(bone1.id, bone3.id), updated!!.boneHandles.map { it.sourceJointId })
        assertEquals(2, updated.boneHandles.size)
        assertTrue(updated.boneHandles.none { handle -> updated.joints.any { it.id == handle.id } })
        assertTrue(updated.isValid())

        val alreadyHandled = updated.createBoneHandlesForJoints(listOf(bone1.id, bone3.id))
        assertNull(alreadyHandled)
        assertNull(rig.createBoneHandlesForJoints(listOf(bone1.id, rig.rootJoint!!.id)))
        assertEquals(0, rig.boneHandles.size)
    }

    @Test
    fun boneHandlesSpawnBesideTheirSourceBoneAtAScaleAwareOffset() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "UpperArm")!!
        val bone = rig.joints.single { it.name == "UpperArm" }

        val updated = rig.createBoneHandlesForJoints(listOf(bone.id))

        assertNotNull(updated)
        val handle = updated!!.boneHandles.single()
        val dx = handle.position.x - bone.position.x
        val dy = handle.position.y - bone.position.y
        val dz = handle.position.z - bone.position.z
        val distance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        assertTrue("handle must remain close to its source bone", distance in 0.001f..0.081f)
        assertTrue("handle should sit beside, not along, the bone axis", kotlin.math.abs(dy) < 0.0001f)
        assertTrue(updated.isValid())
    }

    @Test
    fun supportsAdditionalIndependentRootBranchesInOneRig() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Torso")!!
            .addRootJoint(Vector3(2f, 1f, 0f), "Shoulder Root")!!
        val shoulderRoot = rig.rootJoints.single { it.name == "Shoulder Root" }
        val withShoulder = rig.appendJointTo(
            shoulderRoot.id, Vector3(3f, 1f, 0f), "Shoulder Bone"
        )!!

        assertEquals(2, withShoulder.rootJoints.size)
        assertEquals(2, withShoulder.endJoints.size)
        assertEquals(shoulderRoot.id, withShoulder.joints.single { it.name == "Shoulder Bone" }.parentJointId)
        assertTrue(withShoulder.isValid())
    }

    @Test
    fun rigHealthCheckReportsCountsAndUnconfiguredIkTargetsWithoutFailingStructure() {
        val rig = ManualRig.create(Vector3(), rootName = "Object Root")!!
            .appendJoint(Vector3(0f, 1f, 0f), "Object End")!!
        val report = ManualRigDiagnostics.inspect(rig)

        assertTrue(report.isHealthy)
        assertEquals(1, report.rootCount)
        assertEquals(1, report.childBoneCount)
        assertEquals(1, report.endBoneCount)
        assertEquals(0, report.ikTargetCount)
        assertTrue(report.findings.any {
            it.severity == RigDiagnosticSeverity.INFO && it.message.contains("no IK Target")
        })
    }

    @Test
    fun rigHealthCheckFindsDisconnectedBonesAndParentCycles() {
        val root = RigJoint(id = "root", name = "Root", position = Vector3(), role = RigJointRole.ROOT)
        val disconnected = RigJoint(
            id = "orphan", name = "Orphan", position = Vector3(0f, 1f, 0f),
            parentJointId = "missing-parent", role = RigJointRole.END
        )
        val report = ManualRigDiagnostics.inspect(ManualRig(joints = listOf(root, disconnected)))

        assertFalse(report.isHealthy)
        assertTrue(report.findings.any { it.severity == RigDiagnosticSeverity.ERROR && it.message.contains("disconnected") })

        val first = RigJoint(
            id = "first", name = "First", position = Vector3(0f, 1f, 0f),
            parentJointId = "second", role = RigJointRole.MIDDLE
        )
        val second = RigJoint(
            id = "second", name = "Second", position = Vector3(0f, 2f, 0f),
            parentJointId = "first", role = RigJointRole.END
        )
        val cyclic = ManualRigDiagnostics.inspect(ManualRig(joints = listOf(root, first, second)))
        assertTrue(cyclic.findings.any { it.severity == RigDiagnosticSeverity.ERROR && it.message.contains("cycle") })
    }

    @Test
    fun rigHealthCheckCountsIkPoleAndBoneHandleControls() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "End")!!
        val endpoint = rig.endJoints.single()
        val withIk = rig.createIkHandleForJoint(endpoint.id, Vector3(0.2f, 1f, 0f))!!
        val withPole = withIk.createPoleTargetForJoint(endpoint.id, Vector3(0f, 1f, 1f))!!
        val withBoneHandle = withPole.createBoneHandleForJoint(endpoint.id, Vector3(0.1f, 1f, 0f))!!
        val report = ManualRigDiagnostics.inspect(withBoneHandle)

        assertTrue(report.isHealthy)
        assertEquals(1, report.ikTargetCount)
        assertEquals(1, report.poleTargetCount)
        assertEquals(1, report.boneHandleCount)
        assertFalse(report.findings.any { it.message.contains("no IK Target") })
    }

}
