package com.crafts3d.ph.scene

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SceneHierarchyTest {
    private fun assertWorldPosition(scene: SceneManager, id: String, x: Float, y: Float = 0f, z: Float = 0f) {
        val matrix = scene.worldMatrix(id)
        assertNotNull("Expected world matrix for $id", matrix)
        assertEquals(x, matrix!![12], 0.001f)
        assertEquals(y, matrix[13], 0.001f)
        assertEquals(z, matrix[14], 0.001f)
    }

    @Test
    fun movingMotherParentCarriesChildShape() {
        val scene = SceneManager()
        val mother = scene.addGroup("Mother")!!
        val child = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, transform = Transform3D(position = Vector3(1f, 0f, 0f)))
        assertTrue(scene.addObject(child))
        assertTrue(scene.setParent(child.id, mother.id))

        assertTrue(scene.updateTransform(mother.id, Transform3D(position = Vector3(5f, 0f, 0f))))
        assertWorldPosition(scene, child.id, 6f)
        assertTrue(scene.updateTransform(mother.id, Transform3D(position = Vector3(8f, 0f, 0f))))
        assertWorldPosition(scene, child.id, 9f)
    }

    @Test
    fun motherCanContainMultipleChildParentsAndTheirShapes() {
        val scene = SceneManager()
        val mother = scene.addGroup("Mother")!!
        val childA = scene.addGroup("Child A")!!
        val childB = scene.addGroup("Child B")!!
        val shapeA = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, transform = Transform3D(position = Vector3(1f, 0f, 0f)))
        val shapeB = SceneObject(name = "Sphere", type = SceneObjectType.SHAPE, transform = Transform3D(position = Vector3(2f, 0f, 0f)))
        assertTrue(scene.addObject(shapeA))
        assertTrue(scene.addObject(shapeB))
        assertTrue(scene.setParent(childA.id, mother.id))
        assertTrue(scene.setParent(childB.id, mother.id))
        assertTrue(scene.setParent(shapeA.id, childA.id))
        assertTrue(scene.setParent(shapeB.id, childB.id))

        assertTrue(scene.updateTransform(mother.id, Transform3D(position = Vector3(10f, 0f, 0f))))
        assertWorldPosition(scene, shapeA.id, 11f)
        assertWorldPosition(scene, shapeB.id, 12f)
    }

    @Test
    fun unparentPreservesWorldMatrix() {
        val scene = SceneManager()
        val parent = scene.addGroup("Parent")!!
        val child = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, transform = Transform3D(position = Vector3(2f, 3f, 4f)))
        assertTrue(scene.addObject(child))
        assertTrue(scene.updateTransform(parent.id, Transform3D(position = Vector3(5f, 1f, -2f))))
        assertTrue(scene.setParent(child.id, parent.id))
        val before = scene.worldMatrix(child.id)
        assertNotNull(before)

        assertTrue(scene.setParent(child.id, null))
        val after = scene.worldMatrix(child.id)
        assertNotNull(after)
        for (index in 0 until 16) assertEquals(before!![index], after!![index], 0.001f)
    }

    @Test
    fun hierarchyRejectsCycles() {
        val scene = SceneManager()
        val parent = scene.addGroup("Parent")!!
        val child = scene.addGroup("Child")!!
        assertTrue(scene.setParent(child.id, parent.id))
        assertFalse(scene.canSetParent(parent.id, child.id))
        assertFalse(scene.setParent(parent.id, child.id))
    }
    @Test
    fun sceneRejectsMissingParentsAndInvalidTransforms() {
        val scene = SceneManager()
        val orphan = SceneObject(
            name = "Orphan",
            type = SceneObjectType.SHAPE,
            parentId = "missing-parent"
        )
        assertFalse(scene.addObject(orphan))

        val zeroScale = SceneObject(
            name = "Zero Scale",
            type = SceneObjectType.SHAPE,
            transform = Transform3D(scale = Vector3(0f, 1f, 1f))
        )
        assertFalse(scene.addObject(zeroScale))

        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        assertFalse(scene.updateTransform(
            shape.id,
            Transform3D(position = Vector3(Float.NaN, 0f, 0f))
        ))
        assertFalse(scene.updateTransform(
            shape.id,
            Transform3D(scale = Vector3(1f, 0f, 1f))
        ))
        assertEquals(0f, scene.getObject(shape.id)!!.transform.position.x, 0.001f)
    }

    @Test
    fun removingMotherParentRemovesItsWholeSubtree() {
        val scene = SceneManager()
        val mother = scene.addGroup("Mother")!!
        val child = scene.addGroup("Child")!!
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        assertTrue(scene.setParent(child.id, mother.id))
        assertTrue(scene.setParent(shape.id, child.id))

        assertNotNull(scene.removeObject(mother.id))
        assertEquals(null, scene.getObject(child.id))
        assertEquals(null, scene.getObject(shape.id))
    }

}
