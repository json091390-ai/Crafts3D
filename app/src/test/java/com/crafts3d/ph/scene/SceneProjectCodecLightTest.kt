package com.crafts3d.ph.scene

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneProjectCodecLightTest {
    @Test
    fun roundTripsLightTypesTransformsPropertiesAndSelection() {
        val identity = ProjectIdentity.create("Lighting Project")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val manager = LightManager()
        val directional = manager.addLight(LightType.DIRECTIONAL, "Key Light")
        val point = manager.addLight(LightType.POINT, "Fill Light")
        val spot = manager.addLight(LightType.SPOT, "Rim Light")
        assertTrue(manager.updateLight(directional.copy(
            transform = Transform3D(
                position = Vector3(1f, 2f, 3f),
                rotation = Vector3(15f, 25f, 35f),
                scale = Vector3(1.5f, 2f, 0.75f)
            ),
            properties = LightProperties(
                color = 0xFFCC8844.toInt(),
                intensity = 2.5f,
                range = 24f,
                innerConeDegrees = 12f,
                outerConeDegrees = 31f
            )
        )))
        manager.selectLight(point.id)

        val encoded = SceneProjectCodec.encode(
            identity = identity,
            objects = listOf(cube),
            lights = manager.allLights(),
            selectedLightId = manager.selectedLightId()
        )
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(manager.allLights(), decoded!!.lights)
        assertEquals(Vector3(1.5f, 2f, 0.75f), decoded.lights.first { it.id == directional.id }.transform.scale)
        assertEquals(point.id, decoded.selectedLightId)
        assertEquals(SceneProjectCodec.CURRENT_SCHEMA_VERSION, JSONObject(encoded).getInt("schemaVersion"))
        assertEquals(setOf(LightType.DIRECTIONAL, LightType.POINT, LightType.SPOT), decoded.lights.map { it.type }.toSet())
    }

    @Test
    fun lightVisibilityAndLockStateRoundTripAndLegacyFieldsDefaultSafely() {
        val identity = ProjectIdentity.create("Light Editor State")
        val hiddenLocked = SceneLight(
            name = "Hidden Locked Point",
            type = LightType.POINT,
            enabled = true,
            visible = false,
            locked = true
        )
        val encoded = SceneProjectCodec.encode(identity, emptyList(), lights = listOf(hiddenLocked))
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(hiddenLocked, decoded!!.lights.single())

        val legacy = JSONObject(encoded)
        legacy.getJSONArray("lights").getJSONObject(0).remove("visible")
        legacy.getJSONArray("lights").getJSONObject(0).remove("locked")
        val restoredLegacy = SceneProjectCodec.decode(legacy.toString())
        assertNotNull(restoredLegacy)
        assertTrue(restoredLegacy!!.lights.single().visible)
        assertTrue(!restoredLegacy.lights.single().locked)
    }

    @Test
    fun parentObjectIdSurvivesSaveAndLoad() {
        val identity = ProjectIdentity.create("Parented Light")
        val parent = SceneObject(id = "parent", name = "Rig", type = SceneObjectType.GROUP, projectId = identity.id)
        val manager = LightManager()
        val light = manager.addLight(LightType.SPOT, "Attached")
        assertTrue(manager.updateLight(light.copy(parentObjectId = parent.id)))
        val encoded = SceneProjectCodec.encode(identity, listOf(parent), lights = manager.allLights())
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(parent.id, decoded!!.lights.single().parentObjectId)
    }

    @Test
    fun nestedLightParentRelationshipAndResolvedWorldTransformSurviveSaveLoad() {
        val identity = ProjectIdentity.create("Nested Light Persistence")
        val root = SceneObject(
            id = "root-rig", name = "Root Rig", type = SceneObjectType.GROUP,
            projectId = identity.id,
            transform = Transform3D(
                position = Vector3(3f, 1f, -2f),
                rotation = Vector3(0f, 35f, 0f),
                scale = Vector3(2f, 2f, 2f)
            )
        )
        val child = SceneObject(
            id = "child-rig", name = "Child Rig", type = SceneObjectType.GROUP,
            parentId = root.id, projectId = identity.id,
            transform = Transform3D(
                position = Vector3(0f, 0f, -1f),
                rotation = Vector3(20f, 0f, 0f),
                scale = Vector3(0.5f, 0.5f, 0.5f)
            )
        )
        val light = SceneLight(
            id = "nested-spot", name = "Nested Spot", type = LightType.SPOT,
            parentObjectId = child.id,
            transform = Transform3D(
                position = Vector3(0.25f, 1f, -0.5f),
                rotation = Vector3(5f, 15f, 25f)
            )
        )
        val objects = listOf(root, child)
        val before = LightTransformResolver.resolve(light, objects)

        val encoded = SceneProjectCodec.encode(
            identity = identity,
            objects = objects,
            lights = listOf(light)
        )
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(child.id, decoded!!.lights.single().parentObjectId)
        val after = LightTransformResolver.resolve(decoded.lights.single(), decoded.objects)
        assertEquals(before.position.x, after.position.x, 0.0002f)
        assertEquals(before.position.y, after.position.y, 0.0002f)
        assertEquals(before.position.z, after.position.z, 0.0002f)
        assertEquals(before.rotation.x, after.rotation.x, 0.0002f)
        assertEquals(before.rotation.y, after.rotation.y, 0.0002f)
        assertEquals(before.rotation.z, after.rotation.z, 0.0002f)
        assertEquals(before.scale, after.scale)
    }

    @Test
    fun rejectsLightWithUnknownParentObject() {
        val identity = ProjectIdentity.create("Invalid Parent")
        val light = SceneLight(name = "Attached", type = LightType.POINT, parentObjectId = "missing")
        val encoded = SceneProjectCodec.encode(identity, emptyList(), lights = listOf(light))
        assertNull(SceneProjectCodec.decode(encoded))
    }

    @Test
    fun oldProjectsWithoutLightSectionLoadWithEmptyLightRegistry() {
        val identity = ProjectIdentity.create("Legacy Project")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val root = JSONObject(SceneProjectCodec.encode(identity, listOf(cube)))
        root.put("schemaVersion", 9)
        root.remove("lights")
        root.remove("selectedLightId")

        val decoded = SceneProjectCodec.decode(root.toString())

        assertNotNull(decoded)
        assertTrue(decoded!!.lights.isEmpty())
        assertNull(decoded.selectedLightId)
    }

    @Test
    fun rejectsUnknownSelectedLightAndInvalidLightProperties() {
        val identity = ProjectIdentity.create("Invalid Light Project")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val light = SceneLight(name = "Point 1", type = LightType.POINT)
        val encoded = SceneProjectCodec.encode(identity, listOf(cube), lights = listOf(light))
        val badSelection = JSONObject(encoded).put("selectedLightId", "missing")
        assertNull(SceneProjectCodec.decode(badSelection.toString()))

        val badProperties = JSONObject(encoded)
        badProperties.getJSONArray("lights").getJSONObject(0)
            .getJSONObject("properties").put("intensity", -1.0)
        assertNull(SceneProjectCodec.decode(badProperties.toString()))
    }

    @Test
    fun registryRestoreIsAtomicAndRestoresSelection() {
        val manager = LightManager()
        val existing = manager.addLight(LightType.DIRECTIONAL)
        val restored = listOf(
            SceneLight(id = "point-id", name = "Point 1", type = LightType.POINT),
            SceneLight(id = "spot-id", name = "Spot 1", type = LightType.SPOT)
        )

        assertTrue(manager.restoreLights(restored, "spot-id"))
        assertEquals(restored, manager.allLights())
        assertEquals("spot-id", manager.selectedLightId())

        assertTrue(!manager.restoreLights(listOf(restored.first(), restored.first()), "point-id"))
        assertEquals(restored, manager.allLights())
        assertEquals("spot-id", manager.selectedLightId())
        assertTrue(existing.id != manager.selectedLightId())
    }

    @Test
    fun presetAppliedLightPropertiesSurviveProjectSaveAndReload() {
        val identity = ProjectIdentity.create("Preset Persistence Project")
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id)
        val manager = LightManager()
        val directional = manager.addLight(LightType.DIRECTIONAL, "Studio")
        val point = manager.addLight(LightType.POINT, "Fill")
        val spot = manager.addLight(LightType.SPOT, "Accent")

        listOf(directional, point, spot).forEach { light ->
            val preset = LightPreset.values().first { it.lightType == light.type }
            val updated = preset.applyTo(light)
            assertNotNull(updated)
            assertTrue(manager.updateLight(updated!!))
        }
        manager.selectLight(spot.id)

        val encoded = SceneProjectCodec.encode(
            identity = identity,
            objects = listOf(cube),
            lights = manager.allLights(),
            selectedLightId = manager.selectedLightId()
        )
        val decoded = SceneProjectCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(manager.allLights(), decoded!!.lights)
        assertEquals(spot.id, decoded.selectedLightId)
        decoded.lights.forEach { savedLight ->
            val appliedPreset = LightPreset.values().first { it.lightType == savedLight.type }
            assertEquals(appliedPreset.properties, savedLight.properties)
        }
    }
    @Test
    fun rendererSnapshotPrioritizesSelectedLightAndPreservesRemainingOrder() {
        val manager = LightManager()
        val lights = (1..5).map { manager.addLight(LightType.POINT, "Point $it") }
        manager.selectLight(lights.last().id)

        val rendered = manager.renderableLights(4)

        assertEquals(
            listOf(lights.last().id, lights[0].id, lights[1].id, lights[2].id),
            rendered.map { it.id }
        )
    }

    @Test
    fun rendererSnapshotFallsBackToFirstEnabledLightsWhenSelectionIsDisabled() {
        val manager = LightManager()
        val lights = (1..5).map { manager.addLight(LightType.POINT, "Point $it") }
        assertTrue(manager.updateLight(lights.last().copy(enabled = false)))
        manager.selectLight(lights.last().id)

        val rendered = manager.renderableLights(4)

        assertEquals(lights.take(4).map { it.id }, rendered.map { it.id })
    }

    @Test
    fun advancedShadowSettingsRoundTripAndLegacyProjectsReceiveSafeDefaults() {
        val identity = ProjectIdentity.create("Shadow Controls")
        val manager = LightManager()
        val spot = manager.addLight(LightType.SPOT, "Shadow Spot")
        val configured = spot.copy(properties = spot.properties.copy(
            castShadows = false,
            shadowSoftness = 3.5f,
            shadowBias = 0.0045f,
            shadowQuality = ShadowQuality.HIGH
        ))
        assertTrue(manager.updateLight(configured))
        val encoded = SceneProjectCodec.encode(
            identity = identity,
            objects = emptyList(),
            lights = manager.allLights()
        )
        val decoded = SceneProjectCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(configured.properties, decoded!!.lights.single().properties)

        val legacy = JSONObject(encoded)
        val properties = legacy.getJSONArray("lights").getJSONObject(0).getJSONObject("properties")
        properties.remove("castShadows")
        properties.remove("shadowSoftness")
        properties.remove("shadowBias")
        properties.remove("shadowQuality")
        val restoredLegacy = SceneProjectCodec.decode(legacy.toString())
        assertNotNull(restoredLegacy)
        val defaults = restoredLegacy!!.lights.single().properties
        assertTrue(defaults.castShadows)
        assertEquals(1f, defaults.shadowSoftness, 0f)
        assertEquals(0.001f, defaults.shadowBias, 0f)
        assertEquals(ShadowQuality.MEDIUM, defaults.shadowQuality)
    }

    @Test
    fun rejectsOutOfRangeShadowSettings() {
        val manager = LightManager()
        val light = manager.addLight(LightType.DIRECTIONAL)
        assertTrue(!manager.updateLight(light.copy(
            properties = light.properties.copy(shadowSoftness = 5f)
        )))
        assertTrue(!manager.updateLight(light.copy(
            properties = light.properties.copy(shadowBias = Float.NaN)
        )))
    }

}
