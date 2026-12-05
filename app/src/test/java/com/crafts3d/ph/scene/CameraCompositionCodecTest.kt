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
    fun movieCameraMeshIsCompleteFiniteTriangleGeometryForDefaultAndAddedCameras() {
        val scene = SceneManager()
        val defaultCamera = scene.ensureDefaultCamera()
        val addedCamera = scene.addCamera() ?: error("Camera creation failed")

        listOf(defaultCamera, addedCamera).forEach { camera ->
            val positions = camera.meshPositions ?: error("Camera mesh missing")
            assertTrue(positions.isNotEmpty())
            assertEquals(0, positions.size % 9)
            assertTrue(positions.all { it.isFinite() })
            assertTrue(camera.selectable)
            assertEquals(SceneObjectType.CAMERA, camera.type)
        }
        assertTrue(defaultCamera.meshPositions !== addedCamera.meshPositions)
        assertTrue(defaultCamera.id != addedCamera.id)
    }

    @Test
    fun cameraHierarchyIsPersistedAndCyclesAreRejectedBySceneReplacementValidation() {
        val scene = SceneManager()
        scene.ensureDefaultCamera()
        val parent = SceneObject(
            name = "Camera Support",
            type = SceneObjectType.OBJECT,
            projectId = scene.projectIdentity().id
        )
        assertTrue(scene.addObject(parent))
        val camera = scene.addCamera() ?: error("Camera creation failed")
        val parentedCamera = camera.copy(parentId = parent.id)
        assertTrue(scene.removeObject(camera.id) != null)
        assertTrue(scene.addObject(parentedCamera))

        val payload = SceneProjectCodec.encode(
            scene.projectIdentity(),
            scene.allObjects(),
            scene.activeCameraId()
        )
        val decoded = SceneProjectCodec.decode(payload)
        assertNotNull(decoded)
        assertEquals(parent.id, decoded!!.objects.first { it.id == camera.id }.parentId)

        val cyclic = decoded.objects.map { item ->
            when (item.id) {
                parent.id -> item.copy(parentId = camera.id)
                camera.id -> item.copy(parentId = parent.id)
                else -> item
            }
        }
        val restored = SceneManager()
        assertTrue(!restored.replaceScene(decoded.identity, cyclic, decoded.activeCameraId))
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
    fun multipleCameraIdentitiesNamesAndViewStatesSurviveProjectRoundTrip() {
        val scene = SceneManager()
        val defaultCamera = scene.ensureDefaultCamera()
        val first = scene.addCamera() ?: error("First camera creation failed")
        val second = scene.addCamera() ?: error("Second camera creation failed")

        val firstState = (first.cameraPerspective ?: error("First camera state missing")).copy(
            yaw = 12f,
            pitch = 18f,
            distance = 9f,
            target = Vector3(1f, 2f, 3f),
            fieldOfView = 51f
        )
        val secondState = (second.cameraPerspective ?: error("Second camera state missing")).copy(
            yaw = 84f,
            pitch = -22f,
            distance = 15f,
            target = Vector3(-4f, 5f, -6f),
            fieldOfView = 67f
        )
        assertTrue(scene.updateCameraPerspective(first.id, firstState))
        assertTrue(scene.updateCameraPerspective(second.id, secondState))
        assertTrue(scene.activateCamera(second.id))

        val payload = SceneProjectCodec.encode(
            scene.projectIdentity(),
            scene.allObjects(),
            scene.activeCameraId()
        )
        val decoded = SceneProjectCodec.decode(payload)
        assertNotNull(decoded)

        val restoredObjects = decoded!!.objects.associateBy { it.id }
        assertEquals(CameraPerspectiveState.DEFAULT_CAMERA_ID, restoredObjects[defaultCamera.id]?.id)
        assertEquals("Camera 01", restoredObjects[first.id]?.name)
        assertEquals("Camera 02", restoredObjects[second.id]?.name)
        assertEquals(firstState, restoredObjects[first.id]?.cameraPerspective)
        assertEquals(secondState, restoredObjects[second.id]?.cameraPerspective)
        assertEquals(second.id, decoded.activeCameraId)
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
