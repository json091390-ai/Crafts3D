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
    fun createsOneIndependentBoneHandleForEachSelectedJointAtomically() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), name = "Bone 01")!!
            .appendJoint(Vector3(0f, 2f, 0f), name = "Bone 02")!!
            .appendJoint(Vector3(1f, 3f, 0f), name = "Bone 03")!!
        val selectedIds = rig.joints.filter { it.name == "Bone 01" || it.name == "Bone 03" }.map { it.id }

        val converted = rig.createBoneHandlesForJoints(selectedIds)
            ?: error("Multi-bone handle creation failed")

        assertEquals(2, converted.boneHandles.size)
        assertEquals(selectedIds.toSet(), converted.boneHandles.map { it.sourceJointId }.toSet())
        assertTrue(converted.boneHandles.all { handle -> handle.id !in converted.joints.map { it.id } })
        assertTrue(converted.isValid())
        assertNull(converted.createBoneHandlesForJoints(listOf(rig.rootJoint!!.id)))
        assertNull(converted.createBoneHandlesForJoints(listOf(selectedIds.first())))
        assertEquals(2, converted.boneHandles.size)
    }

    @Test
    fun rejectsNonFinitePositionsAndInvalidRootLockState() {
        assertNull(ManualRig.create(Vector3(Float.NaN, 0f, 0f)))

        val rig = ManualRig.create(Vector3())!!
        val unlockedRoot = rig.copy(joints = rig.joints.map { it.copy(locked = false) })
        assertFalse(unlockedRoot.isValid())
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
}
