package com.crafts3d.ph.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.crafts3d.ph.scene.tree.SceneTreeManager
import com.crafts3d.ph.engine.MeshComponentSelectionHistorySnapshot
import com.crafts3d.ph.engine.MeshComponentSelectionState

class SceneManagerHistoryTest {
    @Test
    fun inheritedBoneMotionCanUpdateLockedSceneTreeChildWithoutUnlockingIt() {
        val scene = SceneManager()
        val child = SceneObject(
            name = "Bone Child",
            type = SceneObjectType.SHAPE,
            transform = Transform3D(position = Vector3(1f, 2f, 3f)),
            locked = true,
            sceneTreeParentOverride = true,
            sceneTreeParentId = "rig-bone-id"
        )
        assertTrue(scene.addObject(child))

        assertFalse(scene.updateWorldPosition(child.id, Vector3(4f, 5f, 6f)))
        assertTrue(scene.updateWorldPosition(child.id, Vector3(4f, 5f, 6f), allowLocked = true))

        // This object has no transform parent in this isolated unit test. Read its stored
        // local transform directly so the test does not invoke Android's Matrix runtime.
        assertEquals(Vector3(4f, 5f, 6f), scene.getObject(child.id)?.transform?.position)
        assertTrue(scene.getObject(child.id)?.locked == true)
    }

