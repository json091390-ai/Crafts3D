package com.crafts3d.ph.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneManagerMaterialTest {
    @Test
    fun materialSlotsAndPbrEditsRemainIndependentPerObject() {
        val manager = SceneManager()
        val first = SceneObject(name = "Shape A", type = SceneObjectType.SHAPE)
        val second = SceneObject(name = "Object B", type = SceneObjectType.OBJECT)
        assertTrue(manager.addObject(first))
        assertTrue(manager.addObject(second))
        val material = PbrMaterial(name = "Matte")
        assertTrue(manager.addMaterial(material))
        assertTrue(manager.addMaterialSlot(first.id, material.id))
        assertFalse(manager.removeMaterial(material.id))

        val edited = material.copy(baseColor = 0xFFCC4422.toInt(), metallic = 0.4f, roughness = 0.3f)
        assertTrue(manager.updateMaterial(edited))
        assertEquals(edited, manager.getMaterial(material.id))
        assertEquals(listOf(material.id), manager.getObject(first.id)!!.materialSlots)
        assertTrue(manager.getObject(second.id)!!.materialSlots.isEmpty())
    }

    @Test
    fun duplicateAndRemoveSlotKeepAssignmentsConsistent() {
        val manager = SceneManager()
        val materialA = PbrMaterial(name = "A")
        val materialB = PbrMaterial(name = "B")
        assertTrue(manager.addMaterial(materialA))
        assertTrue(manager.addMaterial(materialB))
        val shape = SceneObject(name = "Mesh", type = SceneObjectType.SHAPE)
        assertTrue(manager.addObject(shape))
        assertTrue(manager.addMaterialSlot(shape.id, materialA.id))
        assertTrue(manager.addMaterialSlot(shape.id, materialB.id))
        assertTrue(manager.setActiveMaterialSlot(shape.id, 1))
        assertTrue(manager.removeMaterialSlot(shape.id, 0))
        val updated = manager.getObject(shape.id)!!
        assertEquals(listOf(materialB.id), updated.materialSlots)
        assertEquals(0, updated.activeMaterialSlotIndex)
        assertNotNull(manager.duplicateMaterial(materialB.id))
    }
}
