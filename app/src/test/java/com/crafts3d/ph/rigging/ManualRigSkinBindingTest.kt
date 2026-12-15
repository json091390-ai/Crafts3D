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
    fun boneHandleIkMovementDeformsBoundMeshFromRestPose() {
        val base = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val first = base.appendJoint(Vector3(0f, 1f, 0f), "Upper Arm")!!
        val second = first.appendJoint(Vector3(0f, 2f, 0f), "Forearm")!!
        val end = second.appendJoint(Vector3(0f, 3f, 0f), "Hand")!!
        val withHandle = end.createBoneHandleForJoint(
            sourceJointId = end.joints.last().id,
            position = Vector3(0.45f, 3f, 0f),
            name = "LeftHandleBone"
        )!!
        val binding = ManualRigSkinBinding.create(
            objectId = "arm-mesh",
            positions = listOf(
                0.12f, 0.5f, 0f,
                0.12f, 1.5f, 0f,
                0.12f, 2.5f, 0f
            ),
            rig = withHandle
        )!!
        val originalMesh = binding.originalMesh()
        val session = ManualRigSession()
        assertTrue(session.setRig(withHandle))
        val handle = withHandle.boneHandles.single()

        assertTrue(session.moveBoneHandle(handle.id, Vector3(1f, 2f, 0f)))
        val solvedRig = session.snapshot()!!
        val currentPositions = solvedRig.joints.associate { it.id to it.position }
        val deformed = binding.deform(currentPositions)

        assertNotNull(deformed)
        assertEquals("Deformed mesh must retain the original vertex count", originalMesh.size, deformed!!.size)
        assertTrue(deformed.all { it.isFinite() })
        val movedVertexCount = originalMesh.indices.step(3).count { vertexStart ->
            val dx = deformed[vertexStart] - originalMesh[vertexStart]
            val dy = deformed[vertexStart + 1] - originalMesh[vertexStart + 1]
            val dz = deformed[vertexStart + 2] - originalMesh[vertexStart + 2]
            dx * dx + dy * dy + dz * dz > 1e-8f
        }
        assertTrue("Bone Handle IK must move at least one mesh vertex", movedVertexCount > 0)
        assertEquals("Skinning must not mutate the captured rest mesh", originalMesh, binding.originalMesh())
        assertTrue(solvedRig.isValid())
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

    @Test
    fun independentRootBoneControlsNearestMeshVertex() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val rootId = rig.rootJoint!!.id
        val binding = ManualRigSkinBinding.create(
            objectId = "plane",
            positions = listOf(0f, 0f, 0f),
            rig = rig,
            pointControlJointIds = listOf(rootId)
        )
        assertNotNull(binding)
        val deformed = binding!!.deform(mapOf(rootId to Vector3(0f, 1.5f, 0f)))
        assertNotNull(deformed)
        assertEquals(0f, deformed!![0], 0.0001f)
        assertEquals(1.5f, deformed[1], 0.0001f)
        assertEquals(0f, deformed[2], 0.0001f)
        assertEquals(listOf(0f, 0f, 0f), binding.originalMesh())
    }

    @Test
    fun multipleIndependentRootBonesCanDriveSeparateMeshVertices() {
        val first = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val rig = first.addRootJoint(Vector3(2f, 0f, 0f), "Root 2")!!
        val ids = rig.rootJoints.map { it.id }
        val binding = ManualRigSkinBinding.create(
            objectId = "plane",
            positions = listOf(0f, 0f, 0f, 2f, 0f, 0f),
            rig = rig,
            pointControlJointIds = ids
        )
        assertNotNull(binding)
        val moved = binding!!.deform(mapOf(
            ids[0] to Vector3(0f, 1f, 0f),
            ids[1] to Vector3(2f, 0f, 2f)
        ))
        assertNotNull(moved)
        assertEquals(1f, moved!![1], 0.0001f)
        assertEquals(2f, moved[5], 0.0001f)
    }


    @Test
    fun pointBoneKeepsDuplicatedFaceVerticesWeldedAcrossMeshShapes() {
        val rig = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val rootId = rig.rootJoint!!.id
        // Representative render meshes from different topology families:
        // hard-edged box faces, a flat triangulated surface, and a curved surface.
        // In each, shared geometric corners may be duplicated per triangle/face.
        val meshFixtures = listOf(
            "box" to listOf(
                0f, 0f, 0f, 0f, 0f, 0f,
                1f, 0f, 0f, 0f, 1f, 0f,
                0f, 0f, 1f, 0f, 0f, 1f
            ),
            "flat-surface" to listOf(
                0f, 0f, 0f, 0f, 0f, 0f,
                1f, 0f, 0f, 0f, 1f, 0f,
                1f, 0f, 0f, 1f, 0f, 0f
            ),
            "curved-surface" to listOf(
                0f, 0f, 0f, 0f, 0f, 0f,
                0.7f, 0.7f, 0f, 0f, 0.7f, 0.7f,
                1f, 0f, 0f, 0f, 1f, 0f
            )
        )

        meshFixtures.forEach { (shapeName, positions) ->
            val binding = ManualRigSkinBinding.create(
                objectId = shapeName,
                positions = positions,
                rig = rig,
                pointControlJointIds = listOf(rootId)
            )!!
            val deformed = binding.deform(
                mapOf(rootId to Vector3(0f, 1f, 0f))
            )!!

            // The first two render vertices are the same geometric corner.
            assertEquals("$shapeName duplicated vertex X must stay welded", deformed[0], deformed[3], 0.0001f)
            assertEquals("$shapeName duplicated vertex Y must stay welded", deformed[1], deformed[4], 0.0001f)
            assertEquals("$shapeName duplicated vertex Z must stay welded", deformed[2], deformed[5], 0.0001f)
            assertTrue("$shapeName deformation must remain finite", deformed.all { it.isFinite() })
        }
    }

    @Test
    fun detachingOneIndependentBonePreservesOtherAttachments() {
        val first = ManualRig.create(Vector3(0f, 0f, 0f))!!
        val rig = first.addRootJoint(Vector3(2f, 0f, 0f), "Root 2")!!
        val ids = rig.rootJoints.map { it.id }
        val binding = ManualRigSkinBinding.create(
            "plane", listOf(0f, 0f, 0f, 2f, 0f, 0f), rig,
            pointControlJointIds = ids
        )!!
        val remaining = binding.withoutPointControls(listOf(ids.first()))
        assertNotNull(remaining)
        assertEquals(listOf(ids.last()), remaining!!.attachedPointControlIds)
        assertEquals(null, remaining.withoutPointControls(listOf(ids.last())))
    }

}
