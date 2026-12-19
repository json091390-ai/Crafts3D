package com.crafts3d.ph.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManualBoneEditingTest {
    private fun matrix(x: Float = 0f, y: Float = 0f, z: Float = 0f): List<Float> =
        List(16) { index ->
            when (index) {
                0, 5, 10, 15 -> 1f
                12 -> x
                13 -> y
                14 -> z
                else -> 0f
            }
        }

    private fun rigWithBones(): Pair<SceneManager, SceneObject> {
        val scene = SceneManager()
        val rig = scene.addGroup("Manual Rig") ?: error("Rig group unavailable")
        val bones = listOf(
            SkeletonBoneState("Root A", 0, null, null, matrix(1f, 0f), matrix(1f, 0f)),
            SkeletonBoneState("Root B", 1, null, null, matrix(5f, 0f), matrix(5f, 0f)),
            SkeletonBoneState("Child", 2, 0, null, matrix(0f, 2f), matrix(0f, 2f))
        )
        assertTrue(scene.setSkeletonBones(rig.id, bones))
        return scene to rig
    }

    @Test
    fun addManualBoneCreatesValidNonSkinJointChildAndHonorsLockedParent() {
        val (scene, rig) = rigWithBones()
        val added = scene.addManualBone(rig.id, "Hand Helper", 2, Vector3(0f, 0.5f, 0f))
        assertNotNull(added)
        val bone = scene.getObject(rig.id)!!.skeletonBones.first { it.nodeIndex == added }
        assertEquals("Hand Helper", bone.name)
        assertEquals(2, bone.parentNodeIndex)
        assertNull(bone.jointIndex)
        assertEquals(0.5f, bone.poseLocalMatrix[13], 0.0001f)
        assertTrue(bone.isValid())

        assertTrue(scene.toggleBoneLock(rig.id, 2))
        assertNull(scene.addManualBone(rig.id, "Blocked", 2))
    }

    @Test
    fun reparentPreservesBindAndPoseWorldPositionsAndRejectsCycles() {
        val (scene, rig) = rigWithBones()
        assertTrue(scene.setBoneParent(rig.id, 2, 1))
        val updated = scene.getObject(rig.id)!!.skeletonBones.associateBy { it.nodeIndex }
        val child = updated.getValue(2)
        assertEquals(1, child.parentNodeIndex)
        // Root B is at X=5; preserving Child's original world X=1 requires local X=-4.
        assertEquals(-4f, child.poseLocalMatrix[12], 0.0001f)
        assertEquals(-4f, child.bindLocalMatrix[12], 0.0001f)
        assertEquals(2f, child.poseLocalMatrix[13], 0.0001f)
        assertFalse("A parent cannot be made a descendant of its own child", scene.setBoneParent(rig.id, 1, 2))
        assertEquals(1, scene.getObject(rig.id)!!.skeletonBones.first { it.nodeIndex == 2 }.parentNodeIndex)
    }

    @Test
    fun lockedBoneCannotBeReparented() {
        val (scene, rig) = rigWithBones()
        assertTrue(scene.toggleBoneLock(rig.id, 2))
        assertFalse(scene.setBoneParent(rig.id, 2, 1))
        assertEquals(0, scene.getObject(rig.id)!!.skeletonBones.first { it.nodeIndex == 2 }.parentNodeIndex)
    }
}
