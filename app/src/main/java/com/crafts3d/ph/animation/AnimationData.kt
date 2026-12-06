package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import java.util.UUID

/** Transform channels animated by the native Crafts3D animation engine. */
enum class AnimationChannel {
    POSITION,
    ROTATION,
    SCALE
}

/** Easing applied between this keyframe and the next keyframe on its track. */
enum class AnimationInterpolation {
    LINEAR,
    EASE_IN,
    EASE_OUT,
    EASE_IN_OUT,
    BOUNCE,
    ANTICIPATION,
    SPRING_DAMPING
}

data class AnimationKeyframe(
    val frame: Int,
    val value: Vector3,
    val interpolation: AnimationInterpolation = AnimationInterpolation.LINEAR
) {
    init {
        require(frame >= 1) { "Keyframe frame must be at least 1" }
        require(value.x.isFinite() && value.y.isFinite() && value.z.isFinite()) {
            "Keyframe values must be finite"
        }
    }
}

/**
 * One animated transform channel for one scene object.
 * Keyframes are immutable, sorted and unique by frame.
 */
data class AnimationTrack(
    val objectId: String,
    val channel: AnimationChannel,
    val keyframes: List<AnimationKeyframe>
) {
    init {
        require(objectId.isNotBlank()) { "Animation target object ID cannot be blank" }
        require(keyframes == keyframes.sortedBy { it.frame }) {
            "Keyframes must be sorted by frame"
        }
        require(keyframes.map { it.frame }.distinct().size == keyframes.size) {
            "A track cannot contain multiple keyframes at the same frame"
        }
    }
}

data class AnimationClip(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Animation",
    val framesPerSecond: Int = 24,
    val startFrame: Int = 1,
    val endFrame: Int = 120,
    val tracks: List<AnimationTrack> = emptyList()
) {
    init {
        require(id.isNotBlank()) { "Animation clip ID cannot be blank" }
        require(name.isNotBlank()) { "Animation clip name cannot be blank" }
        require(framesPerSecond in 1..240) { "FPS must be between 1 and 240" }
        require(startFrame >= 1) { "Start frame must be at least 1" }
        require(endFrame >= startFrame) { "End frame must not precede start frame" }
        require(endFrame.toLong() - startFrame.toLong() + 1L <= MAX_FRAME_COUNT) {
            "Animation clip cannot exceed $MAX_FRAME_COUNT frames"
        }
        require(tracks.map { it.objectId to it.channel }.distinct().size == tracks.size) {
            "A clip can contain only one track per object and transform channel"
        }
    }

    companion object {
        /** Keeps timeline drawing and scroll dimensions bounded on mobile devices. */
        const val MAX_FRAME_COUNT = 1_000
    }
}

/** Partial transform sampled from a clip; absent channels retain the scene's base value. */
data class AnimatedTransform(
    val position: Vector3? = null,
    val rotation: Vector3? = null,
    val scale: Vector3? = null
)


/**
 * Returns a copy of this clip with one keyframe inserted or replaced.
 * The clip and all existing tracks remain immutable.
 */
fun AnimationClip.withKeyframe(
    objectId: String,
    channel: AnimationChannel,
    keyframe: AnimationKeyframe
): AnimationClip {
    require(objectId.isNotBlank()) { "Animation target object ID cannot be blank" }
    require(keyframe.frame in startFrame..endFrame) {
        "Keyframe must be inside the clip frame range"
    }

    val existing = tracks.firstOrNull {
        it.objectId == objectId && it.channel == channel
    }
    val updatedTrack = AnimationTrack(
        objectId = objectId,
        channel = channel,
        keyframes = (existing?.keyframes.orEmpty()
            .filterNot { it.frame == keyframe.frame } + keyframe)
            .sortedBy { it.frame }
    )
    val updatedTracks = if (existing == null) {
        tracks + updatedTrack
    } else {
        tracks.map {
            if (it.objectId == objectId && it.channel == channel) updatedTrack else it
        }
    }
    return copy(tracks = updatedTracks)
}


/**
 * Returns a copy of this clip with one keyframe removed.
 * If that was the track's final keyframe, the now-empty track is removed as well.
 * A missing object/channel/frame is a safe no-op.
 */
fun AnimationClip.withoutKeyframe(
    objectId: String,
    channel: AnimationChannel,
    frame: Int
): AnimationClip {
    require(objectId.isNotBlank()) { "Animation target object ID cannot be blank" }
    val existing = tracks.firstOrNull {
        it.objectId == objectId && it.channel == channel
    } ?: return this
    if (existing.keyframes.none { it.frame == frame }) return this

    val remaining = existing.keyframes.filterNot { it.frame == frame }
    val updatedTracks = if (remaining.isEmpty()) {
        tracks.filterNot { it.objectId == objectId && it.channel == channel }
    } else {
        tracks.map {
            if (it.objectId == objectId && it.channel == channel) {
                it.copy(keyframes = remaining)
            } else {
                it
            }
        }
    }
    return copy(tracks = updatedTracks)
}
