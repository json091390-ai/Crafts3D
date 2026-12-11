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

    @Test fun fabrikStretchesTowardUnreachableTargetWithoutMovingRoot() {
        val chain = listOf(Vector3(0f, 0f, 0f), Vector3(0f, 1f, 0f))
        val solved = IkFabrikSolver.solve(chain, Vector3(3f, 0f, 0f))
        assertEquals(chain.first(), solved.first())
        assertEquals(1f, distance(solved[0], solved[1]), 0.002f)
        assertTrue(solved.last().x > 0.99f)
    }

    private fun distance(a: Vector3, b: Vector3): Float {
        val x = a.x - b.x; val y = a.y - b.y; val z = a.z - b.z
        return kotlin.math.sqrt(x*x + y*y + z*z)
    }
}
