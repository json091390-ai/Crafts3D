package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D

/** Units shown by the Duration editor. All stored timeline values use milliseconds. */
enum class AnimationTimeUnit { SECONDS, MINUTES }

data class AnimationDuration(
    val value: Double,
    val unit: AnimationTimeUnit = AnimationTimeUnit.SECONDS
) {
    fun toMillis(): Long? {
        if (!value.isFinite() || value <= 0.0) return null
        val multiplier = if (unit == AnimationTimeUnit.SECONDS) 1_000.0 else 60_000.0
        val millis = value * multiplier
        if (!millis.isFinite() || millis > MAX_DURATION_MILLIS) return null
        return millis.toLong().takeIf { it > 0L }
    }

    companion object {
        const val MAX_DURATION_MILLIS = 86_400_000L
    }
}

enum class FrameFpsMode { INHERIT_GLOBAL, AUTO_DISPLAY, MANUAL }

data class FrameFpsSettings(
    val mode: FrameFpsMode = FrameFpsMode.INHERIT_GLOBAL,
    val manualFps: Int? = null
) {
    fun isValid(): Boolean = when (mode) {
        FrameFpsMode.MANUAL -> manualFps != null && manualFps in MIN_FPS..MAX_FPS
        FrameFpsMode.INHERIT_GLOBAL, FrameFpsMode.AUTO_DISPLAY -> manualFps == null
    }

    fun resolve(globalFps: Int, displayRefreshRate: Float): Int {
        require(isValid())
        return when (mode) {
            FrameFpsMode.INHERIT_GLOBAL -> globalFps.coerceIn(MIN_FPS, MAX_FPS)
            FrameFpsMode.AUTO_DISPLAY -> displayRefreshRate.toInt().coerceIn(MIN_FPS, MAX_FPS)
            FrameFpsMode.MANUAL -> manualFps!!
        }
    }

    companion object {
        const val MIN_FPS = 1
        const val MAX_FPS = 240
    }
}

/**
 * One numbered section of a Shape State timeline.
 * The segment boundaries are explicit and must be contiguous within a State.
 */
data class AnimationFrameSegment(
    val frameNumber: Int,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val fps: FrameFpsSettings = FrameFpsSettings(),
    /** 1.0 is the neutral/default smoothness; curve shape remains controlled by interpolation. */
    val smoothness: Float = 1f
) {
    val durationMs: Long get() = endTimeMs - startTimeMs

    fun isValid(): Boolean =
        frameNumber >= 1 &&
            startTimeMs >= 0L &&
            endTimeMs > startTimeMs &&
            endTimeMs <= AnimationDuration.MAX_DURATION_MILLIS &&
            fps.isValid() &&
            smoothness.isFinite() && smoothness in 0f..2f
}

/** A time-positioned transform pose. Interpolation controls the segment after this pose. */
data class TimedTransformKeyframe(
    val timeMs: Long,
    val transform: Transform3D,
    val interpolation: InterpolationSettings = InterpolationSettings()
)

/**
 * One State owned by exactly one scene object. State IDs are unique within a Shape,
 * not globally; two different Shapes may both own a State named "A".
 */
data class ShapeAnimationStateSnapshot(
    val shapeId: String,
    val stateId: String,
    val displayName: String,
    val frames: List<AnimationFrameSegment>,
    val keyframes: List<TimedTransformKeyframe> = emptyList()
) {
    val durationMs: Long get() = frames.lastOrNull()?.endTimeMs ?: 0L

    fun isValid(): Boolean {
        if (shapeId.isBlank() || stateId.isBlank() || displayName.isBlank()) return false
        if (frames.isEmpty() || frames.size > MAX_FRAMES_PER_STATE) return false
        if (frames.map { it.frameNumber }.distinct().size != frames.size) return false
        if (frames.map { it.frameNumber } != frames.indices.map { it + 1 }) return false
        if (frames.any { !it.isValid() }) return false
        if (frames.first().startTimeMs != 0L) return false
        if (frames.zipWithNext().any { (left, right) -> left.endTimeMs != right.startTimeMs }) return false
        if (durationMs <= 0L || durationMs > AnimationDuration.MAX_DURATION_MILLIS) return false
        if (keyframes.size > MAX_KEYFRAMES_PER_STATE) return false
        if (keyframes.map { it.timeMs }.distinct().size != keyframes.size) return false
        if (keyframes.any {
                it.timeMs !in 0L..durationMs ||
                    !it.interpolation.curve.isValid() ||
                    !isValidTransform(it.transform)
            }) return false
        return true
    }

    fun frameAt(timeMs: Long): AnimationFrameSegment? {
        if (frames.isEmpty()) return null
        val time = timeMs.coerceIn(0L, durationMs)
        return frames.firstOrNull { time < it.endTimeMs } ?: frames.last()
    }

    companion object {
        const val MAX_FRAMES_PER_STATE = 100
        const val MAX_KEYFRAMES_PER_STATE = 100_000

        private fun isValidTransform(transform: Transform3D): Boolean {
            val values = listOf(
                transform.position.x, transform.position.y, transform.position.z,
                transform.rotation.x, transform.rotation.y, transform.rotation.z,
                transform.scale.x, transform.scale.y, transform.scale.z
            )
            return values.all { it.isFinite() } &&
                transform.scale.x > 0f && transform.scale.y > 0f && transform.scale.z > 0f
        }
    }
}

/** Project-level collection of Shape-owned animation States and each Shape's active State. */
data class ShapeAnimationProjectData(
    val states: List<ShapeAnimationStateSnapshot> = emptyList(),
    val activeStateByShape: Map<String, String> = emptyMap(),
    val globalFps: Int = 60
) {
    fun isValid(): Boolean {
        if (globalFps !in FrameFpsSettings.MIN_FPS..FrameFpsSettings.MAX_FPS) return false
        if (states.size > MAX_PROJECT_STATES || states.any { !it.isValid() }) return false
        if (states.map { it.shapeId to it.stateId }.distinct().size != states.size) return false
        return activeStateByShape.all { (shapeId, stateId) ->
            states.any { it.shapeId == shapeId && it.stateId == stateId }
        }
    }

    fun statesForShape(shapeId: String): List<ShapeAnimationStateSnapshot> =
        states.filter { it.shapeId == shapeId }

    fun activeState(shapeId: String): ShapeAnimationStateSnapshot? {
        val activeId = activeStateByShape[shapeId] ?: return null
        return states.firstOrNull { it.shapeId == shapeId && it.stateId == activeId }
    }

    companion object {
        const val MAX_PROJECT_STATES = 10_000
    }
}

/**
 * One monotonic scene clock drives every Shape track. A shorter Shape State holds
 * its final pose until the longest active track finishes; only the scene loop resets all.
 */
data class GlobalAnimationClockSnapshot(
    val currentTimeMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
    val loopEnabled: Boolean = false
) {
    fun timeFor(state: ShapeAnimationStateSnapshot): Long {
        val sceneTime = currentTimeMs.coerceAtLeast(0L)
        return sceneTime.coerceAtMost(state.durationMs)
    }

    fun advance(deltaMs: Long): GlobalAnimationClockSnapshot {
        if (!isPlaying || deltaMs <= 0L || durationMs <= 0L) return this
        val next = currentTimeMs + deltaMs
        return if (next < durationMs) copy(currentTimeMs = next) else if (loopEnabled) {
            copy(currentTimeMs = next % durationMs)
        } else {
            copy(currentTimeMs = durationMs, isPlaying = false)
        }
    }
}
