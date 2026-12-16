package com.crafts3d.ph.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class Camera3DNavigationTest {
    @Test
    fun sharedOrbitMathMatchesInternalCameraYawAndPitchResponse() {
        val next = CameraOrbitMath.orbit(35f, 24f, 100f, -50f)
        assertTrue(kotlin.math.abs(next.yaw - 42f) < 0.0001f)
        assertTrue(kotlin.math.abs(next.pitch - 27.5f) < 0.0001f)
    }

    @Test
    fun sharedOrbitPositionKeepsTheFocalPointAtTheSameRadius() {
        val target = com.crafts3d.ph.scene.Vector3(2f, -1f, 4f)
        val position = CameraOrbitMath.position(target, 42f, 27.5f, 8f)
        assertTrue(kotlin.math.abs(CameraOrbitMath.distance(position, target) - 8f) < 0.0001f)
    }

    @Test
    fun fpvOrbitAnglesRemainStableWhenYawCrossesNinetyDegrees() {
        val target = com.crafts3d.ph.scene.Vector3(1f, -2f, 3f)
        for (yaw in listOf(87f, 92f, 143f, 180f, -120f)) {
            val position = CameraOrbitMath.position(target, yaw, 36.5f, 6f)
            val angles = CameraOrbitMath.angles(position, target)
            assertTrue(kotlin.math.abs(angles.yaw - yaw) < 0.001f)
            assertTrue(kotlin.math.abs(angles.pitch - 36.5f) < 0.001f)

            val forward = CameraOrbitMath.directionToTarget(position, target)
            val expected = com.crafts3d.ph.scene.Vector3(
                target.x - position.x, target.y - position.y, target.z - position.z
            )
            val length = CameraOrbitMath.distance(position, target)
            val dot = forward.x * expected.x / length +
                forward.y * expected.y / length +
                forward.z * expected.z / length
            assertTrue(dot > 0.99999f)
        }
    }

    @Test
    fun fpvCameraModelLensRotationStillPointsAtTargetAcrossEulerWrap() {
        val target = com.crafts3d.ph.scene.Vector3(-3f, 1.5f, 2f)
        for (yaw in listOf(87f, 92f, 143f, 180f, -120f)) {
            val position = CameraOrbitMath.position(target, yaw, 36.5f, 6f)
            val rotation = CameraOrbitMath.lookRotationEuler(position, target)
            val x = Math.toRadians(rotation.x.toDouble())
            val y = Math.toRadians(rotation.y.toDouble())
            // SceneManager composes camera transforms as Rx * Ry * Rz.
            // Transforming the local lens axis (0, 0, -1) must face the focal target.
            val modelForward = com.crafts3d.ph.scene.Vector3(
                -kotlin.math.sin(y).toFloat(),
                (kotlin.math.sin(x) * kotlin.math.cos(y)).toFloat(),
                (-kotlin.math.cos(x) * kotlin.math.cos(y)).toFloat()
            )
            val expected = CameraOrbitMath.directionToTarget(position, target)
            val dot = modelForward.x * expected.x +
                modelForward.y * expected.y +
                modelForward.z * expected.z
            assertTrue("Lens direction diverged at yaw $yaw", dot > 0.9999f)
        }
    }

    @Test
    fun fpvDirectionHasSafeFallbackWhenCameraAndTargetCoincide() {
        val point = com.crafts3d.ph.scene.Vector3(2f, 3f, 4f)
        val forward = CameraOrbitMath.directionToTarget(point, point)
        assertTrue(forward.x == 0f && forward.y == 0f && forward.z == -1f)
    }

    @Test
    fun sharedPanOffsetUsesTheSameFocalPointTranslationAsInternalCamera() {
        val offset = CameraOrbitMath.panOffset(35f, 24f, 80f, -30f, 7f)
        val camera = Camera3D()
        camera.pan(80f, -30f)
        val state = camera.snapshot()
        assertTrue(kotlin.math.abs(state.targetX - offset.x) < 0.0001f)
        assertTrue(kotlin.math.abs(state.targetY - offset.y) < 0.0001f)
        assertTrue(kotlin.math.abs(state.targetZ - offset.z) < 0.0001f)
    }

    @Test
    fun sharedDepthRangeMatchesInternalCameraPolicyAtNearAndFarDistances() {
        val close = CameraDepthRangeMath.calculate(2f, 30f)
        assertTrue(kotlin.math.abs(close.near - 0.001f) < 0.000001f)
        assertTrue(kotlin.math.abs(close.far - 42f) < 0.01f)

        val distant = CameraDepthRangeMath.calculate(500f, 2_000f)
        assertTrue(kotlin.math.abs(distant.near - 0.25f) < 0.000001f)
        assertTrue(kotlin.math.abs(distant.far - 2_510f) < 0.01f)
        assertTrue(distant.far > distant.near)
    }

    @Test
    fun sharedDepthRangeRejectsNonFiniteInputsSafely() {
        val range = CameraDepthRangeMath.calculate(Float.NaN, Float.POSITIVE_INFINITY)
        assertTrue(range.near.isFinite() && range.near > 0f)
        assertTrue(range.far.isFinite() && range.far > range.near)
    }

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
        assertTrue(camera.snapshot().pitch < before.pitch)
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
