package com.crafts3d.ph.input

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceDrivenDragCaptureTest {
    @Test
    fun selectedCapDragIsCapturedDuringActiveExtrusion() {
        assertTrue(shouldCaptureFaceDrivenExtrudeDrag(
            extrusionActive = true,
            selectedCenterFaceHit = true,
            gizmoHandleHit = false
        ))
    }

    @Test
    fun emptyViewportDragRemainsAvailableForCameraOrbit() {
        assertFalse(shouldCaptureFaceDrivenExtrudeDrag(
            extrusionActive = true,
            selectedCenterFaceHit = false,
            gizmoHandleHit = false
        ))
    }

    @Test
    fun gizmoAxisDragRemainsAvailableForScale() {
        assertFalse(shouldCaptureFaceDrivenExtrudeDrag(
            extrusionActive = true,
            selectedCenterFaceHit = true,
            gizmoHandleHit = true
        ))
    }

    @Test
    fun inactiveExtrusionDoesNotCaptureSelectedFaceDrag() {
        assertFalse(shouldCaptureFaceDrivenExtrudeDrag(
            extrusionActive = false,
            selectedCenterFaceHit = true,
            gizmoHandleHit = false
        ))
    }
}
