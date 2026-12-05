package com.crafts3d.ph.scene

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SceneProjectCodecTest {
    @Test
    fun codecRoundTripsProjectIdentityObjectsAndHierarchy() {
        val source = SceneManager()
        val mother = source.addGroup("Mother")!!
        val child = SceneObject(
            name = "Cube",
            type = SceneObjectType.SHAPE,
            primitive = PrimitiveMesh.CUBE,
            transform = Transform3D(
                position = Vector3(1.25f, -2f, 3f),
                rotation = Vector3(10f, 20f, 30f),
                scale = Vector3(2f, 1.5f, 0.5f)
            ),
            visible = false,
            locked = true,
            materialColor = 0xFFD9DEE7.toInt()
        )
        val independent = SceneObject(name = "Independent Sphere", type = SceneObjectType.SHAPE, primitive = PrimitiveMesh.SPHERE)
        assertTrue(source.addObject(child))
        assertTrue(source.addObject(independent))
        assertTrue(source.setParent(child.id, mother.id))
        assertTrue(source.renameProject("My Project"))

        val encoded = SceneProjectCodec.encode(source.projectIdentity(), source.allObjects())
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        val restored = decoded!!
        assertEquals(source.projectIdentity(), restored.identity)
        assertEquals(source.allObjects(), restored.objects)

        val target = SceneManager()
        assertTrue(target.replaceScene(restored.identity, restored.objects))
        assertEquals(restored.identity, target.projectIdentity())
        assertEquals(source.allObjects(), target.allObjects())
        assertEquals(null, target.allObjects().first { it.id == independent.id }.parentId)
        assertEquals(mother.id, target.getObject(child.id)!!.parentId)
    }

    @Test
    fun editableMeshGeometryRoundTripsAndLegacySchemaV1StillLoads() {
        val scene = SceneManager()
        val positions = listOf(
            -1f, -1f, 0f,  1f, -1f, 0f,  1f, 1f, 0f,
            -1f, -1f, 0f,  1f, 1f, 0f,  -1f, 1f, 0f
        )
        val topology = MeshTopology(
            vertices = listOf(Vector3(-1f, -1f, 0f), Vector3(1f, -1f, 0f), Vector3(1f, 1f, 0f), Vector3(-1f, 1f, 0f)),
            edges = listOf(MeshEdge(0, 1), MeshEdge(1, 2), MeshEdge(2, 3), MeshEdge(3, 0)),
            faces = listOf(MeshFace(listOf(0, 1, 2, 3))),
            cutEdges = listOf(MeshEdge(0, 1)),
            subdivisionEdges = listOf(MeshEdge(2, 3))
        )
        val shape = SceneObject(
            name = "Edited Plane",
            type = SceneObjectType.SHAPE,
            primitive = PrimitiveMesh.PLANE,
            meshPositions = positions,
            meshTopology = topology
        )
        assertTrue(scene.addObject(shape))
        val encoded = SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects())
        val restored = SceneProjectCodec.decode(encoded)!!
        assertEquals(positions, restored.objects.single().meshPositions)
        assertEquals(topology, restored.objects.single().meshTopology)

        val legacy = encoded
            .replace("\"schemaVersion\":6", "\"schemaVersion\":5")
            .replace(",\"activeCameraId\":null", "")
            .replace(",\"cameraPerspective\":null", "")
            .replace(",\"meshPositions\":null", "")
            .replace(Regex(",\"meshPositions\":\\[[^]]*\\]"), "")
        assertNotNull(SceneProjectCodec.decode(legacy))
        assertNull(SceneProjectCodec.decode(encoded.replace("\"schemaVersion\":6", "\"schemaVersion\":999")))
    }

    @Test
    fun cameraObjectsRoundTripWithPerspectiveActiveStateAndParenting() {
        val source = SceneManager()
        val defaultCamera = source.ensureDefaultCamera()
        val rig = source.addGroup("Camera Rig")!!
        val additional = source.addCamera()!!
        assertEquals("Camera 01", additional.name)
        assertTrue(source.setParent(additional.id, rig.id))
        val perspective = CameraPerspectiveState(
            yaw = 72f,
            pitch = -18f,
            distance = 12.5f,
            target = Vector3(1.5f, 2.25f, -3f),
            fieldOfView = 58f
        )
        assertTrue(source.updateCameraPerspective(additional.id, perspective))
        assertTrue(source.activateCamera(additional.id))

        val encoded = SceneProjectCodec.encode(
            source.projectIdentity(),
            source.allObjects(),
            source.activeCameraId()
        )
        val decoded = SceneProjectCodec.decode(encoded)!!
        assertEquals(additional.id, decoded.activeCameraId)
        val restoredCamera = decoded.objects.first { it.id == additional.id }
        assertEquals(SceneObjectType.CAMERA, restoredCamera.type)
        assertEquals(perspective, restoredCamera.cameraPerspective)
        assertEquals(rig.id, restoredCamera.parentId)

        val target = SceneManager()
        assertTrue(target.replaceScene(decoded.identity, decoded.objects, decoded.activeCameraId))
        assertEquals(additional.id, target.activeCameraId())
        assertNull(target.removeObject(defaultCamera.id))
        assertNotNull(target.getObject(defaultCamera.id))
    }

    @Test
    fun malformedOrUnsupportedProjectFilesAreRejected() {
        assertNull(SceneProjectCodec.decode("not json"))
        assertNull(SceneProjectCodec.decode("""{"format":"crafts3d","schemaVersion":999}"""))
        val scene = SceneManager()
        assertTrue(scene.addObject(SceneObject(name = "Cube", type = SceneObjectType.SHAPE)))
        val encoded = SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects())
        val mismatched = encoded.replace(scene.projectIdentity().id, "foreign-project")
        assertNull(SceneProjectCodec.decode(mismatched))
    }

    @Test
    fun failedSceneReplacementDoesNotDestroyCurrentScene() {
        val scene = SceneManager()
        val existing = SceneObject(name = "Existing", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(existing))
        val beforeIdentity = scene.projectIdentity()
        val beforeObjects = scene.allObjects()

        val foreignIdentity = ProjectIdentity.create("Foreign")
        val invalid = SceneObject(
            name = "Invalid",
            type = SceneObjectType.SHAPE,
            projectId = foreignIdentity.id,
            parentId = "missing-parent"
        )
        assertFalse(scene.replaceScene(foreignIdentity, listOf(invalid)))

        assertEquals(beforeIdentity, scene.projectIdentity())
        assertEquals(beforeObjects, scene.allObjects())
        assertNotNull(scene.getObject(existing.id))
    }
}
