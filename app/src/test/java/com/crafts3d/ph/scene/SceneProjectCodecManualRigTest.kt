package com.crafts3d.ph.scene

import com.crafts3d.ph.rigging.ManualRig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneProjectCodecManualRigTest {
    @Test fun roundTripsManualRigJointsAndControls() {
        val identity = ProjectIdentity.create("Rig Persistence")
        val mesh = SceneObject(name = "Character Mesh", type = SceneObjectType.CHARACTER, projectId = identity.id)
        val baseChain = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!
        val chain = baseChain.copy(joints = baseChain.joints.mapIndexed { index, joint ->
            joint.copy(
                rotation = Vector3(index * 10f, index * 20f, index * 30f),
                scale = Vector3(1f + index * 0.1f, 1f + index * 0.2f, 1f + index * 0.3f)
            )
        })
        val endId = chain.endJoints.single().id
        val rig = chain.createIkHandle(Vector3(1f, 2f, 0f))!!
            .createBoneHandleForJoint(endId, Vector3(1.4f, 2f, 0f), "LeftHandleBone")!!
        val encoded = SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(rig, decoded!!.manualRig)
        assertEquals(SceneProjectCodec.CURRENT_SCHEMA_VERSION, JSONObject(encoded).getInt("schemaVersion"))
    }

    @Test fun roundTripsExactAffineBindMatricesOnImportedJoints() {
        val identity = ProjectIdentity.create("Affine Rig Persistence")
        val mesh = SceneObject(name = "Character Mesh", type = SceneObjectType.CHARACTER, projectId = identity.id)
        val base = ManualRig.create(Vector3())!!
        val shear = listOf(
            1f,0f,0f,0f,
            0.5f,1f,0f,0f,
            0f,0f,1f,0f,
            0f,0f,0f,1f
        )
        val bindPose = listOf(
            1f,0f,0f,0f,
            0f,1f,0f,0f,
            0f,0f,1f,0f,
            0f,0f,0f,1f
        )
        val rig = base.copy(joints = base.joints.map {
            it.copy(bindWorldMatrix = shear, bindPoseMatrix = bindPose)
        })
        val decoded = SceneProjectCodec.decode(
            SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        )

        assertNotNull(decoded)
        assertEquals(rig, decoded!!.manualRig)
        assertEquals(shear, decoded.manualRig!!.joints.single().bindWorldMatrix)
        assertEquals(bindPose, decoded.manualRig!!.joints.single().bindPoseMatrix)
    }

    @Test fun roundTripsImportedGltfRigAssetAndSourceMeshReferences() {
        val identity = ProjectIdentity.create("Imported glTF Rig")
        val rigSource = JSONObject()
            .put("format", "crafts3d-gltf-rig-v1")
            .put("gltf", JSONObject().put("skins", org.json.JSONArray().put(JSONObject().put("joints", org.json.JSONArray().put(0)))))
            .toString()
        val assetId = "imported-rig-asset"
        val firstMesh = SceneObject(
            name = "Character Body",
            type = SceneObjectType.OBJECT,
            projectId = identity.id,
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
            importedRigDataJson = rigSource,
            importedRigAssetId = assetId,
            importedGltfMeshIndex = 2,
            importedGltfPrimitiveIndex = 0,
            importedGltfNodeIndices = listOf(1, 4),
            meshTexCoords = listOf(0f, 0f, 1f, 0f, 0f, 1f),
            materialTextureBase64 = "dGV4dHVyZQ=="
        )
        val secondMesh = SceneObject(
            name = "Character Face",
            type = SceneObjectType.OBJECT,
            projectId = identity.id,
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
            importedRigAssetId = assetId,
            importedGltfMeshIndex = 3,
            importedGltfPrimitiveIndex = 1,
            importedGltfNodeIndices = listOf(2)
        )
        val decoded = SceneProjectCodec.decode(SceneProjectCodec.encode(identity, listOf(firstMesh, secondMesh)))
        assertNotNull(decoded)
        assertEquals(firstMesh, decoded!!.objects[0])
        assertEquals(secondMesh, decoded.objects[1])
    }

    @Test fun roundTripsRigSceneTreeParentReference() {
        val identity = ProjectIdentity.create("Rig Scene Link")
        val mesh = SceneObject(name = "Character Mesh", type = SceneObjectType.CHARACTER, projectId = identity.id)
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .copy(sceneObjectParentId = mesh.id)

        val encoded = SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(mesh.id, decoded!!.manualRig!!.sceneObjectParentId)
        assertEquals(rig, decoded.manualRig)
    }

    @Test fun roundTripsIndependentBoneSceneTreeParentOverride() {
        val identity = ProjectIdentity.create("Bone Tree Parent")
        val mesh = SceneObject(name = "Character Mesh", type = SceneObjectType.CHARACTER, projectId = identity.id)
        val baseRig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Bone")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Lower Bone")!!
        val lower = baseRig.endJoints.single()
        val rig = baseRig.copy(joints = baseRig.joints.map {
            if (it.id == lower.id) it.copy(
                sceneTreeParentOverride = true,
                sceneTreeParentId = mesh.id
            ) else it
        })

        val encoded = SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        val restoredLower = decoded!!.manualRig!!.joints.single { it.id == lower.id }
        assertEquals(lower.parentJointId, restoredLower.parentJointId)
        assertTrue(restoredLower.sceneTreeParentOverride)
        assertEquals(mesh.id, restoredLower.sceneTreeParentId)
        assertEquals(rig, decoded.manualRig)
    }

    @Test fun rejectsBoneSceneTreeParentThatDoesNotExist() {
        val identity = ProjectIdentity.create("Invalid Bone Tree Parent")
        val mesh = SceneObject(name = "Character Mesh", type = SceneObjectType.CHARACTER, projectId = identity.id)
        val baseRig = ManualRig.create(Vector3())!!.appendJoint(Vector3(0f, 1f, 0f))!!
        val end = baseRig.endJoints.single()
        val rig = baseRig.copy(joints = baseRig.joints.map {
            if (it.id == end.id) it.copy(sceneTreeParentOverride = true, sceneTreeParentId = "missing-object")
            else it
        })
        val encoded = SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        assertNull(SceneProjectCodec.decode(encoded))
    }

    @Test fun roundTripsSceneObjectParentedUnderBoneWithoutChangingTransformParent() {
        val identity = ProjectIdentity.create("Object Under Bone")
        val mesh = SceneObject(
            name = "Body Mesh",
            type = SceneObjectType.SHAPE,
            projectId = identity.id
        )
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Bone")!!
        val upper = rig.joints.single { it.name == "Upper Bone" }
        val linkedMesh = mesh.copy(
            sceneTreeParentOverride = true,
            sceneTreeParentId = upper.id,
            rigidBoneAttachment = true
        )

        val encoded = SceneProjectCodec.encode(identity, listOf(linkedMesh), manualRig = rig)
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        val restored = decoded!!.objects.single()
        assertNull(restored.parentId)
        assertTrue(restored.sceneTreeParentOverride)
        assertEquals(upper.id, restored.sceneTreeParentId)
        assertTrue(restored.rigidBoneAttachment)
        assertEquals(linkedMesh, restored)
    }

    @Test fun rejectsCyclesAcrossSceneObjectsAndRigBones() {
        val identity = ProjectIdentity.create("Cross Tree Cycle")
        val mesh = SceneObject(
            name = "Body Mesh",
            type = SceneObjectType.SHAPE,
            projectId = identity.id,
            sceneTreeParentOverride = true,
            sceneTreeParentId = "upper-bone"
        )
        val baseRig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Bone")!!
        val upper = baseRig.joints.single { it.name == "Upper Bone" }
        val rig = baseRig.copy(joints = baseRig.joints.map {
            if (it.id == upper.id) it.copy(
                sceneTreeParentOverride = true,
                sceneTreeParentId = mesh.id
            ) else it
        })

        val encoded = SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        assertNull(SceneProjectCodec.decode(encoded))
    }

    @Test fun rejectsSceneObjectTreeParentThatReferencesMissingBone() {
        val identity = ProjectIdentity.create("Missing Bone Parent")
        val mesh = SceneObject(
            name = "Body Mesh",
            type = SceneObjectType.SHAPE,
            projectId = identity.id,
            sceneTreeParentOverride = true,
            sceneTreeParentId = "missing-bone"
        )
        val rig = ManualRig.create(Vector3())!!
        val encoded = SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        assertNull(SceneProjectCodec.decode(encoded))
    }

    @Test fun rejectsRigSceneParentThatDoesNotExist() {
        val identity = ProjectIdentity.create("Invalid Rig Scene Link")
        val mesh = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val rig = ManualRig.create(Vector3())!!.copy(sceneObjectParentId = "missing-shape")
        val encoded = SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        assertNull(SceneProjectCodec.decode(encoded))
    }

    @Test fun legacyProjectWithoutRigStillLoads() {
        val identity = ProjectIdentity.create("Legacy No Rig")
        val mesh = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(mesh)))
        root.remove("manualRig")
        root.put("schemaVersion", 10)
        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        assertNull(decoded!!.manualRig)
    }

    @Test fun rejectsMalformedRigHierarchy() {
        val identity = ProjectIdentity.create("Invalid Rig")
        val mesh = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val rig = ManualRig.create(Vector3())!!.appendJoint(Vector3(0f, 1f, 0f))!!
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig))
        val joints = root.getJSONObject("manualRig").getJSONArray("joints")
        joints.getJSONObject(1).put("parentJointId", "missing-parent")
        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test fun legacyBoneHandleDefaultsToFollowingWithDerivedOffset() {
        val identity = ProjectIdentity.create("Legacy Bone Handle")
        val mesh = SceneObject(name = "Character Mesh", type = SceneObjectType.CHARACTER, projectId = identity.id)
        val base = ManualRig.create(Vector3())!!.appendJoint(Vector3(0f, 1f, 0f))!!
        val source = base.endJoints.single()
        val rig = base.createBoneHandleForJoint(source.id, Vector3(0.4f, 1f, 0f))!!
        val encoded = JSONObject(SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig))
        val handles = encoded.getJSONObject("manualRig").getJSONArray("boneHandles")
        handles.getJSONObject(0).remove("followsSource")
        handles.getJSONObject(0).remove("sourceOffset")

        val decoded = SceneProjectCodec.decode(encoded.toString())

        assertNotNull(decoded)
        val handle = decoded!!.manualRig!!.boneHandles.single()
        assertTrue(handle.followsSource)
        assertEquals(Vector3(0.4f, 0f, 0f), handle.sourceOffset)
    }

}
