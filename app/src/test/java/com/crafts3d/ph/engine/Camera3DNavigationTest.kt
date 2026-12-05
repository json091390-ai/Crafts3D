package com.crafts3d.ph.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class Camera3DNavigationTest {
    @Test
    fun horizontalSwipeMovesCameraLaterally() {
        val camera = Camera3D()
        val before = camera.snapshot()
        camera.moveHorizontal(100f)
        val after = camera.snapshot()
        assertTrue(after.targetX > before.targetX)
        assertTrue(after.targetZ < before.targetZ)
        assertTrue(after.targetY == before.targetY)
    }

    @Test
    fun upwardOneFingerSwipeTiltsViewUpward() {
        val camera = Camera3D()
        val before = camera.snapshot()
        camera.tilt(-100f)
        assertTrue(camera.snapshot().pitch > before.pitch)
    }

    @Test
    fun upwardTwoFingerPanMovesCameraTargetUpward() {
        val camera = Camera3D()
        val before = camera.snapshot()
        camera.moveVertical(-100f)
        assertTrue(camera.snapshot().targetY > before.targetY)
    }

    @Test
    fun pinchOutEquivalentZoomReducesCameraDistance() {
        val camera = Camera3D()
        val before = camera.snapshot()
        camera.zoom(-0.55f)
        assertTrue(camera.snapshot().distance < before.distance)
    }
}
