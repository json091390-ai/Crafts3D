package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import java.util.UUID

/** How a State chooses the pose from which its keyed channels are evaluated. */
enum class AnimationStateMode {
    /** Inherit the completed pose of the preceding State when one is supplied. */
    CONTINUE_POSE,
    /** Always begin from this State's captured initial pose. */
    INDEPENDENT
}

/**
 * A named animation segment with its own frame range, keyed channels, and captured base pose.
 * State data is immutable so it can be safely snapshotted for undo and project persistence.
 */
data class AnimationState(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val mode: AnimationStateMode = AnimationStateMode.CONTINUE_POSE,
    val startFrame: Int = 1,
    val endFrame: Int = 24,
    val initialPose: Map<String, Transform3D> = emptyMap(),
    val tracks: List<AnimationTrack> = emptyList()
) {
    init {
        require(id.isNotBlank()) { "Animation State ID cannot be blank" }
        require(name.isNotBlank()) { "Animation State name cannot be blank" }
        require(startFrame >= 1) { "State start frame must be at least 1" }
        require(endFrame >= startFrame) { "State end frame must not precede start frame" }
        require(endFrame.toLong() - startFrame.toLong() + 1L <= AnimationClip.MAX_FRAME_COUNT) {
            "Animation State cannot exceed ${AnimationClip.MAX_FRAME_COUNT} frames"
        }
        require(initialPose.keys.all { it.isNotBlank() }) { "Pose object IDs cannot be blank" }
        require(tracks.map { it.objectId to it.channel }.distinct().size == tracks.size) {
            "A State can contain only one track per object and transform channel"
        }
        require(tracks.all { track -> track.keyframes.all { it.frame in startFrame..endFrame } }) {
            "State keyframes must be inside the State frame range"
        }
    }
}

/** Pure state evaluator shared by playback, preview, and later project persistence integration. */
object AnimationStateEvaluator {
    /**
     * Evaluate one State against its selected baseline. A missing preceding pose falls back to
     * the State's captured initial pose, so the first Continue Pose State is deterministic.
     */
    fun evaluate(
        state: AnimationState,
        frame: Double,
        previousStateEndPose: Map<String, Transform3D>? = null
    ): Map<String, Transform3D> {
        require(frame.isFinite()) { "Frame must be finite" }
        val baseline = when (state.mode) {
            AnimationStateMode.CONTINUE_POSE -> previousStateEndPose ?: state.initialPose
            AnimationStateMode.INDEPENDENT -> state.initialPose
        }
        val result = LinkedHashMap(baseline)
        AnimationEvaluator.evaluate(
            AnimationClip(
                id = "state-${state.id}",
                name = state.name,
                startFrame = state.startFrame,
                endFrame = state.endFrame,
                tracks = state.tracks
            ),
            frame.coerceIn(state.startFrame.toDouble(), state.endFrame.toDouble())
        ).forEach { (objectId, animated) ->
            val base = result[objectId] ?: state.initialPose[objectId] ?: Transform3D()
            result[objectId] = base.copy(
                position = animated.position ?: base.position,
                rotation = animated.rotation ?: base.rotation,
                scale = animated.scale ?: base.scale
            )
        }
        return result
    }

    /** Evaluate the final pose used as the continuation baseline for the next State. */
    fun evaluateEndPose(
        state: AnimationState,
        previousStateEndPose: Map<String, Transform3D>? = null
    ): Map<String, Transform3D> = evaluate(state, state.endFrame.toDouble(), previousStateEndPose)
}

/** Returns a copy of this State with one keyframe inserted or replaced. */
fun AnimationState.withKeyframe(
    objectId: String,
    channel: AnimationChannel,
    keyframe: AnimationKeyframe
): AnimationState {
    require(objectId.isNotBlank()) { "Animation target object ID cannot be blank" }
    require(keyframe.frame in startFrame..endFrame) {
        "Keyframe must be inside the State frame range"
    }
    val existing = tracks.firstOrNull { it.objectId == objectId && it.channel == channel }
    val updatedTrack = AnimationTrack(
        objectId = objectId,
        channel = channel,
        keyframes = (existing?.keyframes.orEmpty()
            .filterNot { it.frame == keyframe.frame } + keyframe).sortedBy { it.frame }
    )
    val updatedTracks = if (existing == null) {
        tracks + updatedTrack
    } else {
        tracks.map { if (it.objectId == objectId && it.channel == channel) updatedTrack else it }
    }
    return copy(tracks = updatedTracks)
}

/** Removes one keyframe and drops its track when it becomes empty; missing keys are a no-op. */
fun AnimationState.withoutKeyframe(
    objectId: String,
    channel: AnimationChannel,
    frame: Int
): AnimationState {
    require(objectId.isNotBlank()) { "Animation target object ID cannot be blank" }
    val existing = tracks.firstOrNull { it.objectId == objectId && it.channel == channel } ?: return this
    if (existing.keyframes.none { it.frame == frame }) return this
    val remaining = existing.keyframes.filterNot { it.frame == frame }
    val updatedTracks = if (remaining.isEmpty()) {
        tracks.filterNot { it.objectId == objectId && it.channel == channel }
    } else {
        tracks.map {
            if (it.objectId == objectId && it.channel == channel) it.copy(keyframes = remaining) else it
        }
    }
    return copy(tracks = updatedTracks)
}

