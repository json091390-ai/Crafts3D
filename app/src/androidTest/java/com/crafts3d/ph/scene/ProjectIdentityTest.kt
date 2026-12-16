package com.crafts3d.ph.scene

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProjectIdentityTest {
    @Test
    fun independentAndNestedObjectsAreLinkedToTheSameProject() {
        val scene = SceneManager()
        val independent = SceneObject(name = "Independent Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(independent))

        val mother = scene.addGroup("Mother")!!
        val child = SceneObject(name = "Child Sphere", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(child))
        assertTrue(scene.setParent(child.id, mother.id))

        val projectId = scene.projectIdentity().id
        assertNotNull(scene.getObject(independent.id))
        assertEquals(projectId, scene.getObject(independent.id)!!.projectId)
        assertEquals(projectId, scene.getObject(mother.id)!!.projectId)
        assertEquals(projectId, scene.getObject(child.id)!!.projectId)
        assertEquals(null, scene.getObject(independent.id)!!.parentId)
        assertEquals(mother.id, scene.getObject(child.id)!!.parentId)
    }

    @Test
    fun renamingProjectDoesNotChangeItsIdentityOrObjectIds() {
        val scene = SceneManager()
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        val projectId = scene.projectIdentity().id
        val objectId = scene.getObject(shape.id)!!.id

        assertTrue(scene.renameProject("  My Character  "))

        assertEquals("My Character", scene.projectIdentity().name)
        assertEquals(projectId, scene.projectIdentity().id)
        assertEquals(objectId, scene.getObject(shape.id)!!.id)
        assertFalse(scene.renameProject("   "))
    }

    @Test
    fun assigningNewProjectIdentityRelinksObjectsWithoutChangingTheirObjectIdsOrHierarchy() {
        val scene = SceneManager()
        val parent = scene.addGroup("Parent")!!
        val child = SceneObject(name = "Child", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(child))
        assertTrue(scene.setParent(child.id, parent.id))
        val parentObjectId = parent.id
        val childObjectId = child.id

        val nextProject = ProjectIdentity.create("Imported Project")
        assertNotEquals(scene.projectIdentity().id, nextProject.id)
        assertTrue(scene.setProjectIdentity(nextProject))

        assertEquals(nextProject.id, scene.getObject(parentObjectId)!!.projectId)
        assertEquals(nextProject.id, scene.getObject(childObjectId)!!.projectId)
        assertEquals(parentObjectId, scene.getObject(childObjectId)!!.parentId)
        assertEquals(parentObjectId, scene.getObject(parentObjectId)!!.id)
        assertEquals(childObjectId, scene.getObject(childObjectId)!!.id)
    }

    @Test
    fun objectLinkedToDifferentProjectCannotBeAdded() {
        val scene = SceneManager()
        val foreign = SceneObject(
            name = "Foreign Cube",
            type = SceneObjectType.SHAPE,
            projectId = ProjectIdentity.create("Other Project").id
        )
        assertFalse(scene.addObject(foreign))
    }
}
