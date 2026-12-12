package com.crafts3d.ph.scene.tree

import com.crafts3d.ph.scene.LightManager
import com.crafts3d.ph.scene.LightType
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTreeManagerLightTest {
    @Test
    fun lightsAppearInSceneTreeAndUseTheCanonicalLightManager() {
        val scene = SceneManager()
        val lights = LightManager()
        val tree = SceneTreeManager(scene, lights)
        val point = lights.addLight(LightType.POINT, "Point Test")
        val spot = lights.addLight(LightType.SPOT, "Spot Test")

        val rows = tree.items()
        assertEquals("POINT LIGHT", rows.first { it.id == point.id }.typeLabel)
        assertEquals("SPOT LIGHT", rows.first { it.id == spot.id }.typeLabel)
        assertTrue(rows.first { it.id == point.id }.isLight)
        assertTrue(rows.first { it.id == spot.id }.isLight)
    }

    @Test
    fun lightVisibilityAndLockActionsStayIndependentFromLightEnable() {
        val scene = SceneManager()
        val lights = LightManager()
        val tree = SceneTreeManager(scene, lights)
        val point = lights.addLight(LightType.POINT, "Point Test")

        assertTrue(tree.toggleVisibility(point.id))
        val hiddenRow = tree.items().first { it.id == point.id }
        assertFalse(hiddenRow.visible)
        assertTrue(lights.allLights().first { it.id == point.id }.enabled)

        assertTrue(tree.toggleVisibility(point.id))
        assertTrue(tree.toggleLock(point.id))
        val lockedRow = tree.items().first { it.id == point.id }
        assertTrue(lockedRow.locked)
        assertTrue(lights.allLights().first { it.id == point.id }.enabled)
    }

    @Test
    fun selectingLightsAndObjectsKeepsOnlyOneSelectionOwner() {
        val scene = SceneManager()
        val lights = LightManager()
        val tree = SceneTreeManager(scene, lights)
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        val point = lights.addLight(LightType.POINT, "Point Test")

        assertTrue(scene.selectObject(shape.id))
        assertTrue(tree.select(point.id))
        assertNull(scene.selectedObjectId())
        assertEquals(point.id, lights.selectedLightId())

        assertTrue(tree.select(shape.id))
        assertEquals(shape.id, scene.selectedObjectId())
        assertNull(lights.selectedLightId())
    }

    @Test
    fun lightRenameDuplicateResetAndDeleteActionsAreRoutedToLightManager() {
        val scene = SceneManager()
        val lights = LightManager()
        val tree = SceneTreeManager(scene, lights)
        val point = lights.addLight(LightType.POINT, "Point Test")

        assertTrue(tree.rename(point.id, "Renamed Point"))
        val duplicate = tree.duplicateLight(point.id)
        assertNotNull(duplicate)
        assertTrue(tree.resetLight(duplicate!!.id) != null)
        assertTrue(tree.delete(duplicate.id))
        assertNull(lights.allLights().firstOrNull { it.id == duplicate.id })
    }

    @Test
    fun lightAddUpdateAndDeleteParticipateInUndoRedoHistory() {
        val scene = SceneManager()
        val lights = LightManager()
        scene.setLightHistoryManager(lights)

        val point = lights.addLight(LightType.POINT, "History Point")
        assertEquals(1, lights.lightCount())
        assertEquals(point.id, lights.selectedLightId())

        assertTrue(scene.undo())
        assertEquals(0, lights.lightCount())
        assertTrue(scene.redo())
        assertEquals(point.id, lights.selectedLightId())

        val edited = point.copy(properties = point.properties.copy(intensity = 7f))
        assertTrue(lights.updateLight(edited))
        assertEquals(7f, lights.allLights().single().properties.intensity, 0f)
        assertTrue(scene.undo())
        assertEquals(1f, lights.allLights().single().properties.intensity, 0f)
        assertTrue(scene.redo())
        assertEquals(7f, lights.allLights().single().properties.intensity, 0f)

        assertNotNull(lights.removeLight(point.id))
        assertEquals(0, lights.lightCount())
        assertTrue(scene.undo())
        assertEquals(point.id, lights.allLights().single().id)
    }

    @Test
    fun geometryAndLightActionsShareOneOrderedHistory() {
        val scene = SceneManager()
        val lights = LightManager()
        scene.setLightHistoryManager(lights)
        val cube = SceneObject(name = "History Cube", type = SceneObjectType.SHAPE)

        assertTrue(scene.performHistoryAction { scene.addObject(cube) })
        val light = lights.addLight(LightType.SPOT, "History Spot")
        assertNotNull(light)
        assertEquals(1, scene.allObjects().count { it.id == cube.id })
        assertEquals(1, lights.lightCount())

        assertTrue(scene.undo())
        assertEquals(0, lights.lightCount())
        assertEquals(1, scene.allObjects().count { it.id == cube.id })
        assertTrue(scene.undo())
        assertNull(scene.getObject(cube.id))

        assertTrue(scene.redo())
        assertNotNull(scene.getObject(cube.id))
        assertTrue(scene.redo())
        assertEquals(light.id, lights.allLights().single().id)
    }
}
