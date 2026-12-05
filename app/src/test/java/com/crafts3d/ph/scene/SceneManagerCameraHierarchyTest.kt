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

    private fun assertMatrixClose(expected: FloatArray, actual: FloatArray) {
        assertEquals("Matrix length mismatch", expected.size, actual.size)
        expected.indices.forEach { index ->
            assertEquals("World matrix element $index changed", expected[index], actual[index], 0.0001f)
        }
    }
}
