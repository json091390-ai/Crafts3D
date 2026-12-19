package com.crafts3d.ph.scene

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneProjectCodecMeshMetadataTest {
    private fun sceneWithEditableMesh(): SceneManager {
        val scene = SceneManager()
        val topology = MeshTopology(
            vertices = listOf(
                Vector3(-1f, -1f, 0f),
                Vector3(1f, -1f, 0f),
                Vector3(1f, 1f, 0f),
                Vector3(-1f, 1f, 0f)
            ),
            edges = listOf(
                MeshEdge(0, 1), MeshEdge(1, 2),
                MeshEdge(2, 3), MeshEdge(3, 0)
            ),
            faces = listOf(MeshFace(listOf(0, 1, 2, 3))),
            cutEdges = listOf(MeshEdge(0, 1)),
            subdivisionEdges = listOf(MeshEdge(2, 3)),
            subdivisionLevel = 2
        )
        val shape = SceneObject(
            name = "Editable Plane",
            type = SceneObjectType.SHAPE,
            primitive = PrimitiveMesh.PLANE,
            meshPositions = listOf(
                -1f, -1f, 0f, 1f, -1f, 0f, 1f, 1f, 0f,
                -1f, -1f, 0f, 1f, 1f, 0f, -1f, 1f, 0f
            ),
            meshTopology = topology,
            smoothSurface = true
        )
        check(scene.addObject(shape))
        return scene
    }

    @Test
    fun roundTripsPermanentAndSubdivisionEdgesSeparatelyWithSmoothSurface() {
        val scene = sceneWithEditableMesh()
        val decoded = SceneProjectCodec.decode(
            SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects())
        )
        assertNotNull(decoded)
        val restored = decoded!!.objects.single()
        assertEquals(scene.allObjects().single().meshTopology, restored.meshTopology)
        assertEquals(listOf(MeshEdge(0, 1)), restored.meshTopology!!.cutEdges)
        assertEquals(listOf(MeshEdge(2, 3)), restored.meshTopology!!.subdivisionEdges)
        assertTrue(restored.smoothSurface)
        assertEquals(2, restored.meshTopology!!.subdivisionLevel)
    }

    @Test
    fun missingSubdivisionEdgesLoadsAsEmptyForOlderProjectFiles() {
        val scene = sceneWithEditableMesh()
        val root = JSONObject(
            SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects())
        )
        val objects = root.getJSONArray("objects")
        val topology = objects.getJSONObject(0).getJSONObject("meshTopology")
        topology.remove("subdivisionEdges")
        topology.remove("subdivisionLevel")

        val decoded = SceneProjectCodec.decode(root.toString())
        assertNotNull(decoded)
        val restoredTopology = decoded!!.objects.single().meshTopology
        assertNotNull(restoredTopology)
        assertTrue(restoredTopology!!.subdivisionEdges.isEmpty())
        assertEquals(0, restoredTopology.subdivisionLevel)
        assertEquals(listOf(MeshEdge(0, 1)), restoredTopology.cutEdges)
    }
    @Test
    fun roundTripsImportedSkinJointMatricesAndVertexWeights() {
        val scene = SceneManager()
        val binding = SkinningData(
            jointMatrices = listOf(
                listOf(
                    1f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0.25f, 0f, 0f, 1f
                )
            ),
            vertexInfluences = List(3) {
                VertexSkinWeights(
                    joints = listOf(0, 0, 0, 0),
                    weights = listOf(1f, 0f, 0f, 0f)
                )
            },
            jointNodeIndices = listOf(7)
        )
        val characterPart = SceneObject(
            name = "Skinned Part",
            type = SceneObjectType.CHARACTER,
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
            skinningData = binding
        )
        assertTrue(scene.addObject(characterPart))

        val decoded = SceneProjectCodec.decode(
            SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects())
        )
        assertNotNull(decoded)
        assertEquals(binding, decoded!!.objects.single().skinningData)
    }

    @Test
    fun rejectsSkinBindingsWithInvalidJointIndices() {
        val scene = SceneManager()
        val invalidBinding = SkinningData(
            jointMatrices = listOf(List(16) { if (it % 5 == 0) 1f else 0f }),
            vertexInfluences = List(3) {
                VertexSkinWeights(
                    joints = listOf(1, 0, 0, 0),
                    weights = listOf(1f, 0f, 0f, 0f)
                )
            }
        )
        val characterPart = SceneObject(
            name = "Invalid Skin",
            type = SceneObjectType.CHARACTER,
            meshPositions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
            skinningData = invalidBinding
        )
        assertFalse(scene.addObject(characterPart))
    }

    @Test
    fun importedSkeletonHierarchyAndBoneLocksRoundTrip() {
        val scene = SceneManager()
        val group = scene.addGroup("ZIP Character")!!
        val identity = listOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        val childPose = identity.toMutableList().also { it[13] = 0.35f }
        val bones = listOf(
            SkeletonBoneState("Root", 0, null, null, identity, identity),
            SkeletonBoneState("UpperArm", 1, 0, 0, identity, childPose, locked = true)
        )
        assertTrue(scene.setSkeletonBones(group.id, bones))
        val decoded = SceneProjectCodec.decode(
            SceneProjectCodec.encode(scene.projectIdentity(), scene.allObjects())
        )
        assertNotNull(decoded)
        assertEquals(bones, decoded!!.objects.single().skeletonBones)
    }

    @Test
    fun lockedBoneRejectsPoseChangesButCanBeUnlockedIndependently() {
        val scene = SceneManager()
        val group = scene.addGroup("Rig")!!
        val identity = List(16) { if (it % 5 == 0) 1f else 0f }
        assertTrue(scene.setSkeletonBones(group.id, listOf(
            SkeletonBoneState("Root", 0, null, 0, identity, identity, locked = true)
        )))
        val moved = identity.toMutableList().also { it[12] = 1f }
        assertFalse(scene.updateBonePose(group.id, 0, moved))
        assertTrue(scene.toggleBoneLock(group.id, 0))
        assertTrue(scene.updateBonePose(group.id, 0, moved))
        assertEquals(moved, scene.getObject(group.id)!!.skeletonBones.single().poseLocalMatrix)
    }

    @Test
    fun rejectsSkeletonHierarchyWithCycles() {
        val scene = SceneManager()
        val group = scene.addGroup("Invalid Rig")!!
        val identity = List(16) { if (it % 5 == 0) 1f else 0f }
        assertFalse(scene.setSkeletonBones(group.id, listOf(
            SkeletonBoneState("A", 0, 1, null, identity, identity),
            SkeletonBoneState("B", 1, 0, null, identity, identity)
        )))
    }

    @Test
    fun bonePoseRejectsScaleChanges() {
        val scene = SceneManager()
        val group = scene.addGroup("No Scale Rig")!!
        val identity = List(16) { if (it % 5 == 0) 1f else 0f }
        assertTrue(scene.setSkeletonBones(group.id, listOf(
            SkeletonBoneState("Root", 0, null, 0, identity, identity)
        )))
        val scaled = identity.toMutableList().also { it[0] = 1.25f }
        assertFalse(scene.updateBonePose(group.id, 0, scaled))
    }

}
