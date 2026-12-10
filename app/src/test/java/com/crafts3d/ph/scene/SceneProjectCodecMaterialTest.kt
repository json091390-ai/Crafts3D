package com.crafts3d.ph.scene

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneProjectCodecMaterialTest {
    @Test
    fun roundTripsPbrMaterialSlotsAndFaceAssignments() {
        val identity = ProjectIdentity.create("MTS Project")
        val material = PbrMaterial(
            name = "Brushed Metal",
            baseColor = 0xFF9CA7B2.toInt(),
            metallic = 0.85f,
            roughness = 0.24f,
            normalStrength = 0.8f,
            ambientOcclusionStrength = 0.7f,
            heightScale = 0.02f,
            emissionColor = 0xFF112233.toInt(),
            emissionStrength = 0.15f,
            opacity = 0.92f,
            alphaMode = MaterialAlphaMode.BLEND,
            mappingMode = MaterialMappingMode.UV,
            uvScaleU = 2f,
            uvScaleV = 3f,
            uvOffsetU = 0.25f,
            uvOffsetV = -0.1f,
            uvRotationDegrees = 15f,
            textures = mapOf(MaterialTextureChannel.BASE_COLOR to "textures/metal_base.png")
        )
        val topology = MeshTopology(
            vertices = listOf(Vector3(0f,0f,0f), Vector3(1f,0f,0f), Vector3(0f,1f,0f)),
            edges = listOf(MeshEdge(0,1), MeshEdge(1,2), MeshEdge(2,0)),
            faces = listOf(MeshFace(listOf(0,1,2)))
        )
        val shape = SceneObject(
            name = "Triangle",
            type = SceneObjectType.SHAPE,
            projectId = identity.id,
            meshPositions = listOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f),
            meshTopology = topology,
            materialSlots = listOf(material.id),
            activeMaterialSlotIndex = 0,
            faceMaterialAssignments = mapOf(0 to 0)
        )

        val encoded = SceneProjectCodec.encode(identity, listOf(shape), materials = listOf(material))
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(listOf(material), decoded!!.materials)
        assertEquals(listOf(material.id), decoded.objects.single().materialSlots)
        assertEquals(mapOf(0 to 0), decoded.objects.single().faceMaterialAssignments)
        assertEquals(SceneProjectCodec.CURRENT_SCHEMA_VERSION, JSONObject(encoded).getInt("schemaVersion"))
    }

    @Test
    fun oldProjectWithoutMaterialFieldsLoadsWithEmptyDefaults() {
        val identity = ProjectIdentity.create("Legacy MTS Project")
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(shape)))
        root.put("schemaVersion", 10)
        root.remove("materials")
        val item = root.getJSONArray("objects").getJSONObject(0)
        item.remove("materialSlots")
        item.remove("activeMaterialSlotIndex")
        item.remove("faceMaterialAssignments")

        val decoded = SceneProjectCodec.decode(root.toString())

        assertNotNull(decoded)
        assertTrue(decoded!!.materials.isEmpty())
        assertTrue(decoded.objects.single().materialSlots.isEmpty())
        assertTrue(decoded.objects.single().faceMaterialAssignments.isEmpty())
    }
}
