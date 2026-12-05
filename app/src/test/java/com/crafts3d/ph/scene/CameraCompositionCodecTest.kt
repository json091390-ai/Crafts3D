package com.crafts3d.ph.scene

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraCompositionCodecTest {
    @Test
    fun addedCamerasAreVisibleSceneObjectsAndDoNotChangeActiveCamera() {
        val scene = SceneManager()
        val defaultCamera = scene.ensureDefaultCamera()
        val first = scene.addCamera() ?: error("First camera creation failed")
        val second = scene.addCamera() ?: error("Second camera creation failed")

        assertEquals(CameraPerspectiveState.DEFAULT_CAMERA_ID, scene.activeCameraId())
        assertEquals("Camera 01", first.name)
        assertEquals("Camera 02", second.name)
        assertTrue(first.meshPositions?.isNotEmpty() == true)
        assertTrue(second.meshPositions?.isNotEmpty() == true)
        assertTrue(scene.removeObject(defaultCamera.id) == null)
    }

    @Test
    fun cameraParentAndUnparentPreserveWorldTransformAndRejectCycles() {
        val scene = SceneManager()
        scene.ensureDefaultCamera()
        val parent = SceneObject(
            name = "Camera Support",
            type = SceneObjectType.OBJECT,
            transform = Transform3D(
                position = Vector3(2f, 1f, -3f),
                rotation = Vector3(0f, 25f, 0f),
                scale = Vector3(1.5f, 1.5f, 1.5f)
            ),
            projectId = scene.projectIdentity().id
        )
        assertTrue(scene.addObject(parent))
        val camera = scene.addCamera() ?: error("Camera creation failed")
        assertTrue(scene.updateWorldPosition(camera.id, Vector3(4f, 2f, 1f)))
        val before = scene.worldTransform(camera.id) ?: error("Camera world transform missing")

        assertTrue(scene.setParent(camera.id, parent.id))
        val parented = scene.worldTransform(camera.id) ?: error("Parented camera transform missing")
        assertEquals(before.position.x, parented.position.x, 0.001f)
        assertEquals(before.position.y, parented.position.y, 0.001f)
        assertEquals(before.position.z, parented.position.z, 0.001f)

        assertTrue(scene.setParent(camera.id, null))
        val unparented = scene.worldTransform(camera.id) ?: error("Unparented camera transform missing")
        assertEquals(before.position.x, unparented.position.x, 0.001f)
        assertEquals(before.position.y, unparented.position.y, 0.001f)
        assertEquals(before.position.z, unparented.position.z, 0.001f)
        assertTrue(!scene.setParent(parent.id, camera.id))
    }

    @Test
    fun selectingCameraForEditingDoesNotSwitchActiveCamera() {
        val scene = SceneManager()
        scene.ensureDefaultCamera()
        val camera = scene.addCamera() ?: error("Camera creation failed")
        val activeBefore = scene.activeCameraId()
        assertTrue(scene.selectObject(camera.id))
        assertEquals(activeBefore, scene.activeCameraId())
        assertEquals(camera.id, scene.selectedObjectId())
    }

    @Test
    fun deletingActiveAdditionalCameraFallsBackToDefaultCamera() {
        val scene = SceneManager()
        scene.ensureDefaultCamera()
        val additional = scene.addCamera() ?: error("Camera creation failed")
        assertTrue(scene.activateCamera(additional.id))
        assertTrue(scene.removeObject(additional.id) != null)
        assertEquals(CameraPerspectiveState.DEFAULT_CAMERA_ID, scene.activeCameraId())
    }

    @Test
    fun landscapeAndPortraitProfilesRoundTripIndependently() {
        val scene = SceneManager()
        scene.ensureDefaultCamera()
        val camera = scene.addCamera() ?: error("Camera creation failed")
        val original = camera.cameraPerspective ?: error("Camera perspective missing")
        val updated = original.copy(
            landscapeProfile = CameraCompositionProfile(
                positionX = 1.5f,
                positionY = -0.5f,
                zoom = 1.25f,
                fieldOfView = 52f
            ),
            portraitProfile = CameraCompositionProfile(
                positionX = -2f,
                positionY = 3f,
                zoom = 2.4f,
                fieldOfView = 38f
            ),
            selectedComposition = CameraCompositionMode.PORTRAIT
        )
        assertTrue(scene.updateCameraPerspective(camera.id, updated))
        assertTrue(scene.activateCamera(camera.id))

        val payload = SceneProjectCodec.encode(
            scene.projectIdentity(),
            scene.allObjects(),
            scene.activeCameraId()
        )
        val decoded = SceneProjectCodec.decode(payload)
        assertNotNull(decoded)
        val restored = decoded!!.objects.first { it.id == camera.id }.cameraPerspective
        assertEquals(updated.landscapeProfile, restored?.landscapeProfile)
        assertEquals(updated.portraitProfile, restored?.portraitProfile)
        assertEquals(CameraCompositionMode.PORTRAIT, restored?.selectedComposition)
        assertEquals(camera.id, decoded.activeCameraId)
    }

    @Test
    fun schemaFiveProjectWithoutCameraDataStillLoadsAndCanReceiveDefaultCamera() {
        val scene = SceneManager()
        val shape = SceneObject(name = "Legacy Cube", type = SceneObjectType.SHAPE, projectId = scene.projectIdentity().id)
        assertTrue(scene.addObject(shape))
        val root = JSONObject(
            SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects(), null)
        )
        root.put("schemaVersion", 5)
        root.remove("activeCameraId")
        val objects = root.getJSONArray("objects")
        for (index in 0 until objects.length()) {
            objects.getJSONObject(index).remove("cameraPerspective")
        }

        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        val restored = SceneManager()
        assertTrue(restored.replaceScene(decoded!!.identity, decoded.objects, decoded.activeCameraId))
        restored.ensureDefaultCamera()
        assertNotNull(restored.getObject(CameraPerspectiveState.DEFAULT_CAMERA_ID))
        assertEquals(CameraPerspectiveState.DEFAULT_CAMERA_ID, restored.activeCameraId())
    }
}
