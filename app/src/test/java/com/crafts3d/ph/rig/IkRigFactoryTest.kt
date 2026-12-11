package com.crafts3d.ph.rig

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IkRigFactoryTest {
    @Test fun humanoidTemplateCreatesConnectedNamedBonesForBothSides() {
        val rig = IkRigFactory.humanoid("character-1", Vector3(1f, 1f, 1f))
        assertEquals("character-1", rig.ownerId)
        assertTrue(rig.bones.any { it.name == "Head" })
        assertTrue(rig.bones.any { it.name == "UpperArm.L" })
        assertTrue(rig.bones.any { it.name == "UpperArm.R" })
        assertTrue(rig.bones.any { it.name == "Shin.L" })
        assertTrue(rig.bones.any { it.name == "Shin.R" })
        assertTrue(rig.bones.all { bone -> bone.parentId == null || rig.bones.any { parent -> parent.id == bone.parentId } })
    }

    @Test fun fabrikKeepsSegmentLengthsAndAnchorsRoot() {
        val chain = listOf(Vector3(0f, 0f, 0f), Vector3(0f, 1f, 0f), Vector3(0f, 2f, 0f))
        val solved = IkFabrikSolver.solve(chain, Vector3(1f, 1.2f, 0f))
        assertEquals(chain.first(), solved.first())
        assertEquals(1f, distance(solved[0], solved[1]), 0.002f)
        assertEquals(1f, distance(solved[1], solved[2]), 0.002f)
    }

    @Test fun fabrikUpdatesHumanoidArmChainWithoutChangingOtherBones() {
        val rig = IkRigFactory.humanoid("character-1", Vector3(1f, 1f, 1f))
        val originalLeg = rig.bones.first { it.id == "thigh_l" }
        val solved = IkRigFactory.solveChain(rig, "upper_arm_l", "hand_l", Vector3(0.55f, 0.08f, 0f))
        assertEquals(originalLeg, solved.bones.first { it.id == "thigh_l" })
        assertEquals(rig.bones.first { it.id == "upper_arm_l" }.head, solved.bones.first { it.id == "upper_arm_l" }.head)
        assertTrue(solved.bones.first { it.id == "hand_l" }.tail != rig.bones.first { it.id == "hand_l" }.tail)
    }

    @Test fun manualMirrorCopiesLeftBonesAcrossLocalXAndKeepsCenterlineBones() {
        val rig = IkRigFactory.humanoid("character-1", Vector3(1f, 1f, 1f))
        val mirrored = IkRigFactory.mirrorSide(rig, MirrorDirection.LEFT_TO_RIGHT)
        val left = mirrored.bones.first { it.id == "upper_arm_l" }
        val right = mirrored.bones.first { it.id == "upper_arm_r" }
        assertEquals(-left.head.x, right.head.x, 0.0001f)
        assertEquals(left.head.y, right.head.y, 0.0001f)
        assertEquals(left.tail.z, right.tail.z, 0.0001f)
        assertEquals("chest", right.parentId)
        assertEquals(rig.bones.first { it.id == "spine" }, mirrored.bones.first { it.id == "spine" })
    }

    @Test fun liveMirrorReflectsEditedBoneToOppositeSide() {
        val rig = IkRigFactory.humanoid("character-1", Vector3(1f, 1f, 1f))
        val edited = rig.bones.first { it.id == "upper_arm_l" }.copy(
            head = Vector3(0.2f, 0.3f, 0.1f),
            tail = Vector3(0.4f, 0.2f, 0.1f)
        )
        val mirrored = IkRigFactory.updateBone(rig, edited, liveMirror = true)
        val right = mirrored.bones.first { it.id == "upper_arm_r" }
        assertEquals(-edited.head.x, right.head.x, 0.0001f)
        assertEquals(edited.head.y, right.head.y, 0.0001f)
        assertEquals(-edited.tail.x, right.tail.x, 0.0001f)
        assertTrue(mirrored.liveMirror)
    }

    @Test fun fabrikStretchesTowardUnreachableTargetWithoutMovingRoot() {
        val chain = listOf(Vector3(0f, 0f, 0f), Vector3(0f, 1f, 0f))
        val solved = IkFabrikSolver.solve(chain, Vector3(3f, 0f, 0f))
        assertEquals(chain.first(), solved.first())
        assertEquals(1f, distance(solved[0], solved[1]), 0.002f)
        assertTrue(solved.last().x > 0.99f)
    }

    @Test fun ikHistoryUndoRedoRestoresImmutableRigSnapshotsAndClearsRedoOnNewEdit() {
        val initial = IkRigFactory.humanoid("character-1", Vector3(1f, 1f, 1f))
        val firstEdit = IkRigFactory.updateBone(
            initial,
            initial.bones.first { it.id == "upper_arm_l" }.copy(tail = Vector3(0.7f, 0.3f, 0f))
        )
        val secondEdit = IkRigFactory.updateBone(
            firstEdit,
            firstEdit.bones.first { it.id == "hand_l" }.copy(tail = Vector3(0.8f, 0.1f, 0f))
        )
        val history = IkRigHistory()
        history.record(initial, firstEdit)
        history.record(firstEdit, secondEdit)

        assertTrue(history.canUndo)
        assertEquals(firstEdit, history.undo())
        assertTrue(history.canRedo)
        assertEquals(secondEdit, history.redo())
        assertEquals(firstEdit, history.undo())

        val replacement = IkRigFactory.updateBone(
            firstEdit,
            firstEdit.bones.first { it.id == "hand_l" }.copy(tail = Vector3(0.9f, 0.2f, 0f))
        )
        history.record(firstEdit, replacement)
        assertTrue(!history.canRedo)
        // Undo returns the state before the replacement edit.
        assertEquals(firstEdit, history.undo())
        // The previous recorded edit returns to the original rig.
        assertEquals(initial, history.undo())
        assertTrue(!history.canUndo)
    }

    private fun distance(a: Vector3, b: Vector3): Float {
        val x = a.x - b.x; val y = a.y - b.y; val z = a.z - b.z
        return kotlin.math.sqrt(x*x + y*y + z*z)
    }
}
