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
    @Test
    fun faceAssignmentsFollowSlotReorderingAndProjectRestore() {
        val manager = SceneManager()
        val materialA = PbrMaterial(name = "Face A")
        val materialB = PbrMaterial(name = "Face B")
        assertTrue(manager.addMaterial(materialA))
        assertTrue(manager.addMaterial(materialB))
        val topology = MeshTopology(
            vertices = listOf(Vector3(0f,0f,0f), Vector3(1f,0f,0f), Vector3(0f,1f,0f)),
            edges = listOf(MeshEdge(0,1), MeshEdge(1,2), MeshEdge(2,0)),
            faces = listOf(MeshFace(listOf(0,1,2)))
        )
        val mesh = SceneObject(
            name = "Editable Mesh",
            type = SceneObjectType.OBJECT,
            meshTopology = topology,
            meshPositions = listOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f)
        )
        assertTrue(manager.addObject(mesh))
        assertTrue(manager.addMaterialSlot(mesh.id, materialA.id))
        assertTrue(manager.addMaterialSlot(mesh.id, materialB.id))
        assertTrue(manager.assignMaterialToFaces(mesh.id, setOf(0), 1))
        assertTrue(manager.moveMaterialSlot(mesh.id, 1, 0))
        assertEquals(0, manager.getObject(mesh.id)!!.faceMaterialAssignments[0])
        assertTrue(manager.replaceScene(
            manager.projectIdentity(),
            manager.allObjects(),
            manager.activeCameraId(),
            manager.allMaterials()
        ))
        assertEquals(listOf(materialB.id, materialA.id), manager.getObject(mesh.id)!!.materialSlots)
        assertEquals(materialA.id, manager.allMaterials().first { it.id == materialA.id }.id)
    }

    @Test
    fun activeMaterialBaseColorUpdatesOnlyObjectsUsingThatActiveSlot() {
        val manager = SceneManager()
        val red = PbrMaterial(name = "Red", baseColor = 0xFFFF0000.toInt())
        val blue = PbrMaterial(name = "Blue", baseColor = 0xFF0000FF.toInt())
        assertTrue(manager.addMaterial(red))
        assertTrue(manager.addMaterial(blue))
        val first = SceneObject(name = "First", type = SceneObjectType.SHAPE)
        val second = SceneObject(name = "Second", type = SceneObjectType.OBJECT)
        assertTrue(manager.addObject(first))
        assertTrue(manager.addObject(second))
        assertTrue(manager.addMaterialSlot(first.id, red.id))
        assertTrue(manager.addMaterialSlot(second.id, blue.id))
        assertTrue(manager.applyActiveMaterialToObject(first.id))
        assertTrue(manager.applyActiveMaterialToObject(second.id))
        assertEquals(red.baseColor, manager.getObject(first.id)!!.materialColor)
        assertEquals(blue.baseColor, manager.getObject(second.id)!!.materialColor)

        val edited = red.copy(baseColor = 0xFF22CC44.toInt())
        assertTrue(manager.updateMaterial(edited))
        assertEquals(1, manager.refreshMaterialColorForMaterial(red.id))
        assertEquals(edited.baseColor, manager.getObject(first.id)!!.materialColor)
        assertEquals(blue.baseColor, manager.getObject(second.id)!!.materialColor)
    }

    @Test
    fun changingFaceTopologyClearsAssignmentsInsteadOfPaintingWrongFace() {
        val manager = SceneManager()
        val material = PbrMaterial(name = "Face Material")
        assertTrue(manager.addMaterial(material))
        val firstTopology = MeshTopology(
            vertices = listOf(Vector3(0f,0f,0f), Vector3(1f,0f,0f), Vector3(0f,1f,0f)),
            edges = listOf(MeshEdge(0,1), MeshEdge(1,2), MeshEdge(2,0)),
            faces = listOf(MeshFace(listOf(0,1,2)))
        )
        val mesh = SceneObject(
            name = "Editable Shape", type = SceneObjectType.SHAPE,
            meshPositions = listOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f),
            meshTopology = firstTopology
        )
        assertTrue(manager.addObject(mesh))
        assertTrue(manager.addMaterialSlot(mesh.id, material.id))
        assertTrue(manager.assignMaterialToFaces(mesh.id, setOf(0), 0))
        val changedTopology = firstTopology.copy(
            vertices = listOf(Vector3(0f,0f,0f), Vector3(0f,1f,0f), Vector3(1f,0f,0f))
        )
        assertTrue(manager.updateMeshGeometry(
            mesh.id, listOf(0f,0f,0f, 0f,1f,0f, 1f,0f,0f), changedTopology
        ))
        assertTrue(manager.getObject(mesh.id)!!.faceMaterialAssignments.isEmpty())
    }

}
