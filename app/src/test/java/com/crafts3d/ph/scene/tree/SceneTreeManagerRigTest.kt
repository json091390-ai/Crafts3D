package com.crafts3d.ph.scene.tree

import com.crafts3d.ph.rigging.ManualRig
import com.crafts3d.ph.rigging.ManualRigSession
import com.crafts3d.ph.scene.LightManager
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTreeManagerRigTest {
    private fun rigWithHandle(): ManualRig {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val middleChain = root.appendJoint(Vector3(0f, 1f, 0f))!!
        val fullChain = middleChain.appendJoint(Vector3(0f, 2f, 0f))!!
        return fullChain.createIkHandle(Vector3(1f, 2f, 0f))!!
    }

    @Test
    fun rootChainAndHandleAppearAsRigRowsWithHierarchy() {
        val session = ManualRigSession()
        val rig = rigWithHandle()
        session.setRig(rig)
        val rows = SceneTreeManager(SceneManager(), manualRigSession = session).items()
        val root = rig.rootJoint!!
        val middle = rig.joints.first { it.parentJointId == root.id }
        val handle = rig.ikHandles.single()

        assertEquals(listOf(root.id, middle.id, rig.endJoints.single().id, handle.id),
            rows.filter { it.isRigElement }.map { it.id })
        assertTrue(rows.first { it.id == root.id }.locked)
        assertEquals(0, rows.first { it.id == root.id }.depth)
        assertEquals(1, rows.first { it.id == middle.id }.depth)
        assertEquals(3, rows.first { it.id == handle.id }.depth)
        assertEquals(rig.endJoints.single().id, rows.first { it.id == handle.id }.parentId)
    }

    @Test
    fun sceneTreeAlwaysReflectsLatestRigBonesAndSharedSelection() {
        val session = ManualRigSession()
        val tree = SceneTreeManager(SceneManager(), manualRigSession = session)
        val firstRig = rigWithHandle()
        assertTrue(session.setRig(firstRig))

        val firstRows = tree.items().filter { it.isRigElement }
        assertEquals(firstRig.joints.map { it.id } + firstRig.ikHandles.map { it.id },
            firstRows.map { it.id })

        val expandedRig = firstRig.appendJoint(Vector3(0f, 3f, 0f), name = "Extra Bone")!!
        assertTrue(session.setRig(expandedRig))
        val extraBone = expandedRig.joints.single { it.name == "Extra Bone" }

        // The same Scene Tree manager reads the current rig snapshot; it must not
        // retain a stale list after a bone is added or the selection changes.
        val updatedRows = tree.items().filter { it.isRigElement }
        assertTrue(updatedRows.any { it.id == extraBone.id && it.name == "Extra Bone" })
        assertEquals(expandedRig.joints.size + expandedRig.ikHandles.size, updatedRows.size)

        assertTrue(tree.select(extraBone.id))
        assertEquals(extraBone.id, session.selectedId())
        assertTrue(tree.items().single { it.id == extraBone.id }.selected)
    }

    @Test
    fun selectingLockedRootClearsSceneAndLightSelectionButKeepsRootSelectable() {
        val scene = SceneManager()
        val lights = LightManager()
        val session = ManualRigSession()
        val rig = rigWithHandle()
        session.setRig(rig)
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        val light = lights.addLight(com.crafts3d.ph.scene.LightType.POINT, "Test Light")
        val tree = SceneTreeManager(scene, lights, session)

        assertTrue(tree.select(shape.id))
        assertTrue(tree.select(light.id))
        assertTrue(tree.select(rig.rootJoint!!.id))
        assertNull(scene.selectedObjectId())
        assertNull(lights.selectedLightId())
        assertEquals(rig.rootJoint!!.id, session.selectedId())
    }

    @Test
    fun rootLockCanToggleButRootBoneCannotBeDeleted() {
        val session = ManualRigSession()
        val rig = rigWithHandle()
        session.setRig(rig)
        val tree = SceneTreeManager(SceneManager(), manualRigSession = session)
        val rootId = rig.rootJoint!!.id

        assertTrue(tree.toggleLock(rootId))
        assertFalse(session.snapshot()!!.rootJoint!!.locked)
        assertFalse(tree.delete(rootId))
        assertTrue(tree.toggleLock(rootId))
        assertTrue(session.snapshot()!!.rootJoint!!.locked)
    }

    @Test
    fun onlyBonesAndSceneObjectsCanStartHierarchyDrag() {
        val scene = SceneManager()
        val lights = LightManager()
        val session = ManualRigSession()
        val rig = rigWithHandle()
        assertTrue(session.setRig(rig))
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        val light = lights.addLight(com.crafts3d.ph.scene.LightType.POINT, "Test Light")
        val tree = SceneTreeManager(scene, lights, session)

        assertTrue(tree.canDragForParent(rig.rootJoint!!.id))
        assertTrue(tree.canDragForParent(rig.endJoints.single().id))
        assertFalse(tree.canDragForParent(rig.ikHandles.single().id))
        assertTrue(tree.canDragForParent(shape.id))
        assertFalse(tree.canDragForParent(light.id))
    }

    @Test
    fun boneParentAndUnparentUseSceneTreeHierarchyAndPreserveWorldPositions() {
        val session = ManualRigSession()
        val rootRig = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val withMiddle = rootRig.appendJoint(Vector3(0f, 1f, 0f))!!
        val rig = withMiddle.appendJoint(Vector3(0f, 2f, 0f))!!
        assertTrue(session.setRig(rig))
        val root = rig.rootJoint!!
        val middle = rig.joints.first { it.parentJointId == root.id }
        val end = rig.endJoints.single()
        val tree = SceneTreeManager(SceneManager(), manualRigSession = session)

        assertTrue(tree.canSetParent(end.id, root.id))
        assertTrue(tree.setParent(end.id, root.id))
        val afterEndReparent = session.snapshot()!!.joints.single { it.id == end.id }
        assertEquals(middle.id, afterEndReparent.parentJointId)
        assertTrue(afterEndReparent.sceneTreeParentOverride)
        assertEquals(root.id, afterEndReparent.sceneTreeParentId)
        assertEquals(end.position, afterEndReparent.position)

        assertTrue(tree.setParent(middle.id, end.id))
        val afterMiddleReparent = session.snapshot()!!.joints.single { it.id == middle.id }
        assertEquals(root.id, afterMiddleReparent.parentJointId)
        assertEquals(end.id, afterMiddleReparent.sceneTreeParentId)
        assertTrue(tree.setParent(middle.id, null))
        val afterUnparent = session.snapshot()!!.joints.single { it.id == middle.id }
        assertEquals(root.id, afterUnparent.parentJointId)
        assertTrue(afterUnparent.sceneTreeParentOverride)
        assertNull(afterUnparent.sceneTreeParentId)
        assertEquals(middle.position, afterUnparent.position)
        assertNull(tree.items().single { it.id == middle.id }.parentId)
    }

    @Test
    fun childBoneCanBeParentedToSceneObjectWithoutChangingItsIkConnection() {
        val scene = SceneManager()
        val shape = SceneObject(name = "Body", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Bone")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Lower Bone")!!
        val upper = rig.joints.single { it.name == "Upper Bone" }
        val lower = rig.joints.single { it.name == "Lower Bone" }
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val tree = SceneTreeManager(scene, manualRigSession = session)

        assertTrue(tree.canSetParent(lower.id, shape.id))
        assertTrue(tree.setParent(lower.id, shape.id))
        val moved = session.snapshot()!!.joints.single { it.id == lower.id }
        assertEquals(upper.id, moved.parentJointId)
        assertEquals(shape.id, moved.sceneTreeParentId)
        assertTrue(moved.sceneTreeParentOverride)
        assertEquals(lower.position, moved.position)
        assertEquals(shape.id, tree.items().single { it.id == lower.id }.parentId)

        assertTrue(tree.setParent(lower.id, null))
        val unparented = session.snapshot()!!.joints.single { it.id == lower.id }
        assertEquals(upper.id, unparented.parentJointId)
        assertNull(unparented.sceneTreeParentId)
        assertTrue(unparented.sceneTreeParentOverride)
        assertEquals(lower.position, unparented.position)
    }

    @Test
    fun secondaryRootBoneCanBeParentedUnderAnotherBoneWithoutJoiningIkChain() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Spine Bone")!!
            .addRootJoint(Vector3(2f, 0f, 0f), "Shoulder Root")!!
        val spine = rig.joints.single { it.name == "Spine Bone" }
        val shoulder = rig.rootJoints.single { it.name == "Shoulder Root" }
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val tree = SceneTreeManager(SceneManager(), manualRigSession = session)

        assertTrue(tree.setParent(shoulder.id, spine.id))
        val linked = session.snapshot()!!.joints.single { it.id == shoulder.id }
        assertNull(linked.parentJointId)
        assertTrue(linked.sceneTreeParentOverride)
        assertEquals(spine.id, linked.sceneTreeParentId)
        assertEquals(spine.id, tree.items().single { it.id == shoulder.id }.parentId)

        assertTrue(tree.setParent(shoulder.id, null))
        val detached = session.snapshot()!!.joints.single { it.id == shoulder.id }
        assertNull(detached.parentJointId)
        assertTrue(detached.sceneTreeParentOverride)
        assertNull(detached.sceneTreeParentId)
    }

    @Test
    fun sceneObjectCanBeParentedUnderBoneAndUnparentedWithoutChangingWorldPose() {
        val scene = SceneManager()
        val shape = SceneObject(
            name = "Body Mesh",
            type = SceneObjectType.SHAPE,
            transform = com.crafts3d.ph.scene.Transform3D(position = Vector3(4f, 3f, 2f))
        )
        assertTrue(scene.addObject(shape))
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Bone")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Lower Bone")!!
        val lower = rig.endJoints.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val tree = SceneTreeManager(scene, manualRigSession = session)
        val originalWorld = scene.getObject(shape.id)!!.transform

        assertTrue(tree.canSetParent(shape.id, lower.id))
        assertTrue(tree.setParent(shape.id, lower.id))
        val parented = scene.allObjects().single { it.id == shape.id }
        assertNull(parented.parentId)
        assertTrue(parented.sceneTreeParentOverride)
        assertEquals(lower.id, parented.sceneTreeParentId)
        assertEquals(originalWorld, scene.getObject(shape.id)!!.transform)
        assertEquals(lower.id, tree.items().single { it.id == shape.id }.parentId)

        assertFalse(tree.canSetParent(lower.id, shape.id))
        assertTrue(tree.setParent(shape.id, null))
        val unparented = scene.allObjects().single { it.id == shape.id }
        assertTrue(unparented.sceneTreeParentOverride)
        assertNull(unparented.sceneTreeParentId)
        assertEquals(originalWorld, scene.getObject(shape.id)!!.transform)
        assertNull(tree.items().single { it.id == shape.id }.parentId)
    }

    @Test
    fun boneParentingRejectsCyclesSelfParentAndRootReparent() {
        val session = ManualRigSession()
        val rig = rigWithHandle()
        assertTrue(session.setRig(rig))
        val root = rig.rootJoint!!
        val middle = rig.joints.first { it.parentJointId == root.id }
        val end = rig.endJoints.single()
        val tree = SceneTreeManager(SceneManager(), manualRigSession = session)

        assertFalse(tree.canSetParent(middle.id, middle.id))
        assertFalse(tree.setParent(middle.id, end.id))
        assertFalse(tree.setParent(root.id, middle.id))
        assertEquals(rig, session.snapshot())
    }


    @Test
    fun boneHandleAppearsAsIndependentTopLevelSceneTreeItem() {
        val chain = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val source = chain.endJoints.single()
        val rig = chain.createBoneHandleForJoint(
            source.id, Vector3(0.45f, 1f, 0f), "LeftHandleBone"
        )!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val scene = SceneManager()
        val lights = LightManager()
        val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        val light = lights.addLight(com.crafts3d.ph.scene.LightType.POINT, "Test Light")
        val tree = SceneTreeManager(scene, lights, session)

        val item = tree.items().single { it.id == rig.boneHandles.single().id }
        assertEquals("BONE HANDLE", item.typeLabel)
        assertNull(item.parentId)
        assertEquals(0, item.depth)
        assertFalse(tree.canDragForParent(item.id))

        assertTrue(tree.select(shape.id))
        assertTrue(tree.select(light.id))
        assertTrue(tree.select(item.id))
        assertEquals(item.id, session.selectedId())
        assertNull(scene.selectedObjectId())
        assertNull(lights.selectedLightId())
        assertTrue(tree.items().single { it.id == item.id }.selected)
    }

    @Test
    fun rootBonesCanBeLinkedUnderShapeAndDetachedWithoutLosingChildren() {
        val scene = SceneManager()
        val shape = SceneObject(name = "Body", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shape))
        val session = ManualRigSession()
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .addRootJoint(Vector3(2f, 0f, 0f), "Shoulder Root")!!
        assertTrue(session.setRig(rig))
        val tree = SceneTreeManager(scene, manualRigSession = session)
        val rootId = rig.rootJoint!!.id
        val shoulderRootId = rig.rootJoints.single { it.name == "Shoulder Root" }.id

        assertTrue(tree.canSetParent(rootId, shape.id))
        assertTrue(tree.setParent(rootId, shape.id))
        assertEquals(shape.id, session.snapshot()!!.sceneObjectParentId)
        val linkedRows = tree.items()
        val shapeIndex = linkedRows.indexOfFirst { it.id == shape.id }
        val rootIndex = linkedRows.indexOfFirst { it.id == rootId }
        assertTrue(shapeIndex >= 0 && rootIndex > shapeIndex)
        assertEquals(shape.id, linkedRows[rootIndex].parentId)
        assertTrue(linkedRows[shapeIndex].hasChildren)
        assertEquals(linkedRows[shapeIndex].depth + 1, linkedRows[rootIndex].depth)
        assertEquals(rootId, linkedRows[rootIndex + 1].parentId)
        assertEquals(shape.id, linkedRows.single { it.id == shoulderRootId }.parentId)
        assertEquals(linkedRows[shapeIndex].depth + 1, linkedRows.single { it.id == shoulderRootId }.depth)

        assertTrue(tree.setParent(rootId, null))
        assertNull(session.snapshot()!!.sceneObjectParentId)
        assertEquals(0, tree.items().single { it.id == rootId }.depth)
        assertEquals(0, tree.items().single { it.id == shoulderRootId }.depth)
        assertEquals(rootId, tree.items().single { it.name == "Joint 2" }.parentId)
    }

    @Test
    fun RootBonesCanBeParentedUnderGroupsAndCamerasInSceneTree() {
        val scene = SceneManager()
        val group = scene.addGroup("Group")!!
        val camera = scene.addCamera()!!
        val rig = ManualRig.create(Vector3())!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val tree = SceneTreeManager(scene, manualRigSession = session)
        val rootId = rig.rootJoint!!.id

        assertTrue(tree.canSetParent(rootId, group.id))
        assertTrue(tree.setParent(rootId, group.id))
        assertEquals(group.id, session.snapshot()!!.sceneObjectParentId)
        assertTrue(tree.setParent(rootId, camera.id))
        assertEquals(camera.id, session.snapshot()!!.sceneObjectParentId)
    }

    @Test
    fun sceneTreeCheckboxesMultiSelectBonesWithoutChangingHierarchy() {
        val scene = SceneManager()
        val session = ManualRigSession()
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Bone 1")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Bone 2")!!
        assertTrue(session.setRig(rig))
        val bone1 = rig.joints.single { it.name == "Bone 1" }
        val bone2 = rig.joints.single { it.name == "Bone 2" }
        val tree = SceneTreeManager(scene, manualRigSession = session)

        assertTrue(tree.toggleJointSelection(bone1.id))
        assertTrue(tree.toggleJointSelection(bone2.id))
        assertEquals(listOf(bone1.id, bone2.id), session.selectedJointIds())
        val rows = tree.items()
        assertTrue(rows.single { it.id == bone1.id }.selected)
        assertTrue(rows.single { it.id == bone2.id }.selected)
        assertEquals(rig.joints.single { it.id == bone2.id }.parentJointId,
            rows.single { it.id == bone2.id }.parentId)
        assertNull(scene.selectedObjectId())
    }


    @Test
    fun deletingLeafBoneKeepsRemainingRigAndAllBoneAttachedShapesInSceneTree() {
        val scene = SceneManager()
        val body = SceneObject(name = "Body", type = SceneObjectType.SHAPE)
        val upperMesh = SceneObject(name = "Upper Mesh", type = SceneObjectType.SHAPE)
        val lowerMesh = SceneObject(name = "Lower Mesh", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(body))
        assertTrue(scene.addObject(upperMesh))
        assertTrue(scene.addObject(lowerMesh))

        val chain = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Bone 1")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Bone 2")!!
            .appendJoint(Vector3(0f, 3f, 0f), "Bone 3")!!
        val root = chain.rootJoint!!
        val bone1 = chain.joints.single { it.name == "Bone 1" }
        val bone2 = chain.joints.single { it.name == "Bone 2" }
        val bone3 = chain.joints.single { it.name == "Bone 3" }
        val withBone2Handle = chain.createBoneHandleForJoint(
            bone2.id, Vector3(0.4f, 2f, 0f), "Bone 2 Handle"
        )!!
        val completeRig = withBone2Handle.createBoneHandleForJoint(
            bone3.id, Vector3(0.4f, 3f, 0f), "Bone 3 Handle"
        )!!
        val bone2Handle = completeRig.boneHandles.single { it.sourceJointId == bone2.id }
        val bone3Handle = completeRig.boneHandles.single { it.sourceJointId == bone3.id }
        val session = ManualRigSession()
        assertTrue(session.setRig(completeRig))
        val tree = SceneTreeManager(scene, manualRigSession = session)

        assertTrue(tree.setParent(root.id, body.id))
        assertTrue(tree.setParent(upperMesh.id, bone1.id))
        assertTrue(tree.setParent(lowerMesh.id, bone2.id))
        assertTrue(tree.items().any { it.id == upperMesh.id })
        assertTrue(tree.items().any { it.id == lowerMesh.id })

        assertTrue(session.select(bone3.id))
        assertTrue(session.deleteJoint(bone3.id))

        val remainingRig = session.snapshot()!!
        assertEquals(setOf(root.id, bone1.id, bone2.id), remainingRig.joints.map { it.id }.toSet())
        assertEquals(listOf(bone2Handle.id), remainingRig.boneHandles.map { it.id })
        assertTrue(scene.setSceneTreeParentOverride(lowerMesh.id, bone2.id))
        val rows = tree.items()
        assertTrue(rows.any { it.id == body.id })
        assertTrue(rows.any { it.id == upperMesh.id })
        assertTrue(rows.any { it.id == lowerMesh.id })
        assertTrue(rows.any { it.id == root.id })
        assertTrue(rows.any { it.id == bone1.id })
        assertTrue(rows.any { it.id == bone2.id })
        assertFalse(rows.any { it.id == bone3.id })
        assertTrue(rows.any { it.id == bone2Handle.id })
        assertFalse(rows.any { it.id == bone3Handle.id })
        assertEquals(bone1.id, rows.single { it.id == upperMesh.id }.parentId)
        assertEquals(bone2.id, rows.single { it.id == lowerMesh.id }.parentId)
    }

}
