package com.crafts3d.ph.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SceneManagerCameraHierarchyTest {
    @Test
    fun parentingAndUnparentingPreserveCameraWorldMatrix() {
        val scene = SceneManager()
        scene.ensureDefaultCamera()

        val support = SceneObject(
            name = "Camera Support",
            type = SceneObjectType.OBJECT,
            transform = Transform3D(
                position = Vector3(4f, -2f, 3f),
                rotation = Vector3(0f, 0f, 30f),
                scale = Vector3(1.5f, 1.5f, 1.5f)
            )
        )
        assertTrue(scene.addObject(support))

        val camera = scene.addCamera() ?: error("Additional camera creation failed")
        assertTrue(scene.updateTransform(
            camera.id,
            Transform3D(
                position = Vector3(1.25f, 2.5f, -3f),
                rotation = Vector3(12f, 24f, 8f),
                scale = Vector3(0.8f, 1.1f, 0.9f)
            )
        ))

        val worldBeforeParent = scene.worldMatrix(camera.id)
        assertNotNull(worldBeforeParent)
        assertTrue("Camera should parent to a compatible scene object", scene.setParent(camera.id, support.id))
        assertEquals(support.id, scene.getObject(camera.id)?.parentId)
        assertMatrixClose(worldBeforeParent!!, scene.worldMatrix(camera.id)!!)

        assertTrue("Camera should unparent successfully", scene.setParent(camera.id, null))
        assertEquals(null, scene.getObject(camera.id)?.parentId)
        assertMatrixClose(worldBeforeParent, scene.worldMatrix(camera.id)!!)
    }

    @Test
    fun addedCameraFpvPoseChangesWithoutReplacingMainViewportCamera() {
        val scene = SceneManager()
        scene.ensureDefaultCamera()
        val mainCameraId = scene.activeCameraId()
        assertNotNull(mainCameraId)
        val mainCameraBefore = scene.getObject(mainCameraId!!) ?: error("Default camera missing")

        val addedCamera = scene.addCamera() ?: error("Additional camera creation failed")
        val before = scene.worldTransform(addedCamera.id) ?: error("Camera world transform missing")
        val movedPosition = Vector3(before.position.x + 2f, before.position.y + 1f, before.position.z)
        assertTrue(scene.updateWorldPosition(addedCamera.id, movedPosition))
        assertTrue(scene.updateWorldRotation(addedCamera.id, Vector3(10f, 35f, 0f)))
        val perspective = addedCamera.cameraPerspective ?: error("Camera perspective missing")
        assertTrue(scene.updateCameraPerspective(addedCamera.id, perspective.copy(fieldOfView = 62f)))

        assertEquals("Opening an added Camera must not replace MainViewport's active camera", mainCameraId, scene.activeCameraId())
        assertEquals(mainCameraBefore.transform, scene.getObject(mainCameraId)?.transform)
        val updatedWorld = scene.worldTransform(addedCamera.id) ?: error("Updated camera pose missing")
        assertEquals(movedPosition, updatedWorld.position)
        assertEquals(10f, updatedWorld.rotation.x, 0.001f)
        assertEquals(35f, updatedWorld.rotation.y, 0.001f)
        assertEquals(0f, updatedWorld.rotation.z, 0.001f)
        assertEquals(62f, scene.getObject(addedCamera.id)?.cameraPerspective?.fieldOfView ?: 0f, 0.0001f)
    }

    @Test
    fun horizontalFpvMoveRemainsOnWorldHorizontalAxisForParentedCamera() {
        val scene = SceneManager()
        scene.ensureDefaultCamera()
        val mainCameraId = scene.activeCameraId()

        val support = SceneObject(
            name = "Rotated Camera Support",
            type = SceneObjectType.OBJECT,
            transform = Transform3D(
                position = Vector3(3f, 2f, -1f),
                rotation = Vector3(0f, 0f, 37f),
                scale = Vector3(1.4f, 1.4f, 1.4f)
            )
        )
        assertTrue(scene.addObject(support))
        val camera = scene.addCamera() ?: error("Additional camera creation failed")
        assertTrue(scene.setParent(camera.id, support.id))

        val before = scene.worldTransform(camera.id) ?: error("Camera world transform missing")
        val horizontalDistance = 2.75f
        val target = Vector3(before.position.x + horizontalDistance, before.position.y, before.position.z)
        assertTrue("World-horizontal FPV translation should succeed", scene.updateWorldPosition(camera.id, target))

        val after = scene.worldTransform(camera.id) ?: error("Updated camera world transform missing")
        assertEquals(horizontalDistance, after.position.x - before.position.x, 0.0001f)
        assertEquals("Horizontal FPV movement must not change world Y", before.position.y, after.position.y, 0.0001f)
        assertEquals("Horizontal FPV movement must not change world Z", before.position.z, after.position.z, 0.0001f)
        assertEquals("Moving an added Camera must not replace MainViewport", mainCameraId, scene.activeCameraId())
    }

    @Test
    fun parentingRejectsCyclesWithoutChangingExistingHierarchy() {
        val scene = SceneManager()
        val first = SceneObject(name = "First", type = SceneObjectType.OBJECT)
        val second = SceneObject(name = "Second", type = SceneObjectType.OBJECT)
        assertTrue(scene.addObject(first))
        assertTrue(scene.addObject(second))
        assertTrue(scene.setParent(second.id, first.id))

        assertTrue(!scene.setParent(first.id, second.id))
        assertEquals(null, scene.getObject(first.id)?.parentId)
        assertEquals(first.id, scene.getObject(second.id)?.parentId)
    }

    @Test
    fun removeObjectsOnlyDoesNotDeleteOtherBoneBranchesOrShapeDescendants() {
        val scene = SceneManager()
        val directShape = SceneObject(
            name = "Shape on selected Bone",
            type = SceneObjectType.SHAPE,
            sceneTreeParentOverride = true,
            sceneTreeParentId = "selected-bone"
        )
        val descendantShape = SceneObject(
            name = "Shape on child Bone",
            type = SceneObjectType.SHAPE,
            sceneTreeParentOverride = true,
            sceneTreeParentId = "child-bone"
        )
        val unrelatedShape = SceneObject(name = "Unrelated Shape", type = SceneObjectType.SHAPE)
        val meshChild = SceneObject(
            name = "Object under direct Shape",
            type = SceneObjectType.OBJECT,
            parentId = directShape.id
        )
        assertTrue(scene.addObject(directShape))
        assertTrue(scene.addObject(descendantShape))
        assertTrue(scene.addObject(unrelatedShape))
        assertTrue(scene.addObject(meshChild))

        assertTrue(scene.removeObjectsOnly(setOf(directShape.id)))

        assertEquals(null, scene.getObject(directShape.id))
        assertNotNull("A descendant object must not be recursively deleted", scene.getObject(meshChild.id))
        assertEquals(
            "Surviving transform children must be detached, not left with a dangling parent",
            null,
            scene.getObject(meshChild.id)?.parentId
        )
        assertNotNull("A Shape parented to a child Bone must survive", scene.getObject(descendantShape.id))
        assertNotNull("An unrelated Shape must survive", scene.getObject(unrelatedShape.id))
    }

    private fun assertMatrixClose(expected: FloatArray, actual: FloatArray) {
        assertEquals("Matrix length mismatch", expected.size, actual.size)
        expected.indices.forEach { index ->
            assertEquals("World matrix element $index changed", expected[index], actual[index], 0.0001f)
        }
    }
}
