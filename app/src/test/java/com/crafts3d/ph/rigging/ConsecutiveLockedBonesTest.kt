package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class ConsecutiveLockedBonesTest {
    private fun distance(a: Vector3, b: Vector3): Float {
        val x = a.x - b.x
        val y = a.y - b.y
        val z = a.z - b.z
        return sqrt(x * x + y * y + z * z)
    }

    private fun bindMatrix(position: Vector3): List<Float> = listOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        position.x, position.y, position.z, 1f
    )

    private fun rigWithConsecutiveLocks(lockCount: Int): ManualRig {
        require(lockCount >= 2)
        var rig = ManualRig.create(Vector3(0f, 2f, 0f), "Imported Root")!!
        var parentId = rig.rootJoint!!.id
        val lockedIds = mutableListOf<String>()
        repeat(lockCount) { index ->
            val jointRig = rig.appendJointTo(
                parentId,
                Vector3(0f, 1.6f - index * 0.4f, 0f),
                "Locked Connector $index"
            )!!
            rig = jointRig
            val joint = rig.joints.single { it.name == "Locked Connector $index" }
            lockedIds += joint.id
            parentId = joint.id
        }
        val movableRig = rig.appendJointTo(parentId, Vector3(0f, -0.2f, 0.15f), "Movable Limb")!!
        val movable = movableRig.joints.single { it.name == "Movable Limb" }
        val endRig = movableRig.appendJointTo(
            movable.id, Vector3(0f, -0.9f, 0.25f), "Foot"
        )!!
        val imported = endRig.copy(joints = endRig.joints.map { joint ->
            joint.copy(
                locked = joint.id in lockedIds || joint.role == RigJointRole.ROOT,
                rotation = if (joint.id in lockedIds) Vector3(12f, 23f, 34f) else joint.rotation,
                scale = if (joint.id in lockedIds) Vector3(1.1f, 0.9f, 1.2f) else joint.scale,
                bindWorldMatrix = bindMatrix(joint.position),
                bindPoseMatrix = bindMatrix(joint.position)
            )
        })
        return imported
    }

    @Test
    fun twoOrMoreConsecutiveLockedBonesRemainImmutableWhileUnlockedDescendantsSolve() {
        listOf(2, 3).forEach { lockCount ->
            val rig = rigWithConsecutiveLocks(lockCount)
            val lockedBefore = rig.joints.filter { it.locked }.associateBy { it.id }
            val movableBefore = rig.joints.single { it.name == "Movable Limb" }
            val footBefore = rig.joints.single { it.name == "Foot" }
            val target = Vector3(
                footBefore.position.x + 0.3f,
                footBefore.position.y + 0.2f,
                footBefore.position.z + 0.1f
            )

            val result = ManualRigSolver.solveToTarget(rig, footBefore.id, target)

            assertNotNull("IK should continue below $lockCount consecutive locked bones", result)
            val solved = result!!.rig
            lockedBefore.forEach { (id, original) ->
                assertEquals("locked joint record must remain unchanged: ${original.name}", original,
                    solved.joints.single { it.id == id })
            }
            val movableAfter = solved.joints.single { it.id == movableBefore.id }
            val footAfter = solved.joints.single { it.id == footBefore.id }
            assertTrue("unlocked descendant must remain solvable", distance(movableBefore.position, movableAfter.position) > 0.0001f ||
                distance(footBefore.position, footAfter.position) > 0.0001f)
            assertEquals(
                "the child socket must remain connected to the last locked bone",
                distance(lockedBefore.values.last().position, movableBefore.position),
                distance(lockedBefore.values.last().position, movableAfter.position),
                0.0005f
            )
            assertEquals(
                "the distal segment length must remain stable",
                distance(movableBefore.position, footBefore.position),
                distance(movableAfter.position, footAfter.position),
                0.0005f
            )
            assertEquals(rig.joints.map { it.parentJointId }, solved.joints.map { it.parentJointId })
            assertTrue(solved.isValid())
        }
    }
}
