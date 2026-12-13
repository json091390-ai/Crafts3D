package com.crafts3d.ph.animation

import android.opengl.Matrix
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.Vector3
import java.util.UUID
import kotlin.math.sqrt
import kotlin.math.pow

/**
 * A cubic-Bezier anchor. Handles are offsets from the anchor in local scene space.
 * The first point's incoming handle and last point's outgoing handle are retained
 * so editing the path never loses user-authored control data.
 */
data class BezierPathPoint(
    val position: Vector3,
    val incomingHandle: Vector3 = Vector3(),
    val outgoingHandle: Vector3 = Vector3()
)

/** A named, independently editable path in the scene. */
data class BezierMotionPath(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Path",
    val points: List<BezierPathPoint>,
    val parentObjectId: String? = null
) {
    fun isValid(): Boolean =
        id.isNotBlank() &&
            name.isNotBlank() &&
            points.size in 2..MAX_PATH_POINTS &&
            points.all { point ->
                point.position.isFiniteVector() &&
                    point.incomingHandle.isFiniteVector() &&
                    point.outgoingHandle.isFiniteVector()
            }

    companion object {
        const val MAX_PATH_POINTS = 256
    }
}

fun BezierMotionPath.toWorldSpace(
    scene: SceneManager,
    ownerWorldMatrixOverride: FloatArray? = null
): BezierMotionPath? {
    val ownerId = parentObjectId ?: return this
    val matrix = ownerWorldMatrixOverride?.copyOf() ?: scene.worldMatrix(ownerId) ?: return null
    fun transform(value: Vector3, position: Boolean): Vector3? {
        val out = FloatArray(4)
        Matrix.multiplyMV(out, 0, matrix, 0, floatArrayOf(value.x, value.y, value.z, if (position) 1f else 0f), 0)
        if (!position) return Vector3(out[0], out[1], out[2])
        if (kotlin.math.abs(out[3]) < 0.000001f) return null
        return Vector3(out[0] / out[3], out[1] / out[3], out[2] / out[3])
    }
    val worldPoints = points.map { point ->
        point.copy(
            position = transform(point.position, true) ?: return null,
            incomingHandle = transform(point.incomingHandle, false) ?: return null,
            outgoingHandle = transform(point.outgoingHandle, false) ?: return null
        )
    }
    return copy(points = worldPoints, parentObjectId = null)
}

/** Per-scene-target binding. The legacy cameraId field now stores any transformable scene target ID. */
data class PathMotionAttachment(
    val cameraId: String,
    val pathId: String,
    val startFrame: Int = 0,
    val endFrame: Int = 100,
    val speed: Float = 1f,
    val loop: Boolean = false,
    val reverse: Boolean = false,
    val lookAhead: Boolean = true,
    val lookAheadDistance: Float = 1f,
    val rotationOffset: Vector3 = Vector3(),
    /** World-space vertical correction for foot/ground contact; zero preserves legacy motion. */
    val groundContactOffset: Float = 0f
) {
    /** Generic target ID; cameraId is retained for schema/source compatibility with existing projects. */
    val targetId: String get() = cameraId

    fun isValid(): Boolean =
        targetId.isNotBlank() &&
            pathId.isNotBlank() &&
            endFrame > startFrame &&
            speed.isFinite() && speed in MIN_SPEED..MAX_SPEED &&
            lookAheadDistance.isFinite() && lookAheadDistance in 0f..MAX_LOOK_AHEAD &&
            rotationOffset.isFiniteVector() &&
            groundContactOffset.isFinite() && groundContactOffset in -100_000f..100_000f

    companion object {
        const val MIN_SPEED = 0.01f
        const val MAX_SPEED = 100f
        const val MAX_LOOK_AHEAD = 100_000f
    }
}

/** Result for one camera at one timeline frame. */
data class PathMotionSample(
    val position: Vector3,
    /** Unit tangent in the direction of travel, before camera rotation offset. */
    val direction: Vector3,
    /** World-space target for the camera to look toward. */
    val lookAtTarget: Vector3,
    /** Normalized distance along the path, from 0 to 1. */
    val progress: Float
)

/**
 * Stateless cubic-Bezier path evaluator. Arc-length sampling keeps motion approximately
 * constant-speed even when control handles produce uneven parameterization.
 */
object PathMotionEvaluator {
    private const val SAMPLES_PER_SEGMENT = 64
    private const val EPSILON = 0.000001f

    private data class ArcSample(val segment: Int, val t: Float, val distance: Float)
    private data class PathTable(val samples: List<ArcSample>, val length: Float)

    fun evaluate(
        path: BezierMotionPath,
        attachment: PathMotionAttachment,
        frame: Int
    ): PathMotionSample? = evaluateAtFrame(path, attachment, frame.toDouble())

    /**
     * Evaluates a path on the scene's millisecond clock. Duration controls elapsed
     * time; FPS is deliberately not used here because it only controls render cadence.
     * Smoothness 1.0 is linear; values below/above 1 bias acceleration/deceleration.
     */
    fun evaluateAtTime(
        path: BezierMotionPath,
        attachment: PathMotionAttachment,
        timeMs: Long,
        settings: PathMotionTimelineSettings
    ): PathMotionSample? {
        if (!settings.isValid()) return null
        val elapsedMs = timeMs.coerceAtLeast(0L)
        val normalized = if (attachment.loop) {
            (elapsedMs.toDouble() / settings.durationMs.toDouble()) % 1.0
        } else {
            (elapsedMs.toDouble() / settings.durationMs.toDouble()).coerceIn(0.0, 1.0)
        }
        // Match Shape Transform smoothness: >1 eases in; <1 eases out.
        val exponent = 2.0.pow((settings.smoothness - 1f).toDouble())
        val eased = normalized.pow(exponent)
        val frameSpan = (attachment.endFrame - attachment.startFrame).toDouble()
        val frame = attachment.startFrame.toDouble() + eased * frameSpan
        return evaluateAtFrame(path, attachment, frame)
    }

