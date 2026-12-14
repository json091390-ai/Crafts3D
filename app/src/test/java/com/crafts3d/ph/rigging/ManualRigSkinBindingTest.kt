package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualRigSkinBindingTest {
    @Test
    fun rotatesMeshVerticesWithTheirBoundBoneFromRestPose() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val binding = ManualRigSkinBinding.create(
            objectId = "mesh-1",
            positions = listOf(0f, 1f, 0f, 0f, 2f, 0f),
            rig = rig
        )
        assertNotNull(binding)

        val current = mapOf(
            rig.joints[0].id to Vector3(0f, 0f, 0f),
            rig.joints[1].id to Vector3(1f, 0f, 0f)
        )
        val deformed = binding!!.deform(current)

        assertNotNull(deformed)
        assertEquals(1f, deformed!![0], 0.0001f)
        assertEquals(0f, deformed[1], 0.0001f)
        assertEquals(2f, deformed[3], 0.0001f)
        assertEquals(0f, deformed[4], 0.0001f)
        assertEquals(listOf(0f, 1f, 0f, 0f, 2f, 0f), binding.originalMesh())
    }

    @Test
    fun alwaysDeformsFromOriginalMeshRatherThanAccumulatingPreviousResult() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val binding = ManualRigSkinBinding.create("mesh", listOf(0f, 1f, 0f), rig)!!
        val current = mapOf(
            rig.joints[0].id to Vector3(0f, 0f, 0f),
            rig.joints[1].id to Vector3(1f, 0f, 0f)
        )

        val first = binding.deform(current)
        val second = binding.deform(current)

        assertEquals(first, second)
    }

    @Test
    fun rejectsMeshWithoutTriangleTriplesOrRigWithoutBone() {
        val rootOnly = ManualRig.create(Vector3())!!
        assertNull(ManualRigSkinBinding.create("mesh", listOf(0f, 0f), rootOnly))
        assertNull(ManualRigSkinBinding.create("mesh", listOf(0f, 0f, 0f), rootOnly))
    }

    @Test
    fun preservesFiniteOutputForValidChain() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val binding = ManualRigSkinBinding.create("mesh", listOf(0.2f, 0.5f, 0f), rig)!!
        val output = binding.deform(mapOf(
            rig.joints[0].id to Vector3(0f, 0f, 0f),
            rig.joints[1].id to Vector3(0f, 0f, 1f)
        ))
        assertNotNull(output)
        assertTrue(output!!.all { it.isFinite() })
    }
}
