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
            }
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

}
