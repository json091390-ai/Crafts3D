package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.CameraPerspectiveState
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.Vector3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Applies timeline-evaluated paths to transformable scene objects.
 * Scene-object root transforms are updated, preserving any future character
 * bone/IK pose data. Camera look direction remains camera-specific.
 */
class PathMotionRuntime(
    private val scene: SceneManager,
    private val store: PathMotionProjectStore
) {
    // Self-owned paths need a bind transform captured before the target is animated.
    // Otherwise each frame transforms the local path by the target's previous frame pose,
    // feeding the animation result back into its own path coordinates.
    private data class OwnerReference(val ownerId: String, val worldMatrix: FloatArray)
    private val ownerReferenceMatrices = mutableMapOf<String, OwnerReference>()

    /** Clear cached bind transforms after the path is edited or its project data changes. */
    @Synchronized
    fun resetOwnerReferenceTransforms() {
        ownerReferenceMatrices.clear()
    }

    /** Evaluate every independent attachment at the requested timeline frame. */
    @Synchronized
    fun applyFrame(frame: Int): Int {
        val project = store.snapshot()
        if (project.paths.isEmpty() || project.attachments.isEmpty()) return 0
        val pathsById = project.paths.associateBy { it.id }
        var applied = 0

        project.attachments.forEach { attachment ->
            if (attachment.targetId == CameraPerspectiveState.DEFAULT_CAMERA_ID) return@forEach
            val targetObject = scene.getObject(attachment.targetId) ?: return@forEach
            if (targetObject.type == SceneObjectType.GROUP) return@forEach
            val path = pathsById[attachment.pathId] ?: return@forEach
            val ownerId = path.parentObjectId
            val ownerReference = if (ownerId != null && ownerId == attachment.targetId) {
                val cached = ownerReferenceMatrices[path.id]
                if (cached != null && cached.ownerId == ownerId) {
                    cached.worldMatrix
                } else {
                    val captured = scene.worldMatrix(ownerId) ?: return@forEach
                    ownerReferenceMatrices[path.id] = OwnerReference(ownerId, captured.copyOf())
                    captured
                }
            } else null
            val worldPath = path.toWorldSpace(scene, ownerReference) ?: return@forEach
            val sample = PathMotionEvaluator.evaluate(worldPath, attachment, frame) ?: return@forEach
            val correctedPosition = sample.position + Vector3(0f, attachment.groundContactOffset, 0f)
            if (!scene.updateWorldPosition(targetObject.id, correctedPosition)) return@forEach

            if (targetObject.type == SceneObjectType.CAMERA) {
                val perspective = targetObject.cameraPerspective ?: return@forEach
                val lookVector = sample.lookAtTarget - sample.position
                val baseDirection = lookVector.normalizedOr(sample.direction.normalizedOr(Vector3(0f, 0f, -1f)))
                val direction = rotateByEulerOffset(baseDirection, attachment.rotationOffset)
                val targetDistance = perspective.distance.coerceAtLeast(0.0001f)
                val target = sample.position + direction * targetDistance
                if (scene.updateCameraPerspective(targetObject.id, perspective.copy(target = target))) applied++
            } else {
                // Move the scene object's root along the path and align its local -Z
                // axis with the tangent. Character bone/IK data remains untouched.
                val tangent = sample.direction.normalizedOr(Vector3(0f, 0f, -1f))
                val yaw = Math.toDegrees(kotlin.math.atan2(tangent.x.toDouble(), -tangent.z.toDouble())).toFloat()
                val pitch = Math.toDegrees(kotlin.math.asin(tangent.y.coerceIn(-1f, 1f).toDouble())).toFloat()
                val world = scene.worldTransform(targetObject.id) ?: targetObject.transform
                val rotation = Vector3(pitch + attachment.rotationOffset.x, yaw + attachment.rotationOffset.y, world.rotation.z + attachment.rotationOffset.z)
                if (scene.updateWorldRotation(targetObject.id, rotation)) applied++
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
