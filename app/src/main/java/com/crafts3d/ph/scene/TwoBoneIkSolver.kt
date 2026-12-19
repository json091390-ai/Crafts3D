package com.crafts3d.ph.scene

import kotlin.math.abs
import kotlin.math.sqrt

/** Small immutable vector used by the two-bone IK solver. */
data class IkVector3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(other: IkVector3) = IkVector3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: IkVector3) = IkVector3(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Float) = IkVector3(x * scale, y * scale, z * scale)
    fun dot(other: IkVector3) = x * other.x + y * other.y + z * other.z
    fun cross(other: IkVector3) = IkVector3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x
    )
    fun length() = sqrt(dot(this))
    fun normalizedOr(fallback: IkVector3): IkVector3 {
        val length = length()
        return if (length > 1e-6f && length.isFinite()) this * (1f / length) else fallback
    }
}

/** Result of solving a root -> middle -> end chain in world space. */
data class TwoBoneIkResult(
    val middlePosition: IkVector3,
    val endPosition: IkVector3,
    val reachable: Boolean
)

/**
 * Analytic two-bone IK using the law of cosines.
 *
 * The pole is a POSITION, not a direction: its projection onto the plane
 * perpendicular to the root-to-target direction selects the bend side.
 * Segment lengths are preserved, and unreachable targets are clamped safely.
 */
object TwoBoneIkSolver {
    fun solve(
        root: IkVector3,
        middle: IkVector3,
        end: IkVector3,
        target: IkVector3,
        pole: IkVector3
    ): TwoBoneIkResult? {
        val upper = (middle - root).length()
        val lower = (end - middle).length()
        if (!upper.isFinite() || !lower.isFinite() || upper <= 1e-5f || lower <= 1e-5f) return null

        val rawTarget = target - root
        val rawDistance = rawTarget.length()
        val direction = rawTarget.normalizedOr((end - root).normalizedOr(IkVector3(0f, 0f, 1f)))
        val minimum = abs(upper - lower) + 1e-4f
        val maximum = upper + lower - 1e-4f
        val distance = rawDistance.coerceIn(minimum, maximum)
        val bendVector = pole - root
        val projectedPole = bendVector - direction * bendVector.dot(direction)
        var bendDirection = projectedPole.normalizedOr(IkVector3(0f, 0f, 0f))
        if (bendDirection.length() <= 1e-5f) {
            val fallback = if (abs(direction.y) < 0.9f) IkVector3(0f, 1f, 0f) else IkVector3(1f, 0f, 0f)
            bendDirection = (fallback - direction * fallback.dot(direction)).normalizedOr(IkVector3(1f, 0f, 0f))
        }

        val along = (upper * upper - lower * lower + distance * distance) / (2f * distance)
        val heightSquared = (upper * upper - along * along).coerceAtLeast(0f)
        val height = sqrt(heightSquared)
        val solvedEnd = root + direction * distance
        val solvedMiddle = root + direction * along + bendDirection * height
        if (listOf(solvedMiddle.x, solvedMiddle.y, solvedMiddle.z, solvedEnd.x, solvedEnd.y, solvedEnd.z).any { !it.isFinite() }) return null
        return TwoBoneIkResult(solvedMiddle, solvedEnd, rawDistance <= maximum && rawDistance >= minimum)
    }
}
