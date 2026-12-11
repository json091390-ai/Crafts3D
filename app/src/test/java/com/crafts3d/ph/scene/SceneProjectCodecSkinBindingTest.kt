package com.crafts3d.ph.scene

import com.crafts3d.ph.rig.BoneInfluence
import com.crafts3d.ph.rig.MeshSkinBinding
import com.crafts3d.ph.rig.SkinningMatrix4
import com.crafts3d.ph.rig.VertexSkinWeights
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SceneProjectCodecSkinBindingTest {
    private fun skinnedObject(): Pair<ProjectIdentity, SceneObject> {
        val scene = SceneManager()
        val vertices = listOf(
            Vector3(-1f, -1f, 0f),
            Vector3(1f, -1f, 0f),
            Vector3(0f, 1f, 0f)
        )
        val topology = MeshTopology(
            vertices = vertices,
            edges = listOf(MeshEdge(0, 1), MeshEdge(1, 2), MeshEdge(2, 0)),
            faces = listOf(MeshFace(listOf(0, 1, 2)))
        )
        val objectValue = SceneObject(
            name = "Skinned Triangle",
            type = SceneObjectType.CHARACTER,
            meshTopology = topology,
            meshSkinBinding = MeshSkinBinding(
                ownerId = "pending",
                bindVertices = vertices,
                vertexWeights = List(vertices.size) {
                    VertexSkinWeights(listOf(BoneInfluence("root", 1f)))
                },
                inverseBindMatrices = mapOf("root" to SkinningMatrix4.identity())
            )
        )
        check(scene.addObject(objectValue))
        val registered = scene.allObjects().single()
        return scene.projectIdentity() to registered.copy(
            meshSkinBinding = registered.meshSkinBinding!!.copy(ownerId = registered.id)
        )
    }

    @Test
    fun roundTripsMeshSkinBindingWithStableVertexAndBoneIds() {
        val (identity, item) = skinnedObject()
        val decoded = SceneProjectCodec.decode(SceneProjectCodec.encode(identity, listOf(item)))
        assertNotNull(decoded)
        val restored = decoded!!.objects.single().meshSkinBinding
        assertNotNull(restored)
        assertEquals(item.meshSkinBinding, restored)
    }

    @Test
    fun rejectsSkinBindingWhoseOwnerDoesNotMatchSceneObject() {
        val (identity, item) = skinnedObject()
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(item)))
        root.getJSONArray("objects").getJSONObject(0)
            .getJSONObject("meshSkinBinding").put("ownerId", "another-object")
        assertNull(SceneProjectCodec.decode(root.toString()))
    }

    @Test
    fun rejectsSkinBindingWeightsThatDoNotSumToOne() {
        val (identity, item) = skinnedObject()
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(item)))
        val firstWeights = root.getJSONArray("objects").getJSONObject(0)
            .getJSONObject("meshSkinBinding").getJSONArray("vertexWeights")
        firstWeights.getJSONArray(0).getJSONObject(0).put("weight", 0.25)
        assertNull(SceneProjectCodec.decode(root.toString()))
    }
}
