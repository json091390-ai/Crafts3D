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
    fun boneHandleUsesSeparateCameraFacingSquareWhileKeepingSourceJointAndParentLink() {
        val chain = ManualRig.create(Vector3())!!
            .appendJoint(Vector3(0f, 1f, 0f))!!
        val source = chain.endJoints.single()
        val rig = chain.createBoneHandleForJoint(
            source.id, Vector3(0.45f, 1f, 0f), "LeftHandleBone"
        )!!

        val geometry = ManualRigOverlayGeometryBuilder.build(rig, jointRadius = 0.05f)

        assertEquals(2, geometry.joints.size)
        assertEquals(2, geometry.hierarchyLineVertexCount)
        assertEquals(1, geometry.boneHandleGeometry.size)
        assertEquals(source.id, geometry.joints.last().jointId)
        assertTrue(geometry.hierarchyLinePositions.contentEquals(
            floatArrayOf(0f, 0f, 0f, 0f, 1f, 0f)
        ))
        val squarePositions = geometry.boneHandleGeometry.single().positions
        // Four independent edges = eight line vertices, not a filled sphere.
        assertEquals(8 * 3, squarePositions.size)
        val maxX = squarePositions.filterIndexed { index, _ -> index % 3 == 0 }.maxOrNull()!!
        assertEquals(0.45f + 0.1f, maxX, 0.0001f)
        val minX = squarePositions.filterIndexed { index, _ -> index % 3 == 0 }.minOrNull()!!
        assertEquals(0.45f - 0.1f, minX, 0.0001f)
    }

}
