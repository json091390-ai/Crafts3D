package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.CameraPerspectiveState
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.Vector3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Applies timeline-evaluated paths to added scene FPV cameras.
 *
 * Camera positions are written in world space so parented cameras follow the
 * same path coordinates as unparented cameras. The Internal Perspective View
 * camera is deliberately excluded.
 */
class PathMotionRuntime(
    private val scene: SceneManager,
    private val store: PathMotionProjectStore
) {
    /** Evaluate every independent camera attachment at the requested timeline frame. */
    @Synchronized
    fun applyFrame(frame: Int): Int {
        val project = store.snapshot()
        if (project.paths.isEmpty() || project.attachments.isEmpty()) return 0
        val pathsById = project.paths.associateBy { it.id }
        var applied = 0

        project.attachments.forEach { attachment ->
            if (attachment.cameraId == CameraPerspectiveState.DEFAULT_CAMERA_ID) return@forEach
            val camera = scene.getObject(attachment.cameraId) ?: return@forEach
            if (camera.type != SceneObjectType.CAMERA) return@forEach
            val perspective = camera.cameraPerspective ?: return@forEach
            val path = pathsById[attachment.pathId] ?: return@forEach
            val sample = PathMotionEvaluator.evaluate(path, attachment, frame) ?: return@forEach

            if (!scene.updateWorldPosition(camera.id, sample.position)) return@forEach

            val lookVector = sample.lookAtTarget - sample.position
            val baseDirection = lookVector.normalizedOr(sample.direction.normalizedOr(Vector3(0f, 0f, -1f)))
            val direction = rotateByEulerOffset(baseDirection, attachment.rotationOffset)
            val targetDistance = perspective.distance.coerceAtLeast(0.0001f)
            val target = sample.position + direction * targetDistance
            if (scene.updateCameraPerspective(camera.id, perspective.copy(target = target))) {
                applied++
            }
        }
        return applied
    }

    /** Match SceneManager's XYZ Euler composition: Z, then Y, then X on a direction vector. */
    private fun rotateByEulerOffset(direction: Vector3, offset: Vector3): Vector3 {
        val x = Math.toRadians(offset.x.toDouble())
        val y = Math.toRadians(offset.y.toDouble())
        val z = Math.toRadians(offset.z.toDouble())

        val cz = cos(z).toFloat()
        val sz = sin(z).toFloat()
        val afterZ = Vector3(
            direction.x * cz - direction.y * sz,
            direction.x * sz + direction.y * cz,
            direction.z
        )
        val cy = cos(y).toFloat()
        val sy = sin(y).toFloat()
        val afterY = Vector3(
            afterZ.x * cy + afterZ.z * sy,
            afterZ.y,
            -afterZ.x * sy + afterZ.z * cy
        )
        val cx = cos(x).toFloat()
        val sx = sin(x).toFloat()
        return Vector3(
            afterY.x,
            afterY.y * cx - afterY.z * sx,
            afterY.y * sx + afterY.z * cx
        ).normalizedOr(Vector3(0f, 0f, -1f))
    }

    private operator fun Vector3.plus(other: Vector3) =
        Vector3(x + other.x, y + other.y, z + other.z)

    private operator fun Vector3.minus(other: Vector3) =
        Vector3(x - other.x, y - other.y, z - other.z)

    private operator fun Vector3.times(scale: Float) =
        Vector3(x * scale, y * scale, z * scale)

    private fun Vector3.length(): Float =
        kotlin.math.sqrt(x * x + y * y + z * z)

    private fun Vector3.normalizedOr(fallback: Vector3): Vector3 {
        val magnitude = length()
        return if (magnitude.isFinite() && magnitude > 0.000001f) this * (1f / magnitude) else fallback
    }
}
