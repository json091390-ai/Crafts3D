package com.crafts3d.ph.engine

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
}
