package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import org.junit.Assert.*
import org.junit.Test

class CharacterMeshScannerTest {
    @Test fun scansAllSeparateMeshesUnderSelectedAssetRoot() {
        val root = SceneObject(id = "asset", name = "Avatar", type = SceneObjectType.GROUP)
        val body = SceneObject(id = "body", name = "Body", type = SceneObjectType.CHARACTER, parentId = "asset",
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f))
        val hair = SceneObject(id = "hair", name = "Hair", type = SceneObjectType.OBJECT, parentId = "asset",
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f))
        val eyes = SceneObject(id = "eyes", name = "Eyes", type = SceneObjectType.OBJECT, parentId = "asset",
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
            sceneTreeParentOverride = true, sceneTreeParentId = "eye-bone", rigidBoneAttachment = true)
        val camera = SceneObject(id = "camera", name = "Camera", type = SceneObjectType.CAMERA, parentId = "asset")
        val report = CharacterMeshScanner.scan(listOf(root, body, hair, eyes, camera), "body")!!
        assertEquals("asset", report.rootObjectId)
        assertEquals(setOf("body", "hair", "eyes"), report.meshes.map { it.objectId }.toSet())
        assertEquals("eye-bone", report.meshes.first { it.objectId == "eyes" }.rigidBoneParentId)
        assertEquals(listOf("Camera"), report.ignoredObjects)
    }

    @Test fun reportsHiddenLockedAndTopologyMeshesWithoutMutatingThem() {
        val root = SceneObject(id = "root", name = "Root", type = SceneObjectType.GROUP)
        val hidden = SceneObject(id = "hidden", name = "Hidden", type = SceneObjectType.OBJECT,
            parentId = "root", visible = false, locked = true,
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f))
        val report = CharacterMeshScanner.scan(listOf(root, hidden), "root")!!
        assertEquals(1, report.meshCount)
        assertEquals(1, report.hiddenMeshCount)
        assertEquals(1, report.lockedMeshCount)
        assertTrue(hidden.locked)
        assertFalse(hidden.visible)
    }

    @Test fun rejectsMissingSelectionAndDoesNotScanUnrelatedRoot() {
        val first = SceneObject(id = "first", name = "First", type = SceneObjectType.GROUP)
        val firstMesh = SceneObject(id = "first-mesh", name = "Mesh A", type = SceneObjectType.OBJECT, parentId = "first")
        val other = SceneObject(id = "other", name = "Other", type = SceneObjectType.OBJECT)
        assertNull(CharacterMeshScanner.scan(listOf(first, firstMesh, other), "missing"))
        val report = CharacterMeshScanner.scan(listOf(first, firstMesh, other), "first")!!
        assertEquals(listOf("first-mesh"), report.meshes.map { it.objectId })
    }

    @Test fun scansImporterNormalizedMeshesWithoutDependingOnFileExtension() {
        val root = SceneObject(id = "import-root", name = "Imported Character", type = SceneObjectType.GROUP)
        // glTF/GLB meshes retain source-node metadata; OBJ meshes are ordinary
        // SceneObjects. The scanner must inventory both through the same scene tree.
        val gltfBody = SceneObject(
            id = "gltf-body", name = "Body", type = SceneObjectType.OBJECT,
            parentId = root.id, meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
            importedRigAssetId = "asset-gltf", importedGltfMeshIndex = 0,
            importedGltfPrimitiveIndex = 0, importedGltfNodeIndices = listOf(2)
        )
        val objHair = SceneObject(
            id = "obj-hair", name = "Hair", type = SceneObjectType.OBJECT,
            parentId = root.id, meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        )
        val report = CharacterMeshScanner.scan(listOf(root, gltfBody, objHair), gltfBody.id)!!
        assertEquals(setOf(gltfBody.id, objHair.id), report.meshes.map { it.objectId }.toSet())
        assertEquals(2, report.meshCount)
    }

}
