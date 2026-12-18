package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualRigOverlayGeometryTest {
    @Test
    fun buildsSphereTrianglesForEveryJoint() {
        val rig = ManualRig.create(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!

        val geometry = ManualRigOverlayGeometryBuilder.build(rig, jointRadius = 0.05f)

        // 8 latitude bands × 12 longitude segments × 2 triangles × 3 vertices.
        assertEquals(2 * 8 * 12 * 2 * 3, geometry.jointVertexCount)
    }

    @Test
    fun hierarchyLineConnectsCurrentParentAndChildPositions() {
        val rig = ManualRig.create(Vector3(1f, 2f, 3f))!!
            .appendJoint(Vector3(4f, 5f, 6f))!!

        val geometry = ManualRigOverlayGeometryBuilder.build(rig, jointRadius = 0.05f)

        assertEquals(2, geometry.hierarchyLineVertexCount)
        assertTrue(geometry.hierarchyLinePositions.contentEquals(
            floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f)
        ))
    }

    @Test
    fun handleIsRepresentedByTwelveTransparentBoxEdges() {
        val rig = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .createIkHandle(Vector3(2f, 3f, 4f))!!

        val geometry = ManualRigOverlayGeometryBuilder.build(rig, jointRadius = 0.05f)

        assertEquals(24, geometry.handleLineVertexCount)
        assertEquals(72, geometry.handleLinePositions.size)
        assertEquals(2f - ManualRigVisuals.IK_HANDLE_WORLD_SIZE / 2f, geometry.handleLinePositions[0])
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidJointRadius() {
        val rig = ManualRig.create(Vector3())!!
        ManualRigOverlayGeometryBuilder.build(rig, jointRadius = 0f)
    }

    @Test
    fun boneHandleUsesTrueThreeDimensionalWireframeCube() {
        val chain = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val source = chain.endJoints.single()
        val rig = chain.createBoneHandleForJoint(
            source.id, Vector3(0.45f, 1f, 0f), "LeftHandleBone"
        )!!

        val geometry = ManualRigOverlayGeometryBuilder.build(
            rig, jointRadius = 0.05f, boneHandleHalfWidth = 0.1f
        )

        assertEquals(2, geometry.joints.size)
        assertEquals(2, geometry.hierarchyLineVertexCount)
        assertEquals(1, geometry.boneHandleGeometry.size)
        assertEquals(source.id, geometry.joints.last().jointId)
        assertTrue(geometry.hierarchyLinePositions.contentEquals(
            floatArrayOf(0f, 0f, 0f, 0f, 1f, 0f)
        ))
        val cube = geometry.boneHandleGeometry.single().positions
        // 12 cube edges × 2 endpoints × XYZ = 72 floats.
        assertEquals(72, cube.size)
        val zValues = cube.filterIndexed { index, _ -> index % 3 == 2 }
        assertTrue(zValues.maxOrNull()!! > zValues.minOrNull()!!)
    }


    @Test
    fun poleTargetHasItsOwnVisibleWireControl() {
        val base = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
            .appendJoint(Vector3(0f, 2f, 0f))!!
        val endpoint = base.endJoints.single()
        val polePosition = Vector3(1f, 1f, 0.5f)
        val rig = base.createPoleTargetForJoint(endpoint.id, polePosition)!!

        val geometry = ManualRigOverlayGeometryBuilder.build(rig, jointRadius = 0.05f)

        assertEquals(0, geometry.handleLineVertexCount)
        assertEquals(1, geometry.poleTargetGeometry.size)
        val poleGeometry = geometry.poleTargetGeometry.single()
        assertEquals(rig.poleTargets.single().id, poleGeometry.targetId)
        // 12 marker edges × 2 endpoints × XYZ.
        assertEquals(72, poleGeometry.markerLinePositions.size)
        val half = ManualRigVisuals.IK_HANDLE_WORLD_SIZE * 0.5f * 0.68f
        assertEquals(polePosition.x - half, poleGeometry.markerLinePositions[0], 0.0001f)
        // The guide starts at the chain's bend joint and ends at the Pole Target.
        assertTrue(poleGeometry.bendGuideLinePositions.contentEquals(
            floatArrayOf(0f, 1f, 0f, polePosition.x, polePosition.y, polePosition.z)
        ))
    }

}