    private fun evaluateAtFrame(
        path: BezierMotionPath,
        attachment: PathMotionAttachment,
        frame: Double
    ): PathMotionSample? {
        if (!path.isValid() || !attachment.isValid() || attachment.pathId != path.id) return null
        val table = buildArcTable(path)
        if (table.length <= EPSILON) return null

        val elapsedFrames = (frame - attachment.startFrame.toDouble()).coerceAtLeast(0.0)
        val duration = (attachment.endFrame - attachment.startFrame).toDouble()
        val rawProgress = elapsedFrames * attachment.speed.toDouble() / duration
        val timedProgress = if (attachment.loop) {
            rawProgress - kotlin.math.floor(rawProgress)
        } else {
            rawProgress.coerceIn(0.0, 1.0)
        }.toFloat()
        val progress = if (attachment.reverse) 1f - timedProgress else timedProgress

        val distance = table.length * progress
        val position = pointAtDistance(path, table, distance)
        val pathTangent = tangentAtDistance(path, table, distance)
        val tangent = if (attachment.reverse) pathTangent * -1f else pathTangent
        val lookDistance = if (attachment.lookAhead) {
            (distance + if (attachment.reverse) -attachment.lookAheadDistance else attachment.lookAheadDistance)
                .coerceIn(0f, table.length)
        } else {
            distance
        }
        val hasLookAheadTarget = attachment.lookAhead &&
            kotlin.math.abs(lookDistance - distance) > EPSILON
        val target = if (hasLookAheadTarget) {
            pointAtDistance(path, table, lookDistance)
        } else {
            position + tangent
        }
        return PathMotionSample(position, tangent, target, progress)
    }

    private fun buildArcTable(path: BezierMotionPath): PathTable {
        val samples = ArrayList<ArcSample>()
        var total = 0f
        var previous: Vector3? = null
        for (segment in 0 until path.points.lastIndex) {
            for (step in 0..SAMPLES_PER_SEGMENT) {
                if (segment > 0 && step == 0) continue
                val t = step.toFloat() / SAMPLES_PER_SEGMENT
                val point = cubicPoint(path.points[segment], path.points[segment + 1], t)
                if (previous != null) total += (point - previous).length()
                samples += ArcSample(segment, t, total)
                previous = point
            }
        }
        return PathTable(samples, total)
    }

    private fun pointAtDistance(path: BezierMotionPath, table: PathTable, distance: Float): Vector3 {
        val target = distance.coerceIn(0f, table.length)
        val upper = table.samples.indexOfFirst { it.distance >= target }
        if (upper <= 0) return cubicPoint(path.points[0], path.points[1], 0f)
        val a = table.samples[upper - 1]
        val b = table.samples[upper]
        val span = b.distance - a.distance
        val fraction = if (span <= EPSILON) 0f else (target - a.distance) / span
        val t = a.t + (b.t - a.t) * fraction
        return cubicPoint(path.points[a.segment], path.points[a.segment + 1], t)
    }

    private fun tangentAtDistance(path: BezierMotionPath, table: PathTable, distance: Float): Vector3 {
        val target = distance.coerceIn(0f, table.length)
        val upper = table.samples.indexOfFirst { it.distance >= target }
        val sample = if (upper < 0) table.samples.last() else table.samples[upper]
        val tangent = cubicTangent(path.points[sample.segment], path.points[sample.segment + 1], sample.t).normalized()
        if (tangent.length() > EPSILON) return tangent
        val fallback = (path.points.last().position - path.points.first().position).normalized()
        return if (fallback.length() > EPSILON) fallback else Vector3(0f, 0f, -1f)
    }

    private fun cubicPoint(a: BezierPathPoint, b: BezierPathPoint, t: Float): Vector3 {
        val p0 = a.position
        val p1 = p0 + a.outgoingHandle
        val p3 = b.position
        val p2 = p3 + b.incomingHandle
        val u = 1f - t
        return p0 * (u * u * u) +
            p1 * (3f * u * u * t) +
            p2 * (3f * u * t * t) +
            p3 * (t * t * t)
    }

    private fun cubicTangent(a: BezierPathPoint, b: BezierPathPoint, t: Float): Vector3 {
        val p0 = a.position
        val p1 = p0 + a.outgoingHandle
        val p3 = b.position
        val p2 = p3 + b.incomingHandle
        val u = 1f - t
        return (p1 - p0) * (3f * u * u) +
            (p2 - p1) * (6f * u * t) +
            (p3 - p2) * (3f * t * t)
    }

    private operator fun Vector3.plus(other: Vector3) =
        Vector3(x + other.x, y + other.y, z + other.z)

    private operator fun Vector3.minus(other: Vector3) =
        Vector3(x - other.x, y - other.y, z - other.z)

    private operator fun Vector3.times(scale: Float) =
        Vector3(x * scale, y * scale, z * scale)

    private fun Vector3.length() = sqrt(x * x + y * y + z * z)

    private fun Vector3.normalized(): Vector3 {
        val magnitude = length()
        return if (magnitude <= EPSILON) Vector3() else this * (1f / magnitude)
    }
}

private fun Vector3.isFiniteVector(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

private operator fun Vector3.plus(other: Vector3) =
    Vector3(x + other.x, y + other.y, z + other.z)

private operator fun Vector3.minus(other: Vector3) =
    Vector3(x - other.x, y - other.y, z - other.z)
