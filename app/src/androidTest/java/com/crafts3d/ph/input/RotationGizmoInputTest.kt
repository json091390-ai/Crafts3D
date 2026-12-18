package com.crafts3d.ph.input

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.crafts3d.ph.engine.Camera3D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RotationGizmoInputTest {
    @Test
    fun horizontalRightDragProducesOppositeRotation() {
        assertEquals(-22f, rotationDragDegrees(100f, 0f, 1f, 0f), 0.001f)
    }

    @Test
    fun horizontalLeftDragProducesOppositeRotation() {
        assertEquals(22f, rotationDragDegrees(-100f, 0f, 1f, 0f), 0.001f)
    }

    @Test
    fun verticalDownDragProducesOppositeRotation() {
        assertEquals(-22f, rotationDragDegrees(0f, 100f, 0f, 1f), 0.001f)
    }

    @Test
    fun verticalUpDragProducesOppositeRotation() {
        assertEquals(22f, rotationDragDegrees(0f, -100f, 0f, 1f), 0.001f)
    }

    @Test
    fun localMoveGizmoUsesSelectedBoneRotationForAxisDirection() {
        val activeProjection = FloatArray(16).also {
            android.opengl.Matrix.setIdentityM(it, 0)
        }
        val hit = GizmoAxisPicker.hitTest(
            camera = Camera3D(),
            centerX = 0f,
            centerY = 0f,
            centerZ = 0f,
            x = 900f,
            y = 400f,
            width = 800,
            height = 800,
            rotationMode = false,
            gizmoScaleOverride = 1f,
            objectRotation = com.crafts3d.ph.scene.Vector3(0f, 90f, 0f),
            globalAxis = false,
            viewProjectionOverride = activeProjection
        )
        org.junit.Assert.assertNotNull(hit)
        assertEquals(GizmoAxis.Z, hit?.axis)
        // The selected Bone's local +Z axis is world +X after a +90 degree Y turn.
        assertEquals(1f, hit?.worldAxisX ?: 0f, 0.0001f)
        assertEquals(0f, hit?.worldAxisZ ?: 0f, 0.0001f)
    }

    @Test
    fun rotationModeDoesNotTreatCenterHubAsAHandle() {
        val hit = GizmoAxisPicker.hitTest(
            camera = Camera3D(),
            centerX = 0f,
            centerY = 0f,
            centerZ = 0f,
            x = 400f,
            y = 400f,
            width = 800,
            height = 800,
            rotationMode = true,
            gizmoScaleOverride = 1f
        )
        assertNull(hit)
    }

    @Test
    fun rotationModeRejectsTouchAwayFromAllRings() {
        val hit = GizmoAxisPicker.hitTest(
            camera = Camera3D(),
            centerX = 0f,
            centerY = 0f,
            centerZ = 0f,
            x = 4f,
            y = 4f,
            width = 800,
            height = 800,
            rotationMode = true,
            gizmoScaleOverride = 1f
        )
        assertNull(hit)
    }
    @Test
    fun rotationPickerUsesSuppliedActiveFrameProjection() {
        val activeProjection = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }
        val hit = GizmoAxisPicker.hitTest(
            camera = Camera3D(),
            centerX = 0f,
            centerY = 0f,
            centerZ = 0f,
            x = 940f,
            y = 400f,
            width = 800,
            height = 800,
            rotationMode = true,
            gizmoScaleOverride = 1f,
            viewProjectionOverride = activeProjection
        )
        org.junit.Assert.assertNotNull(hit)
        assertEquals(GizmoHandleType.ROTATION_RING, hit?.type)
    }

}
