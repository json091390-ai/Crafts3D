package com.crafts3d.ph.scene

import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.BezierPathPoint
import com.crafts3d.ph.animation.PathMotionAttachment
import com.crafts3d.ph.animation.PathMotionProjectData
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneProjectCodecPathMotionTest {
    private fun camera(identity: ProjectIdentity, name: String): SceneObject = SceneObject(
        name = name, type = SceneObjectType.CAMERA, projectId = identity.id,
        cameraPerspective = CameraPerspectiveState()
    )

    private fun path(id: String, name: String, offset: Float): BezierMotionPath = BezierMotionPath(
        id = id, name = name, points = listOf(
            BezierPathPoint(Vector3(offset, 0f, 0f), outgoingHandle = Vector3(1f, 0.5f, 0f)),
            BezierPathPoint(Vector3(offset + 4f, 2f, -3f), incomingHandle = Vector3(-1f, 0f, 0.5f))
        )
    )

    @Test fun roundTripsMultipleIndependentCameraPathsAndAllSettings() {
        val identity = ProjectIdentity.create("Path Motion Persistence")
        val cameraA = camera(identity, "FPV Camera 01")
        val cameraB = camera(identity, "FPV Camera 02")
        val pathA = path("path-a", "Path A", 0f).copy(parentObjectId = cameraA.id)
        val pathB = path("path-b", "Path B", 10f).copy(parentObjectId = cameraB.id)
        val data = PathMotionProjectData(
            paths = listOf(pathA, pathB),
            attachments = listOf(
                PathMotionAttachment(cameraA.id, pathA.id, 4, 84, 1.75f, true, false, true, 2.5f, Vector3(0f, 15f, 0f)),
                PathMotionAttachment(cameraB.id, pathB.id, 12, 112, 0.65f, false, true, false, 0.25f, Vector3(5f, -20f, 3f))
            )
        )
        val encoded = SceneProjectCodec.encode(identity, listOf(cameraA, cameraB), pathMotion = data)
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(data, decoded!!.pathMotion)
        assertEquals(SceneProjectCodec.CURRENT_SCHEMA_VERSION, JSONObject(encoded).getInt("schemaVersion"))
        assertEquals(2, decoded.pathMotion.paths.size)
        assertEquals(2, decoded.pathMotion.attachments.size)
    }

    @Test fun schemaSevenProjectsWithoutPathMotionStillLoad() {
        val identity = ProjectIdentity.create("Legacy Path Motion")
        val camera = camera(identity, "FPV Camera")
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(camera)))
        root.put("schemaVersion", 7).remove("pathMotion")
        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        assertTrue(decoded!!.pathMotion.paths.isEmpty())
        assertTrue(decoded.pathMotion.attachments.isEmpty())
    }

    @Test fun rejectsAttachmentToMissingPath() {
        val identity = ProjectIdentity.create("Invalid Path Reference")
        val camera = camera(identity, "FPV Camera")
        val data = PathMotionProjectData(listOf(path("known", "Path", 0f)), listOf(PathMotionAttachment(camera.id, "missing")))
        assertTrue(runCatching { SceneProjectCodec.encode(identity, listOf(camera), pathMotion = data) }.isFailure)
    }

    @Test fun rejectsAttachmentToInternalPerspectiveCamera() {
        val identity = ProjectIdentity.create("Internal Camera Isolation")
        val internalCamera = SceneObject(
            id = CameraPerspectiveState.DEFAULT_CAMERA_ID, name = "Internal Perspective View",
            type = SceneObjectType.CAMERA, projectId = identity.id, cameraPerspective = CameraPerspectiveState()
        )
        val path = path("path", "Path", 0f)
        val data = PathMotionProjectData(listOf(path), listOf(PathMotionAttachment(internalCamera.id, path.id)))
        assertTrue(runCatching { SceneProjectCodec.encode(identity, listOf(internalCamera), pathMotion = data) }.isFailure)
    }

    @Test fun rejectsDuplicateCameraAttachmentsWhenDecoding() {
        val identity = ProjectIdentity.create("Duplicate Camera Attachment")
        val camera = camera(identity, "FPV Camera")
        val path = path("path", "Path", 0f)
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(camera), pathMotion = PathMotionProjectData(listOf(path), listOf(PathMotionAttachment(camera.id, path.id)))))
        val attachments = root.getJSONObject("pathMotion").getJSONArray("attachments")
        attachments.put(JSONObject(attachments.getJSONObject(0).toString()))
        assertNull(SceneProjectCodec.decode(root.toString()))
    }
}
