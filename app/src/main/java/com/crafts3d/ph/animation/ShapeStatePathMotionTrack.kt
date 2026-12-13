package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3

/**
 * Path Motion owned by one Shape's one animation State.
 *
 * The path and attachment are immutable inputs for evaluation; shapeId/stateId
 * provide the ownership boundary so another Shape or State cannot accidentally
 * reuse this track. The caller supplies the shared scene clock snapshot.
 */
data class ShapeStatePathMotionTrack(
    val shapeId: String,
    val stateId: String,
    val path: BezierMotionPath,
    val attachment: PathMotionAttachment,
    val settings: PathMotionTimelineSettings,
    val followOrientation: Boolean = true
) {
    fun isValid(): Boolean =
        shapeId.isNotBlank() &&
            stateId.isNotBlank() &&
            path.isValid() &&
            attachment.isValid() &&
            attachment.targetId == shapeId &&
            attachment.pathId == path.id &&
            settings.isValid()

    /** Evaluate this Shape State at its own local time derived from the global clock. */
    fun evaluate(
        state: ShapeAnimationStateSnapshot,
        clock: GlobalAnimationClockSnapshot
    ): PathMotionSample? {
        if (!isValid() || state.shapeId != shapeId || state.stateId != stateId) return null
        return PathMotionEvaluator.evaluateAtTime(
            path = path,
            attachment = attachment,
            // Path Motion has its own duration and may outlast its owning Transform State.
            timeMs = clock.currentTimeMs.coerceAtLeast(0L),
            settings = settings
        )
    }

    /** Position is path-owned; orientation is path-owned only when explicitly enabled. */
    fun blendTransform(
        transform: com.crafts3d.ph.scene.Transform3D,
        sample: PathMotionSample
    ): com.crafts3d.ph.scene.Transform3D {
        val position = Vector3(
            sample.position.x,
            sample.position.y + attachment.groundContactOffset,
            sample.position.z
        )
        if (!followOrientation) return transform.copy(position = position)

        val direction = sample.direction
        val yaw = Math.toDegrees(kotlin.math.atan2(direction.x.toDouble(), -direction.z.toDouble())).toFloat()
        val pitch = Math.toDegrees(kotlin.math.asin(direction.y.coerceIn(-1f, 1f).toDouble())).toFloat()
        val rotation = Vector3(
            pitch + attachment.rotationOffset.x,
            yaw + attachment.rotationOffset.y,
            transform.rotation.z + attachment.rotationOffset.z
        )
        return transform.copy(position = position, rotation = rotation)
    }
}
