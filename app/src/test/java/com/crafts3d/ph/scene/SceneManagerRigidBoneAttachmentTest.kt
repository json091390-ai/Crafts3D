package com.crafts3d.ph.scene

import org.junit.Assert.*
import org.junit.Test

class SceneManagerRigidBoneAttachmentTest {
    @Test fun rigidAttachmentPreservesMeshLockAndGeometryAndCanBeDetached() {
        val scene = SceneManager()
        val mesh = SceneObject(
            id = "hair",
            name = "Hair",
            type = SceneObjectType.OBJECT,
            locked = true,
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        )
        assertTrue(scene.addObject(mesh))

        assertTrue(scene.setRigidBoneAttachment("hair", "head-bone"))
        val attached = scene.getObject("hair")!!
        assertTrue(attached.locked)
        assertEquals(mesh.meshPositions, attached.meshPositions)
        assertTrue(attached.sceneTreeParentOverride)
        assertEquals("head-bone", attached.sceneTreeParentId)
        assertTrue(attached.rigidBoneAttachment)

        assertTrue(scene.clearRigidBoneAttachment("hair"))
        val detached = scene.getObject("hair")!!
        assertTrue(detached.locked)
        assertEquals(mesh.meshPositions, detached.meshPositions)
        assertFalse(detached.sceneTreeParentOverride)
        assertNull(detached.sceneTreeParentId)
        assertFalse(detached.rigidBoneAttachment)
    }

    @Test fun cannotDetachAnObjectThatWasNotRigidlyAttached() {
        val scene = SceneManager()
        assertTrue(scene.addObject(SceneObject(id = "prop", name = "Prop", type = SceneObjectType.OBJECT)))
        assertFalse(scene.clearRigidBoneAttachment("prop"))
    }
}
