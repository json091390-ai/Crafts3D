package com.crafts3d.ph.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Camera3DTest {
    @Test
    fun zoomCanMoveCloserThanPreviousMinimumDistance() {
        val camera = Camera3D()
        repeat(200) { camera.zoom(-1f) }
        assertTrue("Zoom-in should pass the old 2.5-unit limit", camera.snapshot().distance < 2.5f)
        assertTrue("Zoom-in must remain finite and above the precision floor", camera.snapshot().distance >= 0.0001f)
    }

    @Test
    fun zoomCanMoveFartherThanPreviousMaximumDistance() {
        val camera = Camera3D()
        repeat(200) { camera.zoom(1f) }
        assertTrue("Zoom-out should pass the old 24-unit limit", camera.snapshot().distance > 24f)
        assertTrue("Zoom-out must remain finite and within the practical safety ceiling", camera.snapshot().distance <= 1_000_000f)
    }

    @Test
    fun oneFingerHorizontalSwipeMovesViewRightAndLeft() {
        val camera = Camera3D()
        val initial = camera.snapshot()
        camera.moveHorizontal(100f)
        val movedRight = camera.snapshot()
        assertTrue("Right swipe should move the focal point right", movedRight.targetX > initial.targetX)
        assertTrue("Right swipe should move along the current view-right direction", movedRight.targetZ < initial.targetZ)

        camera.moveHorizontal(-100f)
        val restored = camera.snapshot()
        assertTrue(kotlin.math.abs(restored.targetX - initial.targetX) < 0.0001f)
        assertTrue(kotlin.math.abs(restored.targetZ - initial.targetZ) < 0.0001f)
    }

    @Test
    fun oneFingerUpwardSwipeTiltsViewUpward() {
        val camera = Camera3D()
        val initialPitch = camera.snapshot().pitch
        camera.tilt(-40f)
        assertTrue("Upward swipe should decrease orbit pitch to look upward", camera.snapshot().pitch < initialPitch)
    }

    @Test
    fun twoFingerUpwardPanMovesCameraAndFocalPointUpward() {
        val camera = Camera3D()
        val initialY = camera.snapshot().targetY
        camera.moveVertical(-100f)
        assertTrue("Upward two-finger pan should raise the view", camera.snapshot().targetY > initialY)
    }

    @Test
    fun pinchOutZoomsInAndPinchInZoomsOut() {
        val camera = Camera3D()
        val initialDistance = camera.snapshot().distance
        // Controller computes (previous pointer distance - current distance) * sensitivity.
        camera.zoom((100f - 140f) * 0.0055f)
        val zoomedIn = camera.snapshot().distance
        assertTrue("Pinch-out should reduce camera distance", zoomedIn < initialDistance)

        camera.zoom((140f - 100f) * 0.0055f)
        assertTrue("Reverse pinch should increase camera distance", camera.snapshot().distance > zoomedIn)
    }

    @Test
    fun restoreRoundTripsAllPersistedCameraViewFields() {
        val camera = Camera3D()
        val expected = CameraSnapshot(
            yaw = 128f,
            pitch = -32f,
            distance = 18.5f,
            targetX = 4.25f,
            targetY = -3.5f,
            targetZ = 9.75f,
            fieldOfView = 62f
        )

        camera.restore(expected)

        val actual = camera.snapshot()
        assertEquals(expected.yaw, actual.yaw, 0.0001f)
        assertEquals(expected.pitch, actual.pitch, 0.0001f)
        assertEquals(expected.distance, actual.distance, 0.0001f)
        assertEquals(expected.targetX, actual.targetX, 0.0001f)
        assertEquals(expected.targetY, actual.targetY, 0.0001f)
        assertEquals(expected.targetZ, actual.targetZ, 0.0001f)
        assertEquals(expected.fieldOfView, actual.fieldOfView, 0.0001f)
    }

    @Test
    fun invalidRestoreDoesNotPartiallyChangeCameraView() {
        val camera = Camera3D()
        camera.restore(CameraSnapshot(80f, 15f, 12f, 1f, 2f, 3f, 55f))
        val before = camera.snapshot()

        camera.restore(CameraSnapshot(20f, Float.NaN, 3f, 8f, 9f, 10f, 70f))

        val after = camera.snapshot()
        assertEquals(before, after)
    }

    @Test
    fun nonFiniteGestureDeltasDoNotCorruptCameraState() {
        val camera = Camera3D()
        val before = camera.snapshot()
        camera.moveHorizontal(Float.NaN)
        camera.tilt(Float.POSITIVE_INFINITY)
        camera.moveVertical(Float.NaN)
        camera.zoom(Float.NaN)
        val after = camera.snapshot()
        assertTrue(after.yaw.isFinite() && after.pitch.isFinite() && after.distance.isFinite())
        assertTrue(after.targetX == before.targetX && after.targetY == before.targetY && after.targetZ == before.targetZ)
    }
}
