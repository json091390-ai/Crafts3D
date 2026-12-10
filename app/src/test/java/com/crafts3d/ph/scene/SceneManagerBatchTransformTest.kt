package com.crafts3d.ph.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneManagerBatchTransformTest {
    @Test
    fun updateTransformsAppliesMultipleObjectsAndAdvancesOneShadowRevision() {
        val scene = SceneManager()
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        val sphere = SceneObject(name = "Sphere", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(cube))
        assertTrue(scene.addObject(sphere))
        val revisionBefore = scene.shadowRevision()

        val updates = mapOf(
            cube.id to Transform3D(position = Vector3(1f, 0f, 0f)),
            sphere.id to Transform3D(position = Vector3(0f, 2f, 0f))
        )
        assertEquals(2, scene.updateTransforms(updates))
        assertEquals(revisionBefore + 1L, scene.shadowRevision())
        assertEquals(updates[cube.id], scene.getObject(cube.id)?.transform)
        assertEquals(updates[sphere.id], scene.getObject(sphere.id)?.transform)
    }

    @Test
    fun updateTransformsDoesNotAdvanceRevisionWhenNothingChanges() {
        val scene = SceneManager()
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(cube))
        val revisionBefore = scene.shadowRevision()

        assertEquals(0, scene.updateTransforms(mapOf(cube.id to cube.transform)))
        assertEquals(revisionBefore, scene.shadowRevision())
    }
}
