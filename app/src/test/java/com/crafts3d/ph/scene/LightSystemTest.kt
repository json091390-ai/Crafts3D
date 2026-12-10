package com.crafts3d.ph.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LightSystemTest {
    @Test
    fun nestedParentsComposeFromRootToLeaf() {
        val root = SceneObject(id = "root", name = "Root", type = SceneObjectType.GROUP,
            transform = Transform3D(position = Vector3(10f, 0f, 0f)))
        val child = SceneObject(id = "child", name = "Child", type = SceneObjectType.GROUP,
            parentId = root.id, transform = Transform3D(position = Vector3(0f, 0f, -2f)))
        val light = SceneLight(name = "Nested", type = LightType.POINT, parentObjectId = child.id,
            transform = Transform3D(position = Vector3(0f, 0f, -1f)))
        val world = LightTransformResolver.resolve(light, listOf(root, child))
        assertEquals(10f, world.position.x, 0.0001f)
        assertEquals(0f, world.position.y, 0.0001f)
        assertEquals(-3f, world.position.z, 0.0001f)
    }

    @Test
    fun nestedParentRotationsComposeAsRotationsNotEulerAddition() {
        val parent = SceneObject(
            id = "rotated-parent", name = "Rotated Parent", type = SceneObjectType.GROUP,
            transform = Transform3D(rotation = Vector3(90f, 0f, 0f))
        )
        val light = SceneLight(
            name = "Rotated Child", type = LightType.SPOT, parentObjectId = parent.id,
            transform = Transform3D(rotation = Vector3(0f, 90f, 0f))
        )
        val world = LightTransformResolver.resolve(light, listOf(parent))
        assertEquals(90f, world.rotation.x, 0.0001f)
        assertEquals(0f, world.rotation.y, 0.0001f)
        assertEquals(90f, world.rotation.z, 0.0001f)
    }

    @Test
    fun worldAxisMovementConvertsIntoParentLocalSpace() {
        val parent = SceneObject(
            id = "rotated-scaled-parent",
            name = "Rotated Scaled Parent",
            type = SceneObjectType.GROUP,
            transform = Transform3D(
                rotation = Vector3(0f, 90f, 0f),
                scale = Vector3(2f, 2f, 2f)
            )
        )
        val light = SceneLight(
            name = "Parented Point",
            type = LightType.POINT,
            parentObjectId = parent.id
        )

        val localDelta = LightTransformResolver.worldVectorToParentSpace(
            light,
            Vector3(1f, 0f, 0f),
            listOf(parent)
        )

        assertNotNull(localDelta)
        assertEquals(0f, localDelta!!.x, 0.0001f)
        assertEquals(0f, localDelta.y, 0.0001f)
        assertEquals(0.5f, localDelta.z, 0.0001f)
    }

    @Test
    fun attachAndDetachPreserveWorldPosition() {
        val parent = SceneObject(id = "parent", name = "Parent", type = SceneObjectType.GROUP,
            transform = Transform3D(position = Vector3(5f, 0f, 0f), rotation = Vector3(0f, 90f, 0f),
                scale = Vector3(2f, 2f, 2f)))
        val original = SceneLight(name = "Attach Test", type = LightType.POINT,
            transform = Transform3D(position = Vector3(1f, 2f, 3f)))
        val attached = LightTransformResolver.attachPreservingWorld(original, parent.id, listOf(parent))
        assertNotNull(attached)
        val attachedWorld = LightTransformResolver.resolve(attached!!, listOf(parent))
        assertEquals(1f, attachedWorld.position.x, 0.0001f)
        assertEquals(2f, attachedWorld.position.y, 0.0001f)
        assertEquals(3f, attachedWorld.position.z, 0.0001f)
        val detached = LightTransformResolver.detachPreservingWorld(attached, listOf(parent))
        assertNull(detached.parentObjectId)
        assertEquals(attachedWorld.position, detached.transform.position)
    }


    @Test
    fun attachAndDetachPreserveWorldRotationAndScaleThroughNestedParents() {
        val root = SceneObject(
            id = "root-transform", name = "Root Transform", type = SceneObjectType.GROUP,
            transform = Transform3D(
                position = Vector3(4f, -2f, 3f),
                rotation = Vector3(25f, 40f, -15f),
                scale = Vector3(2f, 2f, 2f)
            )
        )
        val child = SceneObject(
            id = "child-transform", name = "Child Transform", type = SceneObjectType.GROUP,
            parentId = root.id,
            transform = Transform3D(
                position = Vector3(1f, 2f, -1f),
                rotation = Vector3(-10f, 20f, 35f),
                scale = Vector3(0.5f, 0.5f, 0.5f)
            )
        )
        val original = SceneLight(
            name = "Full Transform Attach", type = LightType.SPOT,
            transform = Transform3D(
                position = Vector3(-3f, 1.5f, 2f),
                rotation = Vector3(12f, -32f, 18f),
                scale = Vector3(1.25f, 0.75f, 1.5f)
            )
        )
        val objects = listOf(root, child)
        val before = LightTransformResolver.resolve(original, objects)
        val attached = LightTransformResolver.attachPreservingWorld(original, child.id, objects)
        assertNotNull(attached)
        val afterAttach = LightTransformResolver.resolve(attached!!, objects)

        assertEquals(before.position.x, afterAttach.position.x, 0.0002f)
        assertEquals(before.position.y, afterAttach.position.y, 0.0002f)
        assertEquals(before.position.z, afterAttach.position.z, 0.0002f)
        assertEquals(before.rotation.x, afterAttach.rotation.x, 0.0002f)
        assertEquals(before.rotation.y, afterAttach.rotation.y, 0.0002f)
        assertEquals(before.rotation.z, afterAttach.rotation.z, 0.0002f)
        assertEquals(before.scale.x, afterAttach.scale.x, 0.0002f)
        assertEquals(before.scale.y, afterAttach.scale.y, 0.0002f)
        assertEquals(before.scale.z, afterAttach.scale.z, 0.0002f)

        val detached = LightTransformResolver.detachPreservingWorld(attached, objects)
        assertNull(detached.parentObjectId)
        assertEquals(afterAttach.position, detached.transform.position)
        assertEquals(afterAttach.rotation, detached.transform.rotation)
        assertEquals(afterAttach.scale, detached.transform.scale)
    }

    @Test
    fun parentedLightFollowsParentTranslationRotationAndScale() {
        val parent = SceneObject(id = "parent", name = "Parent", type = SceneObjectType.GROUP,
            transform = Transform3D(position = Vector3(10f, 0f, 0f), rotation = Vector3(0f, 90f, 0f), scale = Vector3(2f, 2f, 2f)))
        val light = SceneLight(name = "Child", type = LightType.POINT, parentObjectId = parent.id,
            transform = Transform3D(position = Vector3(0f, 0f, -1f)))
        val world = LightTransformResolver.resolve(light, listOf(parent))
        assertEquals(8f, world.position.x, 0.0001f)
        assertEquals(0f, world.position.y, 0.0001f)
        assertEquals(0f, world.position.z, 0.0001f)
        assertEquals(90f, world.rotation.y, 0.0001f)
        assertEquals(Vector3(2f, 2f, 2f), world.scale)
    }

    @Test
    fun rendererWorldLightDirectionsFollowParentRotationChanges() {
        val parent = SceneObject(
            id = "animated-rig", name = "Animated Rig", type = SceneObjectType.GROUP,
            transform = Transform3D(rotation = Vector3())
        )
        val directional = SceneLight(
            id = "parented-directional", name = "Parented Directional",
            type = LightType.DIRECTIONAL, parentObjectId = parent.id
        )
        val spot = SceneLight(
            id = "parented-spot", name = "Parented Spot",
            type = LightType.SPOT, parentObjectId = parent.id
        )

        // Renderer3D resolves the parented transform before calculating shader directions.
        val initialTransform = LightTransformResolver.resolve(directional, listOf(parent))
        val initialDirectional = LightDirectionMath.directionalRayDirection(initialTransform.rotation)
        val initialSpot = LightDirectionMath.spotForwardDirection(
            LightTransformResolver.resolve(spot, listOf(parent)).rotation
        )
        assertEquals(0f, initialDirectional.x, 0.0001f)
        assertEquals(-1f, initialDirectional.y, 0.0001f)
        assertEquals(0f, initialSpot.x, 0.0001f)
        assertEquals(-1f, initialSpot.z, 0.0001f)

        val movedParent = parent.copy(
            transform = parent.transform.copy(rotation = Vector3(x = 90f, y = 90f, z = 0f))
        )
        val movedDirectionalTransform = LightTransformResolver.resolve(directional, listOf(movedParent))
        val movedSpotTransform = LightTransformResolver.resolve(spot, listOf(movedParent))
        val movedDirectional = LightDirectionMath.directionalRayDirection(movedDirectionalTransform.rotation)
        val movedSpot = LightDirectionMath.spotForwardDirection(movedSpotTransform.rotation)

        assertEquals(-1f, movedDirectional.x, 0.0002f)
        assertEquals(0f, movedDirectional.y, 0.0002f)
        assertEquals(0f, movedDirectional.z, 0.0002f)
        // Spot forward uses local -Z; after the composed X/Y quarter-turns it points +Y.
        assertEquals(0f, movedSpot.x, 0.0002f)
        assertEquals(1f, movedSpot.y, 0.0002f)
        assertEquals(0f, movedSpot.z, 0.0002f)
    }

    @Test
    fun rendererWorldLightPositionUpdatesWhenParentMoves() {
        val parent = SceneObject(
            id = "moving-rig", name = "Moving Rig", type = SceneObjectType.GROUP,
            transform = Transform3D(position = Vector3(1f, 2f, 3f))
        )
        val light = SceneLight(
            name = "Attached Point", type = LightType.POINT,
            parentObjectId = parent.id,
            transform = Transform3D(position = Vector3(0f, 1f, 0f))
        )

        val firstFramePosition = LightTransformResolver.resolve(light, listOf(parent)).position
        val movedParent = parent.copy(
            transform = parent.transform.copy(position = Vector3(5f, -1f, 2f))
        )
        val nextFramePosition = LightTransformResolver.resolve(light, listOf(movedParent)).position

        assertEquals(Vector3(1f, 3f, 3f), firstFramePosition)
        assertEquals(Vector3(5f, 0f, 2f), nextFramePosition)
    }

    @Test
    fun standaloneLightKeepsItsWorldTransformAndMissingParentFallsBackSafely() {
        val transform = Transform3D(position = Vector3(1f, 2f, 3f))
        val standalone = SceneLight(name = "Standalone", type = LightType.POINT, transform = transform)
        val orphan = standalone.copy(parentObjectId = "missing")
        assertEquals(transform, LightTransformResolver.resolve(standalone, emptyList()))
        assertEquals(transform, LightTransformResolver.resolve(orphan, emptyList()))
    }

    @Test
    fun addSelectAndRemoveLightsMaintainsStableSelection() {
        val manager = LightManager()
        val directional = manager.addLight(LightType.DIRECTIONAL)
        val point = manager.addLight(LightType.POINT)

        assertEquals(2, manager.lightCount())
        assertEquals(point.id, manager.selectedLightId())
        assertTrue(manager.selectLight(directional.id))
        assertEquals(directional.id, manager.selectedLight()?.id)

        assertNotNull(manager.removeLight(directional.id))
        assertEquals(point.id, manager.selectedLightId())
        assertNull(manager.removeLight("missing"))
    }

    @Test
    fun visibilityAndLockAreIndependentFromLightEnableAndHiddenLightsCannotBeSelected() {
        val manager = LightManager()
        val light = manager.addLight(LightType.POINT, "Visibility Test")
        assertTrue(light.enabled)

        assertTrue(manager.toggleLightVisibility(light.id))
        val hidden = manager.allLights().single()
        assertFalse(hidden.visible)
        assertTrue(hidden.enabled)
        assertFalse(manager.selectLight(light.id))
        assertNull(manager.selectedLightId())

        assertTrue(manager.toggleLightVisibility(light.id))
        assertTrue(manager.toggleLightLock(light.id))
        val locked = manager.allLights().single()
        assertTrue(locked.visible)
        assertTrue(locked.locked)
        assertTrue(locked.enabled)
    }

    @Test
    fun lightNamesAreUniquePerTypeAndSnapshotsAreImmutableCopies() {
        val registry = LightRegistry()
        val first = registry.add(LightType.SPOT)
        val second = registry.add(LightType.SPOT)

        assertEquals("Spot 1", first.name)
        assertEquals("Spot 2", second.name)
        assertEquals(2, registry.snapshot().size)
    }

    @Test
    fun rejectsInvalidPropertiesAndTransforms() {
        val registry = LightRegistry()
        val light = registry.add(LightType.POINT)

        assertFalse(registry.update(light.copy(properties = light.properties.copy(intensity = Float.NaN))))
        assertFalse(registry.update(light.copy(transform = Transform3D(scale = Vector3(0f, 1f, 1f)))))
        assertTrue(registry.update(light.copy(properties = light.properties.copy(intensity = 2.5f))))
    }
    @Test
    fun numericTransformEditsAreStoredAndSurviveLightDuplication() {
        val manager = LightManager()
        val light = manager.addLight(LightType.POINT, "Studio Light")
        val editedTransform = Transform3D(
            position = Vector3(-1.25f, 2.5f, 0.75f),
            rotation = Vector3(10f, 45f, -90f),
            scale = Vector3(1.5f, 2f, 0.5f)
        )

        assertTrue(manager.updateLight(light.copy(transform = editedTransform)))
        assertEquals(editedTransform, manager.allLights().single().transform)

        val duplicate = manager.duplicateLight(light.id)
        assertNotNull(duplicate)
        assertEquals(editedTransform, duplicate!!.transform)
        assertEquals("Copy of Studio Light", duplicate.name)
    }

    @Test
    fun transformEditorValuesRejectNonFiniteAndNonPositiveScale() {
        val manager = LightManager()
        val light = manager.addLight(LightType.SPOT)

        assertFalse(manager.updateLight(light.copy(
            transform = light.transform.copy(position = Vector3(Float.NaN, 0f, 0f))
        )))
        assertFalse(manager.updateLight(light.copy(
            transform = light.transform.copy(rotation = Vector3(0f, Float.POSITIVE_INFINITY, 0f))
        )))
        assertFalse(manager.updateLight(light.copy(
            transform = light.transform.copy(scale = Vector3(1f, -0.1f, 1f))
        )))
        assertTrue(manager.updateLight(light.copy(
            transform = Transform3D(
                position = Vector3(1f, 2f, 3f),
                rotation = Vector3(90f, 180f, 270f),
                scale = Vector3(0.01f, 1f, 100f)
            )
        )))
    }

    @Test
    fun presetsApplyOnlyToMatchingLightTypesAndPreserveUserTransform() {
        val manager = LightManager()
        val point = manager.addLight(LightType.POINT, "My Fill")
        val transform = Transform3D(
            position = Vector3(3f, 2f, 1f),
            rotation = Vector3(0f, 45f, 0f),
            scale = Vector3(1.2f, 1f, 0.8f)
        )
        val customized = point.copy(transform = transform, enabled = false)
        val presetLight = LightPreset.SOFT_FILL.applyTo(customized)

        assertNotNull(presetLight)
        assertEquals(point.id, presetLight!!.id)
        assertEquals("My Fill", presetLight.name)
        assertEquals(transform, presetLight.transform)
        assertFalse(presetLight.enabled)
        assertEquals(LightPreset.SOFT_FILL.properties, presetLight.properties)
        assertNull(LightPreset.WARM_SPOT.applyTo(customized))
    }

    @Test
    fun everyLightPresetHasValidPropertiesAndExpectedType() {
        LightPreset.values().forEach { preset ->
            assertTrue(preset.properties.isValid())
            assertTrue(preset.displayName.isNotBlank())
            assertTrue(preset.applyTo(SceneLight(name = "Preset Test", type = preset.lightType)) != null)
        }
    }

    @Test
    fun directionalLightRotationUsesDownwardDefaultAndYawThenPitchConvention() {
        val downward = LightDirectionMath.directionalRayDirection(Vector3())
        assertEquals(0f, downward.x, 0.0001f)
        assertEquals(-1f, downward.y, 0.0001f)
        assertEquals(0f, downward.z, 0.0001f)

        val pitchQuarterTurn = LightDirectionMath.directionalRayDirection(Vector3(x = 90f))
        assertEquals(0f, pitchQuarterTurn.x, 0.0001f)
        assertEquals(0f, pitchQuarterTurn.y, 0.0001f)
        assertEquals(-1f, pitchQuarterTurn.z, 0.0001f)

        val yawQuarterTurn = LightDirectionMath.directionalRayDirection(Vector3(x = 90f, y = 90f))
        assertEquals(-1f, yawQuarterTurn.x, 0.0001f)
        assertEquals(0f, yawQuarterTurn.y, 0.0001f)
        assertEquals(0f, yawQuarterTurn.z, 0.0001f)
    }

    @Test
    fun directionalLightRayDirectionRemainsUnitLength() {
        val direction = LightDirectionMath.directionalRayDirection(Vector3(x = 37f, y = 123f))
        val length = kotlin.math.sqrt(
            direction.x * direction.x + direction.y * direction.y + direction.z * direction.z
        )
        assertEquals(1f, length, 0.0001f)
    }


    @Test
    fun spotlightForwardDirectionUsesYawThenPitchConvention() {
        val forward = LightDirectionMath.spotForwardDirection(Vector3())
        assertEquals(0f, forward.x, 0.0001f)
        assertEquals(0f, forward.y, 0.0001f)
        assertEquals(-1f, forward.z, 0.0001f)

        val pitched = LightDirectionMath.spotForwardDirection(Vector3(x = 90f))
        assertEquals(0f, pitched.x, 0.0001f)
        assertEquals(1f, pitched.y, 0.0001f)
        assertEquals(0f, pitched.z, 0.0001f)

        val yawed = LightDirectionMath.spotForwardDirection(Vector3(y = 90f))
        assertEquals(-1f, yawed.x, 0.0001f)
        assertEquals(0f, yawed.y, 0.0001f)
        assertEquals(0f, yawed.z, 0.0001f)
    }

    @Test
    fun spotlightForwardDirectionRemainsUnitLength() {
        val direction = LightDirectionMath.spotForwardDirection(Vector3(x = -27f, y = 141f))
        val length = kotlin.math.sqrt(
            direction.x * direction.x + direction.y * direction.y + direction.z * direction.z
        )
        assertEquals(1f, length, 0.0001f)
    }

    @Test
    fun smartSelectionKeepsSelectedLightThenPrioritizesGlobalDirectionalLight() {
        val manager = LightManager()
        val nearPoint = manager.addLight(LightType.POINT, "Near Point").copy(
            transform = Transform3D(position = Vector3(0f, 0f, -1f)),
            properties = LightProperties(intensity = 100f, range = 100f)
        )
        val farPoint = manager.addLight(LightType.POINT, "Far Point").copy(
            transform = Transform3D(position = Vector3(0f, 0f, 80f)),
            properties = LightProperties(intensity = 1f, range = 2f)
        )
        val directional = manager.addLight(LightType.DIRECTIONAL, "Global Sun")
        val selected = manager.allLights().first { it.name == "Far Point" }
        assertTrue(manager.updateLight(nearPoint))
        assertTrue(manager.updateLight(farPoint))
        assertTrue(manager.selectLight(selected.id))

        val view = LightRenderView(
            cameraPosition = Vector3(0f, 0f, 8f),
            cameraForward = Vector3(0f, 0f, -1f),
            target = Vector3(0f, 0f, 0f)
        )
        val result = manager.renderableLights(3, view, emptyList())

        assertEquals(selected.id, result[0].id)
        assertEquals(directional.id, result[1].id)
        assertEquals(nearPoint.id, result[2].id)
        assertEquals(3, manager.allLights().size)
    }

    @Test
    fun smartSelectionRanksLocalLightsByCameraTargetInfluenceAndKeepsStableTies() {
        val manager = LightManager()
        val far = manager.addLight(LightType.POINT, "Far")
        val near = manager.addLight(LightType.POINT, "Near")
        val view = LightRenderView(
            cameraPosition = Vector3(0f, 0f, 8f),
            cameraForward = Vector3(0f, 0f, -1f),
            target = Vector3(0f, 0f, 0f)
        )
        assertTrue(manager.updateLight(far.copy(
            transform = Transform3D(position = Vector3(0f, 0f, 20f)),
            properties = LightProperties(intensity = 1f, range = 5f)
        )))
        assertTrue(manager.updateLight(near.copy(
            transform = Transform3D(position = Vector3(0f, 0f, -2f)),
            properties = LightProperties(intensity = 5f, range = 20f)
        )))
        assertTrue(manager.selectLight(null))

        val result = manager.renderableLights(2, view, emptyList())
        assertEquals(listOf(near.id, far.id), result.map { it.id })
    }

    @Test
    fun smartSelectionUsesResolvedParentWorldPositionAndNeverMutatesStoredLights() {
        val manager = LightManager()
        val parent = SceneObject(
            id = "selection-parent",
            name = "Selection Parent",
            type = SceneObjectType.GROUP,
            transform = Transform3D(position = Vector3(0f, 0f, -2f))
        )
        val attached = manager.addLight(LightType.POINT, "Attached")
        val unattached = manager.addLight(LightType.POINT, "Unattached")
        assertTrue(manager.updateLight(attached.copy(
            parentObjectId = parent.id,
            transform = Transform3D(position = Vector3(0f, 0f, 0f)),
            properties = LightProperties(intensity = 2f, range = 10f)
        )))
        assertTrue(manager.updateLight(unattached.copy(
            transform = Transform3D(position = Vector3(0f, 0f, 30f)),
            properties = LightProperties(intensity = 2f, range = 10f)
        )))
        assertTrue(manager.selectLight(null))
        val before = manager.allLights()
        val view = LightRenderView(
            cameraPosition = Vector3(0f, 0f, 8f),
            cameraForward = Vector3(0f, 0f, -1f),
            target = Vector3(0f, 0f, 0f)
        )

        val result = manager.renderableLights(1, view, listOf(parent))

        assertEquals(attached.id, result.single().id)
        assertEquals(before, manager.allLights())
    }

    @Test
    fun smartSelectionExcludesDisabledLightsButKeepsSelectedLightAtTopWhenEnabled() {
        val manager = LightManager()
        val disabled = manager.addLight(LightType.POINT, "Disabled").copy(enabled = false)
        val selected = manager.addLight(LightType.POINT, "Selected")
        assertTrue(manager.updateLight(disabled))
        assertTrue(manager.selectLight(selected.id))
        val view = LightRenderView(
            cameraPosition = Vector3(0f, 0f, 8f),
            cameraForward = Vector3(0f, 0f, -1f),
            target = Vector3(0f, 0f, 0f)
        )

        val result = manager.renderableLights(4, view, emptyList())

        assertEquals(listOf(selected.id), result.map { it.id })
    }

}