    @Test
    fun gizmoTransformUndoRedoRestoresObjectTransform() {
        val scene = SceneManager()
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.performHistoryAction { scene.addObject(cube) })
        assertTrue(scene.selectObject(cube.id))
        val intermediate = Transform3D(position = Vector3(1f, 0f, 0f))
        val moved = Transform3D(position = Vector3(3f, 2f, -1f))
        scene.beginHistoryTransaction()
        assertTrue(scene.updateTransform(cube.id, intermediate))
        assertTrue(scene.updateTransform(cube.id, moved))
        scene.endHistoryTransaction()
        assertEquals(moved, scene.getObject(cube.id)?.transform)
        assertTrue(scene.undo())
        assertEquals(Transform3D(), scene.getObject(cube.id)?.transform)
        assertTrue(scene.redo())
        assertEquals(moved, scene.getObject(cube.id)?.transform)
    }

    @Test
    fun deleteUndoRedoRestoresSceneObjectAndSelection() {
        val scene = SceneManager()
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        scene.performHistoryAction {
            assertTrue(scene.addObject(cube))
            assertTrue(scene.selectObject(cube.id))
        }
        scene.performHistoryAction { assertTrue(scene.removeSubtree(cube.id)) }
        assertNull(scene.getObject(cube.id))
        assertTrue(scene.undo())
        assertEquals(cube.id, scene.selectedObjectId())
        assertEquals("Cube", scene.getObject(cube.id)?.name)
        assertTrue(scene.redo())
        assertNull(scene.getObject(cube.id))
    }

    @Test
    fun deletingSceneObjectAlsoRemovesSceneTreeOnlyDescendants() {
        val scene = SceneManager()
        val shape = SceneObject(name = "Parent Shape", type = SceneObjectType.SHAPE)
        val child = SceneObject(
            name = "Bone Child Shape",
            type = SceneObjectType.SHAPE,
            sceneTreeParentOverride = true,
            sceneTreeParentId = shape.id
        )
        val grandchild = SceneObject(
            name = "Nested Child",
            type = SceneObjectType.SHAPE,
            parentId = child.id
        )
        assertTrue(scene.addObject(shape))
        assertTrue(scene.addObject(child))
        assertTrue(scene.addObject(grandchild))

        assertTrue(scene.removeSubtree(shape.id))

        assertNull(scene.getObject(shape.id))
        assertNull(scene.getObject(child.id))
        assertNull(scene.getObject(grandchild.id))
    }

    @Test
    fun deletingLinkedShapeRemovesBoneTreeObjectsAndDetachesRemainingRig() {
        val scene = SceneManager()
        val shape = SceneObject(name = "Character Shape", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        val rigSession = com.crafts3d.ph.rigging.ManualRigSession()
        val rig = com.crafts3d.ph.rigging.ManualRig.create(Vector3())!!
        assertTrue(rigSession.setRig(rig))
        assertTrue(rigSession.setSceneObjectParent(shape.id))
        val boneChild = SceneObject(
            name = "Bone Attached Shape",
            type = SceneObjectType.SHAPE,
            sceneTreeParentOverride = true,
            sceneTreeParentId = rig.rootJoint!!.id
        )
        assertTrue(scene.addObject(boneChild))
        val manager = SceneTreeManager(scene, manualRigSession = rigSession)

        assertTrue(manager.delete(shape.id))

        assertNull(scene.getObject(shape.id))
        assertNull(scene.getObject(boneChild.id))
        assertNull(rigSession.snapshot()?.sceneObjectParentId)
        assertEquals(rig.rootJoint!!.id, rigSession.snapshot()?.rootJoint?.id)
    }

    @Test
    fun meshGeometryAndObjectPropertiesAreRestoredTogether() {
        val scene = SceneManager()
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        scene.performHistoryAction { assertTrue(scene.addObject(cube)) }
        val topology = MeshTopology(
            vertices = listOf(Vector3(0f, 0f, 0f), Vector3(1f, 0f, 0f), Vector3(0f, 1f, 0f)),
            edges = listOf(MeshEdge(0, 1), MeshEdge(1, 2), MeshEdge(2, 0)),
            faces = listOf(MeshFace(listOf(0, 1, 2)))
        )
        val positions = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        scene.performHistoryAction {
            assertTrue(scene.updateMeshGeometry(cube.id, positions, topology))
            assertTrue(scene.renameObject(cube.id, "Triangle"))
            assertTrue(scene.toggleVisibility(cube.id))
        }
        assertEquals("Triangle", scene.getObject(cube.id)?.name)
        assertEquals(positions, scene.getObject(cube.id)?.meshPositions)
        assertFalse(scene.getObject(cube.id)?.visible ?: true)
        assertTrue(scene.undo())
        val restored = scene.getObject(cube.id)
        assertEquals("Cube", restored?.name)
        assertNull(restored?.meshPositions)
        assertTrue(restored?.visible ?: false)
        assertTrue(scene.redo())
        val redone = scene.getObject(cube.id)
        assertEquals("Triangle", redone?.name)
        assertEquals(positions, redone?.meshPositions)
        assertFalse(redone?.visible ?: true)
    }

    @Test
    fun componentSelectionRestoresWithGeometryUndoAndRedo() {
        val scene = SceneManager()
        val selection = MeshComponentSelectionState()
        scene.setHistoryStateHooks(
            capture = { selection.historySnapshot() },
            restore = { snapshot ->
                (snapshot as? MeshComponentSelectionHistorySnapshot)
                    ?.let(selection::restoreHistorySnapshot)
            }
        )
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        scene.performHistoryAction { assertTrue(scene.addObject(cube)) }

        val originalSelection = floatArrayOf(0f, 0f, 0f)
        val movedSelection = floatArrayOf(1f, 0f, 0f)
        selection.select(cube.id, originalSelection)
        scene.beginHistoryTransaction()
        assertTrue(scene.updateMeshPositions(
            cube.id,
            listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        ))
        selection.select(cube.id, movedSelection)
        scene.endHistoryTransaction()

        assertTrue(selection.snapshot()!!.positions.contentEquals(movedSelection))
        assertTrue(scene.undo())
        assertTrue(selection.snapshot()!!.positions.contentEquals(originalSelection))
        assertNull(scene.getObject(cube.id)?.meshPositions)
        assertTrue(scene.redo())
        assertTrue(selection.snapshot()!!.positions.contentEquals(movedSelection))
    }

    @Test
    fun sceneTreeListStaysSynchronizedAcrossUndoAndRedo() {
        val scene = SceneManager()
        val sceneTree = SceneTreeManager(scene)
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)

        scene.performHistoryAction { assertTrue(scene.addObject(cube)) }
        assertTrue(sceneTree.items().any { it.id == cube.id })

        assertTrue(scene.undo())
        assertFalse(sceneTree.items().any { it.id == cube.id })

        assertTrue(scene.redo())
        assertTrue(sceneTree.items().any { it.id == cube.id })
    }

    @Test
    fun newEditAfterUndoClearsRedoBranch() {
        val scene = SceneManager()
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        scene.performHistoryAction { assertTrue(scene.addObject(cube)) }
        assertTrue(scene.undo())
        assertTrue(scene.canRedo())
        val sphere = SceneObject(name = "Sphere", type = SceneObjectType.SHAPE)
        scene.performHistoryAction { assertTrue(scene.addObject(sphere)) }
        assertFalse(scene.canRedo())
    }

    @Test
    fun geometryEditsInvalidateImportedNormalsAndUndoRestoresThem() {
        val scene = SceneManager()
        val originalPositions = listOf(
            0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f
        )
        val originalNormals = List(9) { if (it % 3 == 2) 1f else 0f }
        val imported = SceneObject(
            name = "Imported Triangle",
            type = SceneObjectType.OBJECT,
            meshPositions = originalPositions,
            meshNormals = originalNormals
        )
        assertTrue(scene.performHistoryAction { scene.addObject(imported) })

        val editedPositions = listOf(
            0f, 0f, 0f, 2f, 0f, 0f, 0f, 2f, 0f
        )
        assertTrue(scene.performHistoryAction {
            scene.updateMeshPositions(imported.id, editedPositions)
        })
        assertEquals(editedPositions, scene.getObject(imported.id)?.meshPositions)
        assertNull(scene.getObject(imported.id)?.meshNormals)

        assertTrue(scene.undo())
        assertEquals(originalPositions, scene.getObject(imported.id)?.meshPositions)
        assertEquals(originalNormals, scene.getObject(imported.id)?.meshNormals)
        assertTrue(scene.redo())
        assertEquals(editedPositions, scene.getObject(imported.id)?.meshPositions)
        assertNull(scene.getObject(imported.id)?.meshNormals)

        val topology = MeshTopology(
            vertices = listOf(Vector3(0f, 0f, 0f), Vector3(2f, 0f, 0f), Vector3(0f, 2f, 0f)),
            edges = listOf(MeshEdge(0, 1), MeshEdge(1, 2), MeshEdge(2, 0)),
            faces = listOf(MeshFace(listOf(0, 1, 2)))
        )
        assertTrue(scene.updateMeshGeometry(imported.id, editedPositions, topology))
        assertNull(scene.getObject(imported.id)?.meshNormals)
    }


    @Test
    fun riggedMeshPositionUpdatesCanRestoreImportedSmoothNormals() {
        val scene = SceneManager()
        val originalPositions = listOf(
            0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f
        )
        val deformedPositions = listOf(
            0f, 0f, 0f, 1f, 0.25f, 0f, 0f, 1f, 0.25f
        )
        val originalNormals = listOf(
            0f, 0f, 1f, 0f, 0.2f, 0.98f, 0.2f, 0f, 0.98f
        )
        val imported = SceneObject(
            name = "Imported Character Mesh",
            type = SceneObjectType.CHARACTER,
            meshPositions = originalPositions,
            meshNormals = originalNormals
        )
        assertTrue(scene.addObject(imported))

        assertTrue(scene.updateMeshPositionsWithNormals(
            imported.id, deformedPositions, originalNormals
        ))
        assertEquals(originalNormals, scene.getObject(imported.id)?.meshNormals)

        // Deleting the rig restores the rest mesh and its original smooth normals.
        assertTrue(scene.updateMeshPositionsWithNormals(
            imported.id, originalPositions, originalNormals
        ))
        assertEquals(originalPositions, scene.getObject(imported.id)?.meshPositions)
        assertEquals(originalNormals, scene.getObject(imported.id)?.meshNormals)

        assertFalse(scene.updateMeshPositionsWithNormals(
            imported.id, originalPositions, listOf(0f, 1f, 0f)
        ))
        assertEquals(originalNormals, scene.getObject(imported.id)?.meshNormals)
    }

    @Test
    fun addObjectSnapshotsMutableMeshPositionAndNormalLists() {
        val scene = SceneManager()
        val positions = mutableListOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        val normals = mutableListOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f)
        val expectedPositions = positions.toList()
        val expectedNormals = normals.toList()
        val imported = SceneObject(name = "Imported Mesh", type = SceneObjectType.OBJECT,
            meshPositions = positions, meshNormals = normals)

        assertTrue(scene.addObject(imported))
        positions[0] = 99f
        normals[2] = -1f

        assertEquals(expectedPositions, scene.getObject(imported.id)?.meshPositions)
        assertEquals(expectedNormals, scene.getObject(imported.id)?.meshNormals)
        assertTrue(runCatching {
            (scene.getObject(imported.id)!!.meshPositions as MutableList<Float>)[0] = 42f
        }.isFailure)
    }

    @Test
    fun replaceSceneSnapshotsMutableMeshPositionAndNormalLists() {
        val scene = SceneManager()
        val identity = ProjectIdentity.create("Snapshot Test")
        val positions = mutableListOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        val normals = mutableListOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f)
        val expectedPositions = positions.toList()
        val expectedNormals = normals.toList()
        val restored = SceneObject(name = "Restored Mesh", type = SceneObjectType.OBJECT,
            projectId = identity.id, meshPositions = positions, meshNormals = normals)

        assertTrue(scene.replaceScene(identity, listOf(restored)))
        positions[0] = 99f
        normals[2] = -1f

        assertEquals(expectedPositions, scene.getObject(restored.id)?.meshPositions)
        assertEquals(expectedNormals, scene.getObject(restored.id)?.meshNormals)
    }

}
