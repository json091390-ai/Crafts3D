package com.crafts3d.ph.scene

import com.crafts3d.ph.rigging.ManualRig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SceneProjectCodecManualRigTest {
    @Test fun roundTripsManualRigJointsAndControls() {
        val identity = ProjectIdentity.create("Rig Persistence")
        val mesh = SceneObject(name = "Character Mesh", type = SceneObjectType.CHARACTER, projectId = identity.id)
        val chain = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!
        val endId = chain.endJoints.single().id
        val rig = chain.createIkHandle(Vector3(1f, 2f, 0f))!!
            .createBoneHandleForJoint(endId, Vector3(1.4f, 2f, 0f), "LeftHandleBone")!!
        val encoded = SceneProjectCodec.encode(identity, listOf(mesh), manualRig = rig)
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(rig, decoded!!.manualRig)
        assertEquals(12, JSONObject(encoded).getInt("schemaVersion"))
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
}
