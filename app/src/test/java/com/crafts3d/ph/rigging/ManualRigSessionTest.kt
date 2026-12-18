package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualRigSessionTest {
    private fun rigWithHandle(): ManualRig {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val chain = root.appendJoint(Vector3(0f, 1f, 0f))!!
        return chain.createIkHandle(Vector3(1f, 1f, 0f))!!
    }

    @Test
    fun lockedRootRemainsIndependentlySelectable() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val root = rig.rootJoint!!
        assertTrue(root.locked)
        assertTrue(session.select(root.id))
        assertEquals(root.id, session.selectedId())
    }

    @Test
    fun handleCanBeSelectedWithoutChangingRigData() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        session.setRig(rig)
        val handle = rig.ikHandles.single()
        assertTrue(session.select(handle.id))
        assertEquals(handle.id, session.selectedId())
        assertEquals(rig, session.snapshot())
    }

    @Test
    fun boneHandleCanBeSelectedWithoutChangingRigData() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val source = base.endJoints.single()
        val rig = base.createBoneHandleForJoint(
            source.id, Vector3(0.45f, 1f, 0f), "LeftHandleBone"
        )!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val handle = rig.boneHandles.single()

        assertTrue(session.select(handle.id))
        assertEquals(handle.id, session.selectedId())
        assertEquals(rig, session.snapshot())
    }

    @Test
    fun movingIkHandleUpdatesOnlyTheIndependentHandle() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val handle = rig.ikHandles.single()
        val nextPosition = Vector3(2f, 3f, 4f)

        assertTrue(session.moveIkHandle(handle.id, nextPosition))

        val updated = session.snapshot()!!
        assertEquals(nextPosition, updated.ikHandles.single().position)
        assertEquals(rig.joints, updated.joints)
        assertTrue(updated.isValid())
    }

    @Test
    fun movingBoneCarriesDescendantsAndPreservesChildBoneLengths() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val middle = root.appendJoint(Vector3(0f, 1f, 0f))!!
        val rig = middle.appendJoint(Vector3(0f, 2f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val movedJoint = rig.joints.first { it.parentJointId == rig.rootJoint!!.id }
        val oldEnd = rig.endJoints.single()
        val handle = rig.ikHandles.singleOrNull()

        assertTrue(session.moveJoint(movedJoint.id, Vector3(2f, 1f, 0f)))

        val updated = session.snapshot()!!
        val newMiddle = updated.joints.single { it.id == movedJoint.id }
        val newEnd = updated.joints.single { it.id == oldEnd.id }
        assertEquals(Vector3(2f, 1f, 0f), newMiddle.position)
        assertEquals(Vector3(2f, 2f, 0f), newEnd.position)
        val childBoneLength = kotlin.math.sqrt(
            (newEnd.position.x - newMiddle.position.x).let { it * it } +
                (newEnd.position.y - newMiddle.position.y).let { it * it } +
                (newEnd.position.z - newMiddle.position.z).let { it * it }
        )
        assertEquals(1f, childBoneLength, 0.0001f)
        assertTrue(updated.isValid())
        if (handle != null) assertEquals(handle.position, updated.ikHandles.single().position)
    }

    @Test
    fun rotatingBoneTurnsDescendantsAroundItsPivotAndPreservesLengths() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val middle = root.appendJoint(Vector3(0f, 1f, 0f))!!
        val rig = middle.appendJoint(Vector3(0f, 2f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val selected = rig.joints.first { it.parentJointId == rig.rootJoint!!.id }
        val end = rig.endJoints.single()

        assertTrue(session.rotateJoint(selected.id, 0f, 0f, 1f, 90f))

        val updated = session.snapshot()!!
        val newSelected = updated.joints.single { it.id == selected.id }
        val newEnd = updated.joints.single { it.id == end.id }
        assertEquals(selected.position, newSelected.position)
        assertEquals(-1f, newEnd.position.x, 0.0001f)
        assertEquals(1f, newEnd.position.y, 0.0001f)
        val length = kotlin.math.sqrt(
            (newEnd.position.x - newSelected.position.x).let { it * it } +
                (newEnd.position.y - newSelected.position.y).let { it * it } +
                (newEnd.position.z - newSelected.position.z).let { it * it }
        )
        assertEquals(1f, length, 0.0001f)
        assertTrue(updated.isValid())
    }

    @Test
    fun rotatingBoneRejectsInvalidAxisAndNonFiniteAngle() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val middle = root.appendJoint(Vector3(0f, 1f, 0f))!!
        val rig = middle.appendJoint(Vector3(0f, 2f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val selected = rig.joints.first { it.parentJointId == rig.rootJoint!!.id }
        assertFalse(session.rotateJoint(selected.id, 0f, 0f, 0f, 90f))
        assertFalse(session.rotateJoint(selected.id, 0f, 0f, 1f, Float.NaN))
        assertEquals(rig, session.snapshot())
    }

    @Test
    fun fullTransformInspectorUpdatesLockedRootAndDescendantHierarchy() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val middle = root.appendJoint(Vector3(0f, 1f, 0f))!!
        val rig = middle.appendJoint(Vector3(0f, 2f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val selectedRoot = rig.rootJoint!!

        assertTrue(session.setJointTransform(
            selectedRoot.id,
            Vector3(1f, 0f, 0f),
            Vector3(0f, 0f, 90f),
            Vector3(2f, 1f, 1f)
        ))

        val updated = session.snapshot()!!
        val updatedRoot = updated.joints.single { it.id == selectedRoot.id }
        val updatedMiddle = updated.joints.single { it.id == middle.endJoints.single().id }
        val updatedEnd = updated.endJoints.single()
        assertEquals(Vector3(1f, 0f, 0f), updatedRoot.position)
        assertEquals(Vector3(0f, 0f, 90f), updatedRoot.rotation)
        assertEquals(Vector3(2f, 1f, 1f), updatedRoot.scale)
        assertEquals(0f, updatedMiddle.position.x, 0.0001f)
        assertEquals(0f, updatedMiddle.position.y, 0.0001f)
        assertEquals(-1f, updatedEnd.position.x, 0.0001f)
        assertEquals(0f, updatedEnd.position.y, 0.0001f)
        assertTrue(updatedRoot.locked)
        assertTrue(updated.isValid())
    }

    @Test
    fun fullTransformInspectorSupportsChildBoneAndRejectsZeroScale() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val rig = root.appendJoint(Vector3(0f, 1f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val child = rig.endJoints.single()

        assertTrue(session.setJointTransform(
            child.id,
            Vector3(0.5f, 1f, 0f),
            Vector3(15f, 20f, 25f),
            Vector3(1.5f, 1f, 0.75f)
        ))
        val updated = session.snapshot()!!.joints.single { it.id == child.id }
        assertEquals(Vector3(0.5f, 1f, 0f), updated.position)
        assertEquals(Vector3(15f, 20f, 25f), updated.rotation)
        assertEquals(Vector3(1.5f, 1f, 0.75f), updated.scale)
        assertFalse(session.setJointTransform(
            child.id, updated.position, updated.rotation, Vector3(1f, 0f, 1f)
        ))
    }

    @Test
    fun lockedRootCanBeManuallyMovedButRejectsNonFiniteJointPosition() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val rootId = rig.rootJoint!!.id
        assertTrue(session.snapshot()!!.rootJoint!!.locked)
        assertTrue(session.moveJoint(rootId, Vector3(1f, 0f, 0f)))
        assertEquals(Vector3(1f, 0f, 0f), session.snapshot()!!.rootJoint!!.position)
        assertFalse(session.moveJoint(rig.joints.last().id, Vector3(Float.NaN, 0f, 0f)))
    }

    @Test
    fun boneHandleKeepsManuallyPositionedLockedRootAnchored() {
        val root = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!
        val source = root.endJoints.single()
        val rig = root.createBoneHandleForJoint(source.id, Vector3(0.4f, 2f, 0f), "Bone Handle")!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val rootPosition = Vector3(2f, 1f, 0f)
        assertTrue(session.moveJoint(rig.rootJoint!!.id, rootPosition))
        assertTrue(session.moveBoneHandle(rig.boneHandles.single().id, Vector3(1f, 2f, 0f)))
        assertEquals(rootPosition, session.snapshot()!!.rootJoint!!.position)
    }

    @Test
    fun movingUnknownHandleOrWithNonFinitePositionIsRejected() {
        val session = ManualRigSession()
        assertTrue(session.setRig(rigWithHandle()))
        assertFalse(session.moveIkHandle("missing", Vector3(1f, 1f, 1f)))
        assertFalse(session.moveIkHandle(
            session.snapshot()!!.ikHandles.single().id,
            Vector3(Float.NaN, 0f, 0f)
        ))
    }

    @Test
    fun rejectsUnknownSelectionAndClearsSelectionWhenRigIsRemoved() {
        val rig = rigWithHandle()
        val session = ManualRigSession()
        session.setRig(rig)
        assertFalse(session.select("not-a-control"))
        assertTrue(session.select(rig.rootJoint!!.id))
        assertTrue(session.setRig(null))
        assertNull(session.selectedId())
        assertNull(session.snapshot())
    }

    @Test
    fun listenersAreNotifiedWhenRigOrSelectionChanges() {
        val session = ManualRigSession()
        var notifications = 0
        val listener: () -> Unit = { notifications++ }
        session.addListener(listener)
        val rig = rigWithHandle()
        session.setRig(rig)
        session.select(rig.rootJoint!!.id)
        session.removeListener(listener)
        session.setRig(null)
        assertEquals(2, notifications)
    }

    @Test
    fun movingBoneHandleLeavesUnrelatedSiblingBranchUntouched() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val arm = root.appendJointTo(root.rootJoint!!.id, Vector3(0f, 1f, 0f), "Arm")!!
        val leg = arm.appendJointTo(root.rootJoint!!.id, Vector3(1f, 0f, 0f), "Leg")!!
        val armEnd = arm.joints.first { it.name == "Arm" }
        val legEnd = leg.joints.first { it.name == "Leg" }
        val withHandle = leg.createBoneHandleForJoint(
            armEnd.id, Vector3(0.45f, 1f, 0f), "LeftHandleBone"
        )!!
        val session = ManualRigSession()
        assertTrue(session.setRig(withHandle))
        val originalLegPosition = legEnd.position
        val target = Vector3(0.7f, 0.7f, 0f)

        assertTrue(session.moveBoneHandle(withHandle.boneHandles.single().id, target))

        val updated = session.snapshot()!!
        assertEquals(originalLegPosition, updated.joints.single { it.id == legEnd.id }.position)
        assertEquals(Vector3(0f, 0f, 0f), updated.rootJoint!!.position)
        assertTrue(updated.isValid())
    }

    @Test
    fun movingBoneHandleSolvesThreeSegmentChainAndKeepsRootAndLengths() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val upper = root.appendJoint(Vector3(0f, 1f, 0f))!!
        val forearm = upper.appendJoint(Vector3(0f, 2f, 0f))!!
        val rig = forearm.appendJoint(Vector3(0f, 3f, 0f))!!
        val chain = rig.joints.sortedBy { it.position.y }
        val source = rig.endJoints.single()
        val withHandle = rig.createBoneHandleForJoint(
            source.id, Vector3(0.45f, 3f, 0f), "LeftHandleBone"
        )!!
        val session = ManualRigSession()
        assertTrue(session.setRig(withHandle))
        val handle = withHandle.boneHandles.single()
        val target = Vector3(1f, 2f, 0f)

        assertTrue(session.moveBoneHandle(handle.id, target))

        val updated = session.snapshot()!!
        val updatedById = updated.joints.associateBy { it.id }
        assertEquals(target, updated.boneHandles.single().position)
        assertEquals(Vector3(0f, 0f, 0f), updatedById[chain.first().id]!!.position)
        val updatedPositions = chain.map { updatedById[it.id]!!.position }
        for (index in 0 until updatedPositions.lastIndex) {
            val a = updatedPositions[index]
            val b = updatedPositions[index + 1]
            val length = kotlin.math.sqrt(
                (b.x - a.x) * (b.x - a.x) +
                    (b.y - a.y) * (b.y - a.y) +
                    (b.z - a.z) * (b.z - a.z)
            )
            assertEquals(1f, length, 0.0001f)
        }
        assertTrue(updated.isValid())
    }
    @Test
    fun lockedSiblingBranchStaysFixedDuringParentMoveRotationAndInspectorTransform() {
        val root = ManualRig.create(Vector3())!!
        val chestRig = root.appendJoint(Vector3(0f, 1f, 0f), "Chest")!!
        val chest = chestRig.joints.single { it.name == "Chest" }
        val leftRig = chestRig.appendJointTo(chest.id, Vector3(-1f, 1f, 0f), "Left Shoulder")!!
        val left = leftRig.joints.single { it.name == "Left Shoulder" }
        val leftEndRig = leftRig.appendJointTo(left.id, Vector3(-2f, 1f, 0f), "Left Elbow")!!
        val rightRig = leftEndRig.appendJointTo(chest.id, Vector3(1f, 1f, 0f), "Right Shoulder")!!
        val right = rightRig.joints.single { it.name == "Right Shoulder" }
        val rightEndRig = rightRig.appendJointTo(right.id, Vector3(2f, 1f, 0f), "Right Wrist")!!
        val wrist = rightEndRig.joints.single { it.name == "Right Wrist" }
        val rig = rightEndRig.copy(joints = rightEndRig.joints.map {
            if (it.id == right.id) it.copy(locked = true) else it
        })
        val fixedPositions = mapOf(right.id to right.position, wrist.id to wrist.position)

        fun assertLockedBranchUnchanged(session: ManualRigSession) {
            val updated = session.snapshot()!!
            fixedPositions.forEach { (id, position) ->
                assertEquals(position, updated.joints.single { it.id == id }.position)
            }
            assertTrue(updated.isValid())
        }

        val moveSession = ManualRigSession()
        assertTrue(moveSession.setRig(rig))
        assertTrue(moveSession.moveJoint(chest.id, Vector3(0f, 2f, 0f)))
        assertLockedBranchUnchanged(moveSession)
        assertTrue(moveSession.snapshot()!!.joints.single { it.id == left.id }.position != left.position)

        val rotateSession = ManualRigSession()
        assertTrue(rotateSession.setRig(rig))
        assertTrue(rotateSession.rotateJoint(chest.id, 0f, 0f, 1f, 30f))
        assertLockedBranchUnchanged(rotateSession)
        assertTrue(rotateSession.snapshot()!!.joints.single { it.id == left.id }.position != left.position)

        val inspectorSession = ManualRigSession()
        assertTrue(inspectorSession.setRig(rig))
        assertTrue(inspectorSession.setJointTransform(
            chest.id, chest.position, Vector3(0f, 0f, 30f), chest.scale
        ))
        assertLockedBranchUnchanged(inspectorSession)
        assertTrue(inspectorSession.snapshot()!!.joints.single { it.id == left.id }.position != left.position)
    }

    @Test
    fun lockedChildBoneRejectsDirectMoveRotateAndTransformEdits() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Arm")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Wrist")!!
        val wrist = base.joints.single { it.name == "Wrist" }
        val locked = base.copy(joints = base.joints.map {
            if (it.id == wrist.id) it.copy(locked = true) else it
        })
        val session = ManualRigSession()
        assertTrue(session.setRig(locked))
        val before = session.snapshot()

        assertFalse(session.moveJoint(wrist.id, Vector3(1f, 2f, 0f)))
        assertFalse(session.rotateJoint(wrist.id, 0f, 0f, 1f, 45f))
        assertFalse(session.setJointTransform(
            wrist.id, Vector3(1f, 2f, 0f), Vector3(0f, 0f, 45f), Vector3(1f, 1f, 1f)
        ))
        assertEquals(before, session.snapshot())
    }

    @Test
    fun oneSourceJointCannotHaveMultipleBoneHandles() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val chain = root.appendJoint(Vector3(0f, 1f, 0f))!!
        val source = chain.joints.last()
        val withHandle = chain.createBoneHandleForJoint(
            source.id, Vector3(0.4f, 1f, 0f), "LeftHandleBone"
        )!!
        assertNull(
            withHandle.createBoneHandleForJoint(
                source.id, Vector3(0.5f, 1f, 0f), "DuplicateHandle"
            )
        )
        val duplicate = withHandle.copy(
            boneHandles = withHandle.boneHandles + withHandle.boneHandles.single().copy(
                id = "duplicate-control-id",
                name = "DuplicateHandle"
            )
        )
        assertFalse(duplicate.isValid())
    }

    @Test
    fun rootLockCanBeToggledWithoutDisablingManualRootMovement() {
        val rig = ManualRig.create(Vector3())!!.appendJoint(Vector3(0f, 1f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val rootId = rig.rootJoint!!.id

        assertTrue(session.snapshot()!!.rootJoint!!.locked)
        assertTrue(session.moveJoint(rootId, Vector3(1f, 0f, 0f)))
        assertTrue(session.toggleRootLock())
        assertFalse(session.snapshot()!!.rootJoint!!.locked)
        assertTrue(session.moveJoint(rootId, Vector3(2f, 0f, 0f)))
        assertTrue(session.toggleRootLock())
        assertTrue(session.snapshot()!!.rootJoint!!.locked)
        assertTrue(session.moveJoint(rootId, Vector3(3f, 0f, 0f)))
    }

    @Test
    fun lockingSelectedChildBoneOnlyChangesThatBoneAndCanBeUnlocked() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Arm")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Wrist")!!
        val root = rig.rootJoint!!
        val upper = rig.joints.single { it.name == "Upper Arm" }
        val wrist = rig.joints.single { it.name == "Wrist" }
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        assertTrue(session.select(wrist.id))

        assertTrue(session.toggleJointLock(wrist.id))
        var updated = session.snapshot()!!
        assertTrue(updated.joints.single { it.id == wrist.id }.locked)
        assertEquals(root.locked, updated.joints.single { it.id == root.id }.locked)
        assertEquals(upper.locked, updated.joints.single { it.id == upper.id }.locked)

        assertTrue(session.toggleJointLock(wrist.id))
        updated = session.snapshot()!!
        assertFalse(updated.joints.single { it.id == wrist.id }.locked)
    }

    @Test
    fun togglingBoneHandleSelectionLocksItsSourceJoint() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Wrist")!!
        val wrist = base.endJoints.single()
        val rig = base.createBoneHandleForJoint(wrist.id, Vector3(1f, 1f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        assertTrue(session.select(rig.boneHandles.single().id))

        assertTrue(session.toggleJointLock(wrist.id))
        assertTrue(session.snapshot()!!.joints.single { it.id == wrist.id }.locked)
    }

    @Test
    fun deletingSelectedBoneReparentsChildrenAndKeepsOtherBones() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Bone 1")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Bone 2")!!
            .appendJoint(Vector3(0f, 3f, 0f), "Bone 3")!!
        val root = rig.rootJoint!!
        val bone1 = rig.joints.single { it.name == "Bone 1" }
        val bone2 = rig.joints.single { it.name == "Bone 2" }
        val bone3 = rig.joints.single { it.name == "Bone 3" }
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        session.select(bone2.id)

        assertTrue(session.deleteJoint(bone2.id))
        val updated = session.snapshot()!!
        assertTrue(updated.joints.none { it.id == bone2.id })
        assertEquals(root.id, updated.rootJoint!!.id)
        assertEquals(bone1.id, updated.joints.single { it.id == bone3.id }.parentJointId)
        assertEquals(bone1.position, updated.joints.single { it.id == bone1.id }.position)
        assertEquals(bone3.position, updated.joints.single { it.id == bone3.id }.position)
        assertEquals(bone1.id, session.selectedId())
    }

    @Test
    fun deletingBoneReparentsSceneTreeOverriddenChildBone() {
        val chain = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Bone 1")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Bone 2")!!
            .appendJoint(Vector3(0f, 3f, 0f), "Bone 3")!!
        val bone1 = chain.joints.single { it.name == "Bone 1" }
        val bone2 = chain.joints.single { it.name == "Bone 2" }
        val bone3 = chain.joints.single { it.name == "Bone 3" }
        val overridden = chain.copy(joints = chain.joints.map { joint ->
            if (joint.id == bone3.id) joint.copy(
                sceneTreeParentOverride = true,
                sceneTreeParentId = bone2.id
            ) else joint
        })
        val session = ManualRigSession()
        assertTrue(session.setRig(overridden))

        assertTrue(session.deleteJoint(bone2.id))

        val survivingBone = session.snapshot()!!.joints.single { it.id == bone3.id }
        assertEquals(bone1.id, survivingBone.parentJointId)
        assertTrue(survivingBone.sceneTreeParentOverride)
        assertEquals(bone1.id, survivingBone.sceneTreeParentId)
        assertTrue(session.snapshot()!!.isValid())
    }

    @Test
    fun deletingMiddleBonePreservesDescendantHandleAndReparentsItsSource() {
        val chain = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Bone 1")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Bone 2")!!
            .appendJoint(Vector3(0f, 3f, 0f), "Bone 3")!!
        val bone1 = chain.joints.single { it.name == "Bone 1" }
        val bone2 = chain.joints.single { it.name == "Bone 2" }
        val bone3 = chain.joints.single { it.name == "Bone 3" }
        val withHandle = chain.createBoneHandleForJoint(
            bone3.id, Vector3(0.4f, 3f, 0f), "Bone 3 Handle"
        )!!
        val handleId = withHandle.boneHandles.single().id
        val session = ManualRigSession()
        assertTrue(session.setRig(withHandle))

        assertTrue(session.deleteJoint(bone2.id))

        val updated = session.snapshot()!!
        assertTrue(updated.isValid())
        assertTrue(updated.joints.none { it.id == bone2.id })
        assertEquals(bone1.id, updated.joints.single { it.id == bone3.id }.parentJointId)
        assertEquals(1, updated.boneHandles.size)
        assertEquals(handleId, updated.boneHandles.single().id)
        assertEquals(bone3.id, updated.boneHandles.single().sourceJointId)
        assertEquals(bone1.position, updated.joints.single { it.id == bone1.id }.position)
        assertEquals(bone3.position, updated.joints.single { it.id == bone3.id }.position)
    }

    @Test
    fun deletingLeafBoneRemovesOnlyItsOwnHandleAndPreservesOtherBonesAndHandles() {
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
        val bone2HandleId = completeRig.boneHandles.single { it.sourceJointId == bone2.id }.id
        val bone3HandleId = completeRig.boneHandles.single { it.sourceJointId == bone3.id }.id
        val session = ManualRigSession()
        assertTrue(session.setRig(completeRig))
        assertTrue(session.select(bone3.id))

        assertTrue(session.deleteJoint(bone3.id))

        val updated = session.snapshot()!!
        assertTrue(updated.isValid())
        assertEquals(setOf(root.id, bone1.id, bone2.id), updated.joints.map { it.id }.toSet())
        assertEquals(bone1.id, updated.joints.single { it.id == bone2.id }.parentJointId)
        assertEquals(listOf(bone2HandleId), updated.boneHandles.map { it.id })
        assertFalse(updated.boneHandles.any { it.id == bone3HandleId })
        assertEquals(bone2.id, updated.boneHandles.single().sourceJointId)
    }

    @Test
    fun mirroringSelectedBoneCopiesItsDescendantBranchAndConnections() {
        val chain = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(1f, 1f, 0f), "Left Arm")!!
            .appendJoint(Vector3(2f, 2f, 0f), "Left Hand")!!
        val root = chain.rootJoint!!
        val arm = chain.joints.single { it.name == "Left Arm" }
        val hand = chain.joints.single { it.name == "Left Hand" }
        val withHandle = chain.createBoneHandleForJoint(
            hand.id, Vector3(2.4f, 2f, 0f), "LeftHandHandle"
        )!!
        val session = ManualRigSession()
        assertTrue(session.setRig(withHandle))

        assertTrue(session.mirrorJointSubtree(arm.id, centerX = 0f))
        val updated = session.snapshot()!!
        val mirroredArm = updated.joints.single { it.name == "Left Arm Mirror" }
        val mirroredHand = updated.joints.single { it.name == "Left Hand Mirror" }
        assertEquals(root.id, mirroredArm.parentJointId)
        assertEquals(mirroredArm.id, mirroredHand.parentJointId)
        assertEquals(-arm.position.x, mirroredArm.position.x)
        assertEquals(-hand.position.x, mirroredHand.position.x)
        assertEquals(2, updated.boneHandles.size)
        val mirroredHandle = updated.boneHandles.last()
        assertEquals(mirroredHand.id, mirroredHandle.sourceJointId)
        assertEquals(-0.4f, mirroredHandle.sourceOffset.x, 0.0001f)
        assertEquals(0f, mirroredHandle.sourceOffset.y, 0.0001f)
        assertEquals(0f, mirroredHandle.sourceOffset.z, 0.0001f)
        assertEquals(-2.4f, mirroredHandle.position.x, 0.0001f)
        assertEquals(2f, mirroredHandle.position.y, 0.0001f)
        assertEquals(0f, mirroredHandle.position.z, 0.0001f)
        assertEquals(arm.position, updated.joints.single { it.id == arm.id }.position)
        assertEquals(hand.position.x, updated.joints.single { it.id == hand.id }.position.x, 0.0001f)
        assertEquals(hand.position.y, updated.joints.single { it.id == hand.id }.position.y, 0.0001f)
        assertEquals(hand.position.z, updated.joints.single { it.id == hand.id }.position.z, 0.0001f)
    }

    @Test
    fun mirroringMultipleSelectedBonesCopiesEachBranchAtomically() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(1f, 1f, 0f), "Left Arm")!!
        val leftArm = rig.joints.single { it.name == "Left Arm" }
        val withLeftHand = rig.appendJointTo(leftArm.id, Vector3(2f, 2f, 0f), "Left Hand")!!
        val withRightArm = withLeftHand.appendJointTo(
            withLeftHand.rootJoint!!.id, Vector3(-1f, 1f, 0f), "Right Arm"
        )!!
        val rightArm = withRightArm.joints.single { it.name == "Right Arm" }
        val completeRig = withRightArm.appendJointTo(rightArm.id, Vector3(-2f, 2f, 0f), "Right Hand")!!
        val session = ManualRigSession()
        assertTrue(session.setRig(completeRig))
        assertTrue(session.toggleJointSelection(leftArm.id))
        assertTrue(session.toggleJointSelection(rightArm.id))

        assertTrue(session.mirrorSelectedJointSubtrees(session.selectedJointIds(), centerX = 0f))

        val updated = session.snapshot()!!
        assertEquals(9, updated.joints.size)
        val mirroredLeftArm = updated.joints.single { it.name == "Left Arm Mirror" }
        val mirroredLeftHand = updated.joints.single { it.name == "Left Hand Mirror" }
        val mirroredRightArm = updated.joints.single { it.name == "Right Arm Mirror" }
        val mirroredRightHand = updated.joints.single { it.name == "Right Hand Mirror" }
        assertEquals(completeRig.rootJoint!!.id, mirroredLeftArm.parentJointId)
        assertEquals(mirroredLeftArm.id, mirroredLeftHand.parentJointId)
        assertEquals(completeRig.rootJoint!!.id, mirroredRightArm.parentJointId)
        assertEquals(mirroredRightArm.id, mirroredRightHand.parentJointId)
        assertEquals(-leftArm.position.x, mirroredLeftArm.position.x)
        assertEquals(-rightArm.position.x, mirroredRightArm.position.x)
        assertEquals(setOf(mirroredLeftArm.id, mirroredRightArm.id), session.selectedJointIds().toSet())
        assertTrue(updated.isValid())
    }

    @Test
    fun mirroringAllSelectionCopiesRootAndCompleteSkeletonWithControls() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Torso")!!
            .appendJoint(Vector3(1f, 2f, 0f), "Left Arm")!!
            .appendJoint(Vector3(2f, 2f, 0f), "Left Hand")!!
        val root = rig.rootJoint!!
        val torso = rig.joints.single { it.name == "Torso" }
        val arm = rig.joints.single { it.name == "Left Arm" }
        val hand = rig.joints.single { it.name == "Left Hand" }
        val withControls = rig
            .createIkHandleForJoint(hand.id, Vector3(2.5f, 2f, 0f))!!
            .createPoleTargetForJoint(hand.id, Vector3(2f, 3f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(withControls))

        // This is the same complete selection produced by the panel's ALL action.
        listOf(root.id, torso.id, arm.id, hand.id).forEach {
            assertTrue(session.toggleJointSelection(it))
        }
        assertEquals(4, session.selectedJointIds().size)
        assertTrue(session.mirrorSelectedJointSubtrees(session.selectedJointIds(), centerX = 0f))

        val updated = session.snapshot()!!
        assertEquals(8, updated.joints.size)
        val mirroredRoot = updated.joints.single { it.name == "Root Joint Mirror" }
        val mirroredTorso = updated.joints.single { it.name == "Torso Mirror" }
        val mirroredArm = updated.joints.single { it.name == "Left Arm Mirror" }
        val mirroredHand = updated.joints.single { it.name == "Left Hand Mirror" }
        assertEquals(RigJointRole.ROOT, mirroredRoot.role)
        assertNull(mirroredRoot.parentJointId)
        assertEquals(mirroredRoot.id, mirroredTorso.parentJointId)
        assertEquals(mirroredTorso.id, mirroredArm.parentJointId)
        assertEquals(mirroredArm.id, mirroredHand.parentJointId)
        assertEquals(-root.position.x, mirroredRoot.position.x, 0.0001f)
        assertEquals(root.position.y, mirroredRoot.position.y, 0.0001f)
        assertEquals(root.position.z, mirroredRoot.position.z, 0.0001f)
        assertEquals(-torso.position.x, mirroredTorso.position.x, 0.0001f)
        assertEquals(torso.position.y, mirroredTorso.position.y, 0.0001f)
        assertEquals(torso.position.z, mirroredTorso.position.z, 0.0001f)
        assertEquals(-arm.position.x, mirroredArm.position.x, 0.0001f)
        assertEquals(arm.position.y, mirroredArm.position.y, 0.0001f)
        assertEquals(arm.position.z, mirroredArm.position.z, 0.0001f)
        assertEquals(-hand.position.x, mirroredHand.position.x, 0.0001f)
        assertEquals(hand.position.y, mirroredHand.position.y, 0.0001f)
        assertEquals(hand.position.z, mirroredHand.position.z, 0.0001f)
        assertEquals(root.position.x, updated.joints.single { it.id == root.id }.position.x, 0.0001f)
        assertEquals(root.position.y, updated.joints.single { it.id == root.id }.position.y, 0.0001f)
        assertEquals(root.position.z, updated.joints.single { it.id == root.id }.position.z, 0.0001f)
        assertEquals(hand.position, updated.joints.single { it.id == hand.id }.position)
        assertEquals(mirroredHand.id, updated.ikHandles.single { it.name.endsWith("Mirror") }.targetJointId)
        assertEquals(-2.5f, updated.ikHandles.single { it.name.endsWith("Mirror") }.position.x, 0.0001f)
        assertEquals(2f, updated.ikHandles.single { it.name.endsWith("Mirror") }.position.y, 0.0001f)
        assertEquals(0f, updated.ikHandles.single { it.name.endsWith("Mirror") }.position.z, 0.0001f)
        assertEquals(mirroredHand.id, updated.poleTargets.single { it.name.endsWith("Mirror") }.targetJointId)
        assertEquals(-2f, updated.poleTargets.single { it.name.endsWith("Mirror") }.position.x, 0.0001f)
        assertEquals(3f, updated.poleTargets.single { it.name.endsWith("Mirror") }.position.y, 0.0001f)
        assertEquals(0f, updated.poleTargets.single { it.name.endsWith("Mirror") }.position.z, 0.0001f)
        assertEquals(4, session.selectedJointIds().size)
        assertTrue(updated.isValid())
    }

    @Test
    fun linkedRigWorldTransformMovesBonesAndIndependentControlsTogether() {
        val rig = rigWithHandle().copy(sceneObjectParentId = "shape-parent")
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))

        assertTrue(session.transformWorldPositions { position ->
            Vector3(position.x + 3f, position.y + 2f, position.z - 1f)
        })
        val updated = session.snapshot()!!
        assertEquals("shape-parent", updated.sceneObjectParentId)
        rig.joints.forEach { original ->
            val moved = updated.joints.single { it.id == original.id }
            assertEquals(Vector3(original.position.x + 3f, original.position.y + 2f, original.position.z - 1f), moved.position)
        }
        rig.ikHandles.forEach { original ->
            val moved = updated.ikHandles.single { it.id == original.id }
            assertEquals(Vector3(original.position.x + 3f, original.position.y + 2f, original.position.z - 1f), moved.position)
        }
    }

    @Test
    fun deletingOnlyEndBoneRemovesItsNowInvalidIkTargetWithoutDeletingRoot() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Only Bone")!!
            .let { it.createIkHandle(Vector3(1f, 1f, 0f))!! }
        val onlyBone = rig.joints.single { it.role == RigJointRole.END }
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))

        assertTrue(session.deleteJoint(onlyBone.id))
        val updated = session.snapshot()!!
        assertEquals(1, updated.joints.size)
        assertEquals(rig.rootJoint!!.id, updated.rootJoint!!.id)
        assertTrue(updated.ikHandles.isEmpty())
        assertTrue(updated.isValid())
    }

    @Test
    fun boneMultiSelectionCanBeToggledAndSelectingControlClearsIt() {
        val rig = rigWithHandle()
        val middle = rig.joints.single { it.role == RigJointRole.END }
        val extended = rig.appendJoint(Vector3(0f, 2f, 0f))!!
        val end = extended.endJoints.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(extended))

        assertTrue(session.toggleJointSelection(middle.id))
        assertTrue(session.toggleJointSelection(end.id))
        assertEquals(listOf(middle.id, end.id), session.selectedJointIds())
        assertEquals(end.id, session.selectedId())

        assertTrue(session.toggleJointSelection(middle.id))
        assertEquals(listOf(end.id), session.selectedJointIds())
        assertTrue(session.select(extended.ikHandles.single().id))
        assertTrue(session.selectedJointIds().isEmpty())
    }

    @Test
    fun rootLockTargetsTheSelectedIndependentRootBranch() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Torso")!!
            .addRootJoint(Vector3(2f, 0f, 0f), "Shoulder Root")!!
        val shoulderRoot = rig.rootJoints.single { it.name == "Shoulder Root" }
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        assertTrue(session.select(shoulderRoot.id))

        assertTrue(session.toggleRootLock())
        val updated = session.snapshot()!!
        assertTrue(updated.rootJoints.single { it.name == "Root Joint" }.locked)
        assertFalse(updated.rootJoints.single { it.name == "Shoulder Root" }.locked)
    }


    @Test
    fun independentRootBonesCanBeMultiSelectedForShapeAttachment() {
        val first = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val rig = first.addRootJoint(Vector3(2f, 0f, 0f), "Root 2")!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val roots = rig.rootJoints
        assertTrue(session.toggleJointSelection(roots[0].id))
        assertTrue(session.toggleJointSelection(roots[1].id))
        assertEquals(listOf(roots[0].id, roots[1].id), session.selectedJointIds())
        assertEquals(roots[1].id, session.selectedId())
    }


    @Test
    fun deletingRootPreservesChildrenAsIndependentRootBones() {
        val original = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Child")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Grandchild")!!
        val rootId = original.rootJoint!!.id
        val childId = original.joints[1].id
        val session = ManualRigSession()
        assertTrue(session.setRig(original))
        assertTrue(session.select(rootId))

        assertTrue(session.deleteJoint(rootId))

        val updated = session.snapshot()!!
        val promoted = updated.joints.first { it.id == childId }
        assertEquals(RigJointRole.ROOT, promoted.role)
        assertNull(promoted.parentJointId)
        assertTrue(promoted.locked)
        assertEquals(childId, updated.joints.last().parentJointId)
        assertTrue(updated.isValid())
    }


    @Test
    fun boneHandleFollowsSourceJointUntilFirstDrag() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val source = base.endJoints.single()
        val rig = base.createBoneHandleForJoint(source.id, Vector3(0.4f, 1f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))

        assertTrue(session.moveJoint(source.id, Vector3(0f, 2f, 0f)))

        val followed = session.snapshot()!!.boneHandles.single()
        assertTrue(followed.followsSource)
        assertEquals(Vector3(0.4f, 2f, 0f), followed.position)
    }

    @Test
    fun firstBoneHandleDragDetachesItFromSourceJoint() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val source = base.endJoints.single()
        val rig = base.createBoneHandleForJoint(source.id, Vector3(0.4f, 1f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val handle = rig.boneHandles.single()
        val draggedPosition = Vector3(0.8f, 0.8f, 0f)

        assertTrue(session.moveBoneHandle(handle.id, draggedPosition))
        val detached = session.snapshot()!!.boneHandles.single()
        assertFalse(detached.followsSource)
        assertEquals(draggedPosition, detached.position)

        assertTrue(session.moveJoint(rig.rootJoint!!.id, Vector3(2f, 0f, 0f)))
        val afterSourceMove = session.snapshot()!!.boneHandles.single()
        assertFalse(afterSourceMove.followsSource)
        assertEquals(draggedPosition, afterSourceMove.position)
    }

    @Test
    fun followingBoneHandleKeepsItsOffsetWhenTheWholeRigIsRotatedAndTranslated() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "UpperArm")!!
        val source = base.endJoints.single()
        val rig = base.createBoneHandleForJoint(source.id, Vector3(0.3f, 1f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))

        assertTrue(session.transformWorldPositions { position ->
            Vector3(-position.y + 5f, position.x + 2f, position.z)
        })

        val updated = session.snapshot()!!
        val movedSource = updated.joints.single { it.id == source.id }
        val handle = updated.boneHandles.single()
        assertTrue(handle.followsSource)
        assertEquals(Vector3(4f, 2f, 0f), movedSource.position)
        assertEquals(Vector3(4f, 2.3f, 0f), handle.position)
        assertEquals(0f, handle.sourceOffset.x, 0.0001f)
        assertEquals(0.3f, handle.sourceOffset.y, 0.0001f)
        assertEquals(0f, handle.sourceOffset.z, 0.0001f)
    }

    @Test
    fun rotatingBoneHandleUsesHandleIdAndRotatesOnlyItsDescendantBranch() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Arm")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Forearm")!!
        val root = base.rootJoint!!
        val source = base.joints.single { it.name == "Upper Arm" }
        val forearm = base.joints.single { it.name == "Forearm" }
        val rig = base.createBoneHandleForJoint(
            source.id, Vector3(0.35f, 1f, 0f), "Upper Arm Handle"
        )!!
        val handle = rig.boneHandles.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))

        assertTrue(session.rotateBoneHandle(handle.id, 0f, 0f, 1f, 90f))

        val updated = session.snapshot()!!
        val updatedRoot = updated.joints.single { it.id == root.id }
        val updatedSource = updated.joints.single { it.id == source.id }
        val updatedForearm = updated.joints.single { it.id == forearm.id }
        assertEquals(root.position, updatedRoot.position)
        assertEquals(source.position, updatedSource.position)
        assertEquals(-1f, updatedForearm.position.x, 0.0001f)
        assertEquals(1f, updatedForearm.position.y, 0.0001f)
        assertEquals(1f, kotlin.math.hypot(
            updatedForearm.position.x - updatedSource.position.x,
            updatedForearm.position.y - updatedSource.position.y
        ), 0.0001f)
        assertEquals(Vector3(0.35f, 1f, 0f), updated.boneHandles.single().position)
        assertTrue(updated.isValid())
    }

    @Test
    fun boneHandleCannotMoveOrRotateALockedSourceBone() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Arm")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Forearm")!!
        val source = base.joints.single { it.name == "Upper Arm" }
        val lockedBase = base.copy(joints = base.joints.map {
            if (it.id == source.id) it.copy(locked = true) else it
        })
        val rig = lockedBase.createBoneHandleForJoint(
            source.id, Vector3(0.35f, 1f, 0f), "Upper Arm Handle"
        )!!
        val handle = rig.boneHandles.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))

        assertFalse(session.moveBoneHandle(handle.id, Vector3(1f, 1f, 0f)))
        assertFalse(session.rotateBoneHandle(handle.id, 0f, 0f, 1f, 90f))

        val updated = session.snapshot()!!
        assertEquals(source.position, updated.joints.single { it.id == source.id }.position)
        assertEquals(base.joints.single { it.name == "Forearm" }.position,
            updated.joints.single { it.name == "Forearm" }.position)
        assertTrue(updated.joints.single { it.id == source.id }.locked)
        assertTrue(updated.isValid())
    }


    @Test
    fun resetRestoresCapturedPoseAfterManualMovementAndSolverUpdates() {
        val initial = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(initial))
        val middle = initial.joints.single { it.parentJointId == initial.rootJoint!!.id }

        assertTrue(session.moveJoint(middle.id, Vector3(1f, 1f, 0f)))
        val moved = session.snapshot()!!
        assertTrue(session.setRig(moved))
        assertEquals(Vector3(1f, 1f, 0f), session.snapshot()!!.joints.single { it.id == middle.id }.position)

        assertTrue(session.resetToRestPose())
        assertEquals(initial.joints, session.snapshot()!!.joints)
        assertTrue(session.snapshot()!!.isValid())
    }

    @Test
    fun resetRestoresIkControlPositionsAndRejectsMissingSnapshot() {
        val initial = rigWithHandle()
        val session = ManualRigSession()
        assertFalse(session.resetToRestPose())
        assertTrue(session.setRig(initial))
        val handle = initial.ikHandles.single()
        assertTrue(session.moveIkHandle(handle.id, Vector3(4f, 5f, 6f)))
        assertEquals(Vector3(4f, 5f, 6f), session.snapshot()!!.ikHandles.single().position)

        assertTrue(session.resetToRestPose())
        assertEquals(initial.ikHandles, session.snapshot()!!.ikHandles)
        assertEquals(initial.joints, session.snapshot()!!.joints)
        assertTrue(session.snapshot()!!.isValid())
    }


    @Test
    fun movingPoleTargetChangesOnlyPoleControlPosition() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!
        val endpoint = base.endJoints.single()
        val rig = base.createPoleTargetForJoint(endpoint.id, Vector3(0f, 1f, 0.5f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val pole = rig.poleTargets.single()
        val target = Vector3(0.5f, 1.2f, 0.8f)

        assertTrue(session.movePoleTarget(pole.id, target))

        val updated = session.snapshot()!!
        assertEquals(target, updated.poleTargets.single().position)
        assertEquals(rig.joints, updated.joints)
        assertFalse(session.movePoleTarget("missing-pole", target))
        assertFalse(session.movePoleTarget(pole.id, Vector3(Float.NaN, 0f, 0f)))
        assertTrue(updated.isValid())
    }


    @Test
    fun resetPosePreservesBonesAddedAfterRestPoseWasCaptured() {
        val initial = rigWithHandle()
        val session = ManualRigSession()
        assertTrue(session.setRig(initial))
        val extended = initial.appendJoint(Vector3(0f, 2f, 0f), "New Bone")!!
        assertTrue(session.setRig(extended))
        val newJointId = extended.joints.single { it.name == "New Bone" }.id
        val moved = extended.joints.single { it.id == initial.endJoints.single().id }
        assertTrue(session.moveJoint(moved.id, Vector3(1f, 1f, 0f)))

        assertTrue(session.resetToRestPose())

        val restored = session.snapshot()!!
        assertTrue(restored.joints.any { it.id == newJointId })
        assertEquals(extended.ikHandles.single().targetJointId, restored.ikHandles.single().targetJointId)
        val restoredParent = restored.joints.single { it.id == moved.id }
        val restoredNewBone = restored.joints.single { it.id == newJointId }
        val segmentLength = kotlin.math.sqrt(
            (restoredNewBone.position.x - restoredParent.position.x).let { it * it } +
                (restoredNewBone.position.y - restoredParent.position.y).let { it * it } +
                (restoredNewBone.position.z - restoredParent.position.z).let { it * it }
        )
        assertEquals(1f, segmentLength, 0.0001f)
        assertTrue(restored.isValid())
    }

    @Test
    fun liveMirrorReflectsEditedBoneBranchAcrossLocalXAndPreservesLocks() {
        val base = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(-1f, 1f, 0f), "Left Arm")!!
            .appendJoint(Vector3(-2f, 1f, 0f), "Left Hand")!!
        val root = base.rootJoint!!
        val arm = base.joints.single { it.name == "Left Arm" }
        val hand = base.joints.single { it.name == "Left Hand" }
        val session = ManualRigSession()
        assertTrue(session.setRig(base))
        assertTrue(session.mirrorSelectedJointSubtrees(listOf(arm.id), centerX = 0f))
        val mirroredArm = session.snapshot()!!.joints.single { it.name == "Left Arm Mirror" }
        val mirroredHand = session.snapshot()!!.joints.single { it.name == "Left Hand Mirror" }
        assertTrue(session.setLiveMirrorEnabled(true, centerX = 0f))

        assertTrue(session.moveJoint(arm.id, Vector3(-3f, 2f, 0f)))

        val updated = session.snapshot()!!
        val movedArm = updated.joints.single { it.id == arm.id }
        val movedHand = updated.joints.single { it.id == hand.id }
        val reflectedArm = updated.joints.single { it.id == mirroredArm.id }
        val reflectedHand = updated.joints.single { it.id == mirroredHand.id }
        assertEquals(3f, reflectedArm.position.x, 0.0001f)
        assertEquals(2f, reflectedArm.position.y, 0.0001f)
        assertEquals(4f, reflectedHand.position.x, 0.0001f)
        assertEquals(2f, reflectedHand.position.y, 0.0001f)
        assertEquals(-3f, movedArm.position.x, 0.0001f)
        assertEquals(-4f, movedHand.position.x, 0.0001f)
        assertEquals(root.id, reflectedArm.parentJointId)
        assertTrue(updated.isValid())
    }

    @Test
    fun boneEditTransactionCanUndoAndRedoWithoutReplacingRigIdentity() {
        val base = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Arm")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Hand")!!
        val session = ManualRigSession()
        assertTrue(session.setRig(base))
        val arm = base.joints.single { it.name == "Arm" }
        val original = session.snapshot()!!

        assertTrue(session.beginEditTransaction())
        assertTrue(session.moveJoint(arm.id, Vector3(1f, 1f, 0f)))
        assertTrue(session.commitEditTransaction())
        assertEquals(1f, session.snapshot()!!.joints.single { it.id == arm.id }.position.x, 0.0001f)

        assertTrue(session.undoEdit())
        assertEquals(original.joints, session.snapshot()!!.joints)
        assertEquals(base.id, session.snapshot()!!.id)

        assertTrue(session.redoEdit())
        assertEquals(1f, session.snapshot()!!.joints.single { it.id == arm.id }.position.x, 0.0001f)
        assertTrue(session.undoEdit())
    }


    @Test
    fun jointHingeLimitsClampRotationAndPreserveLockedAxes() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Elbow")!!
        val joint = rig.endJoints.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        assertTrue(session.setJointConstraints(joint.id, RigJointConstraints.hingeZ(-75f, 110f)))

        assertTrue(session.setJointTransform(
            joint.id, joint.position, Vector3(45f, 30f, 160f), joint.scale
        ))

        val updated = session.snapshot()!!.joints.single { it.id == joint.id }
        assertEquals(0f, updated.rotation.x, 0.0001f)
        assertEquals(0f, updated.rotation.y, 0.0001f)
        assertEquals(110f, updated.rotation.z, 0.0001f)
        assertTrue(session.snapshot()!!.isValid())
    }

    @Test
    fun ballJointLimitsClampEachRotationAxis() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Shoulder")!!
        val joint = rig.endJoints.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        assertTrue(session.setJointConstraints(joint.id, RigJointConstraints.ballJoint(60f)))

        assertTrue(session.setJointTransform(
            joint.id, joint.position, Vector3(95f, -80f, 25f), joint.scale
        ))

        val rotation = session.snapshot()!!.joints.single { it.id == joint.id }.rotation
        assertEquals(60f, rotation.x, 0.0001f)
        assertEquals(-60f, rotation.y, 0.0001f)
        assertEquals(25f, rotation.z, 0.0001f)
    }

    @Test
    fun invalidJointLimitsAreRejectedWithoutChangingRig() {
        val rig = rigWithHandle()
        val joint = rig.endJoints.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val invalid = RigJointConstraints(
            enabled = true,
            minimumDegrees = Vector3(20f, -10f, -10f),
            maximumDegrees = Vector3(-20f, 10f, 10f)
        )

        assertFalse(session.setJointConstraints(joint.id, invalid))
        assertEquals(rig, session.snapshot())
    }



    @Test
    fun directBoneRotationGestureAlsoHonorsJointLimits() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "UpperArm")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Forearm")!!
        val upperArm = rig.joints.single { it.name == "UpperArm" }
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        assertTrue(session.setJointConstraints(upperArm.id, RigJointConstraints.hingeZ(-45f, 70f)))

        assertTrue(session.rotateJoint(upperArm.id, 0f, 0f, 1f, 120f))

        val updated = session.snapshot()!!
        assertEquals(70f, updated.joints.single { it.id == upperArm.id }.rotation.z, 0.0001f)
        assertTrue(updated.isValid())
    }




    @Test
    fun viewportPlacementCanCreateAnArbitraryChildAndBranchFromAnExistingBone() {
        val root = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val spine = root.appendJointTo(root.rootJoint!!.id, Vector3(0f, 1f, 0f), "Spine")!!
        val chest = spine.joints.single { it.name == "Spine" }
        val leftArm = spine.appendJointTo(chest.id, Vector3(-1f, 1.5f, 0f), "Left Arm")!!
        val rightArm = leftArm.appendJointTo(chest.id, Vector3(1f, 1.5f, 0f), "Right Arm")!!

        assertTrue(rightArm.isValid())
        assertEquals(RigJointRole.MIDDLE, rightArm.joints.single { it.id == chest.id }.role)
        assertEquals(chest.id, rightArm.joints.single { it.name == "Left Arm" }.parentJointId)
        assertEquals(chest.id, rightArm.joints.single { it.name == "Right Arm" }.parentJointId)
        assertEquals(setOf("Left Arm", "Right Arm"), rightArm.endJoints.map { it.name }.toSet())
    }

    @Test
    fun addingViewportPlacedBoneIsOneUndoableAndRedoableEdit() {
        val initial = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f), "Root Child")!!
        val parent = initial.endJoints.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(initial))

        assertTrue(session.beginEditTransaction())
        val placed = initial.appendJointTo(parent.id, Vector3(0.75f, 1.6f, 0.25f), "Placed Bone")!!
        assertTrue(session.setRig(placed))
        assertTrue(session.commitEditTransaction())

        assertTrue(session.undoEdit())
        assertEquals(initial, session.snapshot())
        assertTrue(session.redoEdit())
        assertEquals(placed, session.snapshot())
    }

    @Test
    fun hierarchyDuplicateCopiesOnlySelectedSubtreeWithFreshIdsAndUndo() {
        val original = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Spine")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Head")!!
        val spine = original.joints.single { it.name == "Spine" }
        val session = ManualRigSession()
        assertTrue(session.setRig(original))
        assertTrue(session.beginEditTransaction())
        assertTrue(session.duplicateJointSubtree(spine.id))
        assertTrue(session.commitEditTransaction())

        val duplicated = session.snapshot()!!
        assertEquals(5, duplicated.joints.size)
        val copySpine = duplicated.joints.single { it.name == "Spine Copy" }
        val copyHead = duplicated.joints.single { it.name == "Head Copy" }
        assertTrue(spine.id != copySpine.id)
        assertEquals(copySpine.id, copyHead.parentJointId)
        assertEquals(spine.parentJointId, copySpine.parentJointId)
        assertTrue(duplicated.isValid())
        assertTrue(session.undoEdit())
        assertEquals(original, session.snapshot())
    }

    @Test
    fun hierarchyDeleteBranchRemovesDescendantsAndTheirControlsAtomically() {
        val original = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Torso")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Head")!!
        val torso = original.joints.single { it.name == "Torso" }
        val withBranch = original.appendJointTo(original.rootJoint!!.id, Vector3(1f, 0f, 0f), "Arm")!!
        val arm = withBranch.joints.single { it.name == "Arm" }
        val withHandle = withBranch.createBoneHandleForJoint(torso.id, Vector3(0.2f, 1f, 0f))!!
        val session = ManualRigSession()
        assertTrue(session.setRig(withHandle))
        assertTrue(session.beginEditTransaction())
        assertTrue(session.deleteJointSubtree(torso.id))
        assertTrue(session.commitEditTransaction())

        val remaining = session.snapshot()!!
        assertFalse(remaining.joints.any { it.name == "Torso" || it.name == "Head" })
        assertTrue(remaining.joints.any { it.id == arm.id })
        assertTrue(remaining.boneHandles.isEmpty())
        assertTrue(remaining.isValid())
        assertTrue(session.undoEdit())
        assertEquals(withHandle, session.snapshot())
    }

    @Test
    fun customJointLimitsClampEachAxisAndRespectIndividualAxisLocks() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Custom Joint")!!
        val joint = rig.endJoints.single()
        val session = ManualRigSession()
        assertTrue(session.setRig(rig))
        val constraints = RigJointConstraints(
            enabled = true,
            minimumDegrees = Vector3(-15f, -10f, -30f),
            maximumDegrees = Vector3(20f, 10f, 45f),
            lockX = true,
            lockY = false,
            lockZ = false
        )

        assertTrue(session.setJointConstraints(joint.id, constraints))
        assertTrue(session.setJointTransform(
            joint.id, joint.position, Vector3(50f, 25f, -90f), joint.scale
        ))

        val updated = session.snapshot()!!.joints.single { it.id == joint.id }
        assertEquals(0f, updated.rotation.x, 0.0001f)
        assertEquals(10f, updated.rotation.y, 0.0001f)
        assertEquals(-30f, updated.rotation.z, 0.0001f)
        assertTrue(updated.constraints.lockX)
        assertTrue(updated.constraints.isValid())
    }

    @Test
    fun poseModeKeepsRestSnapshotAndSelectedBoneResetIsUndoable() {
        val initial = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f), "Upper Arm")!!
            .appendJoint(Vector3(0f, 2f, 0f), "Forearm")!!
        val session = ManualRigSession()
        assertTrue(session.setRig(initial))
        val upperArm = initial.joints.single { it.name == "Upper Arm" }
        val forearm = initial.joints.single { it.name == "Forearm" }

        assertTrue(session.setPoseMode(true))
        assertTrue(session.isPoseMode())
        assertTrue(session.setJointTransform(
            upperArm.id, Vector3(0f, 1f, 0f), Vector3(0f, 0f, 45f), Vector3(1f, 1f, 1f)
        ))
        val posed = session.snapshot()!!
        assertEquals(Vector3(0f, 0f, 45f), posed.joints.single { it.id == upperArm.id }.rotation)
        assertTrue(posed.joints.single { it.id == forearm.id }.position != forearm.position)

        assertTrue(session.resetSelectedJointToRestPose(upperArm.id))
        val reset = session.snapshot()!!
        assertEquals(upperArm.rotation, reset.joints.single { it.id == upperArm.id }.rotation)
        assertEquals(forearm.position, reset.joints.single { it.id == forearm.id }.position)
        assertTrue(session.isPoseMode())

        assertTrue(session.undoEdit())
        assertEquals(Vector3(0f, 0f, 45f), session.snapshot()!!.joints.single { it.id == upperArm.id }.rotation)
        assertTrue(session.redoEdit())
        assertEquals(upperArm.rotation, session.snapshot()!!.joints.single { it.id == upperArm.id }.rotation)
        assertTrue(session.snapshot()!!.isValid())
    }

    @Test
    fun switchingOutOfPoseModePreservesCurrentPoseAndRigIdentityChangeReturnsToEditMode() {
        val first = ManualRig.create(Vector3())!!.appendJoint(Vector3(0f, 1f, 0f), "Bone")!!
        val session = ManualRigSession()
        assertTrue(session.setRig(first))
        assertTrue(session.setPoseMode(true))
        val bone = first.joints.single { it.name == "Bone" }
        assertTrue(session.setJointTransform(
            bone.id, bone.position, Vector3(0f, 0f, 30f), bone.scale
        ))
        assertTrue(session.setPoseMode(false))
        assertFalse(session.isPoseMode())
        assertEquals(Vector3(0f, 0f, 30f), session.snapshot()!!.joints.single { it.id == bone.id }.rotation)

        val second = ManualRig.create(Vector3(2f, 0f, 0f))!!
        assertTrue(session.setRig(second))
        assertFalse(session.isPoseMode())
    }

}
