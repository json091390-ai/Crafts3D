package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

/** Pure Kotlin evaluator; it has no Android or JavaScript runtime dependency. */
object AnimationEvaluator {

    fun evaluate(track: AnimationTrack, frame: Double): Vector3? {
        if (track.keyframes.isEmpty() || !frame.isFinite()) return null
        val keys = track.keyframes
        if (frame <= keys.first().frame) return keys.first().value
        if (frame >= keys.last().frame) return keys.last().value

        val rightIndex = keys.indexOfFirst { it.frame >= frame }
        if (rightIndex <= 0) return keys.first().value
        val left = keys[rightIndex - 1]
        val right = keys[rightIndex]
        val rawProgress = ((frame - left.frame) / (right.frame - left.frame)).toFloat()
        val progress = applyInterpolation(left.interpolation, rawProgress)
        return Vector3(
            lerp(left.value.x, right.value.x, progress),
            lerp(left.value.y, right.value.y, progress),
            lerp(left.value.z, right.value.z, progress)
        )
    }

    fun evaluate(clip: AnimationClip, frame: Double): Map<String, AnimatedTransform> {
        val result = LinkedHashMap<String, AnimatedTransform>()
        clip.tracks.forEach { track ->
            val value = evaluate(track, frame) ?: return@forEach
            val current = result[track.objectId] ?: AnimatedTransform()
            result[track.objectId] = when (track.channel) {
                AnimationChannel.POSITION -> current.copy(position = value)
                AnimationChannel.ROTATION -> current.copy(rotation = value)
                AnimationChannel.SCALE -> current.copy(scale = value)
            }
        }
        return result
    }

    fun applyInterpolation(type: AnimationInterpolation, progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return when (type) {
            AnimationInterpolation.LINEAR -> t
            AnimationInterpolation.EASE_IN -> t * t
            AnimationInterpolation.EASE_OUT -> 1f - (1f - t) * (1f - t)
            AnimationInterpolation.EASE_IN_OUT -> t * t * (3f - 2f * t)
            AnimationInterpolation.BOUNCE -> bounceOut(t)
            AnimationInterpolation.ANTICIPATION -> {
                val tension = 1.70158f
                t * t * ((tension + 1f) * t - tension)
            }
            AnimationInterpolation.SPRING_DAMPING -> {
                val value = 1f - (exp((-6f * t).toDouble()).toFloat() * cos(10f * t))
                val end = 1f - (exp(-6.0).toFloat() * cos(10f))
                value / end
            }
        }
    }

    private fun bounceOut(t: Float): Float {
        val n = 7.5625f
        val d = 2.75f
        return when {
            t < 1f / d -> n * t * t
            t < 2f / d -> {
                val x = t - 1.5f / d
                n * x * x + 0.75f
            }
            t < 2.5f / d -> {
                val x = t - 2.25f / d
                n * x * x + 0.9375f
            }
            else -> {
                val x = t - 2.625f / d
                n * x * x + 0.984375f
            }
        }
    }

    private fun lerp(start: Float, end: Float, t: Float): Float = start + (end - start) * t
}
