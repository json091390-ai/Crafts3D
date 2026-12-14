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
