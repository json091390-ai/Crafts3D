package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualRigSessionTest {
    private fun rigWithHandle(): ManualRig {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val chain = root.appendJoint(Vector3(0f, 1f, 0f))!!
        return chain.createIkHandle(Vector3(1f, 1f, 0f))!!
    }

    @Test
    fun lockedRootRemainsIndependentlySelectable() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val root = rig.rootJoint!!
        assertTrue(root.locked)
        assertTrue(session.select(root.id))
        assertEquals(root.id, session.selectedId())
    }

    @Test
    fun handleCanBeSelectedWithoutChangingRigData() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        session.setRig(rig)
        val handle = rig.ikHandles.single()
        assertTrue(session.select(handle.id))
        assertEquals(handle.id, session.selectedId())
        assertEquals(rig, session.snapshot())
    }

    @Test
    fun movingIkHandleUpdatesOnlyTheIndependentHandle() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val handle = rig.ikHandles.single()
        val nextPosition = Vector3(2f, 3f, 4f)

        assertTrue(session.moveIkHandle(handle.id, nextPosition))

        val updated = session.snapshot()!!
        assertEquals(nextPosition, updated.ikHandles.single().position)
        assertEquals(rig.joints, updated.joints)
        assertTrue(updated.isValid())
    }

    @Test
    fun movingUnknownHandleOrWithNonFinitePositionIsRejected() {
        val session = ManualRigSession()
        assertTrue(session.setRig(rigWithHandle()))
        assertFalse(session.moveIkHandle("missing", Vector3(1f, 1f, 1f)))
        assertFalse(session.moveIkHandle(
            session.snapshot()!!.ikHandles.single().id,
            Vector3(Float.NaN, 0f, 0f)
        ))
    }

    @Test
    fun rejectsUnknownSelectionAndClearsSelectionWhenRigIsRemoved() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        session.setRig(rig)
        assertFalse(session.select("not-a-control"))
        assertTrue(session.select(rig.rootJoint!!.id))
        assertTrue(session.setRig(null))
        assertNull(session.selectedId())
        assertNull(session.snapshot())
    }

    @Test
    fun startsRigAndAddsConnectedJoints() {
        val session = ManualRigSession()
        assertTrue(session.startRig(Vector3()))
        val root = session.snapshot()!!.rootJoint!!
        assertTrue(session.addJoint(Vector3(0f, 1f, 0f)))
        assertTrue(session.addJoint(Vector3(0f, 2f, 0f)))
        val rig = session.snapshot()!!
        assertEquals(root.id, rig.joints[1].parentJointId)
        assertEquals(rig.joints[1].id, rig.joints[2].parentJointId)
        assertEquals(rig.joints[2].id, session.selectedId())
        assertTrue(rig.isValid())
    }

    @Test
    fun movesAndDeletesLeafJointWithoutBreakingHierarchy() {
        val session = ManualRigSession()
        assertTrue(session.startRig(Vector3()))
        assertTrue(session.addJoint(Vector3(0f, 1f, 0f)))
        val child = session.snapshot()!!.endJoints.single()
        assertTrue(session.moveJoint(child.id, Vector3(1f, 1f, 0f)))
        assertEquals(Vector3(1f, 1f, 0f), session.snapshot()!!.endJoints.single().position)
        assertTrue(session.deleteJoint(child.id))
        assertEquals(1, session.snapshot()!!.joints.size)
        assertEquals(session.snapshot()!!.rootJoint!!.id, session.selectedId())
        assertTrue(session.snapshot()!!.isValid())
    }

    @Test
    fun lockedRootCannotBeMovedOrDeleted() {
        val session = ManualRigSession()
        assertTrue(session.startRig(Vector3()))
        val root = session.snapshot()!!.rootJoint!!
        assertFalse(session.moveJoint(root.id, Vector3(1f, 0f, 0f)))
        assertFalse(session.deleteJoint(root.id))
    }

    @Test
    fun listenersAreNotifiedWhenRigOrSelectionChanges() {
        val session = ManualRigSession()
        var notifications = 0
        val listener: () -> Unit = { notifications++ }
        session.addListener(listener)
        val rig = rigWithHandle()
        session.setRig(rig)
        session.select(rig.rootJoint!!.id)
        session.removeListener(listener)
        session.setRig(null)
        assertEquals(2, notifications)
    }
}
