package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3

/** Pure cubic-Bezier editing operations, kept independent of Android viewport classes. */
object BezierPathEditing {
    /**
     * Splits one cubic segment using De Casteljau's algorithm.
     * Returns the updated start anchor, inserted anchor, and updated end anchor.
     * The resulting two segments trace exactly the same curve as the original.
     */
    fun splitSegment(
        start: BezierPathPoint,
        end: BezierPathPoint,
        parameter: Float
    ): Triple<BezierPathPoint, BezierPathPoint, BezierPathPoint>? {
        if (!parameter.isFinite() || parameter <= 0f || parameter >= 1f) return null
        val p0 = start.position
        val p1 = p0 + start.outgoingHandle
        val p3 = end.position
        val p2 = p3 + end.incomingHandle
        fun mix(a: Vector3, b: Vector3) = Vector3(
            a.x + (b.x - a.x) * parameter,
            a.y + (b.y - a.y) * parameter,
            a.z + (b.z - a.z) * parameter
        )
        val q0 = mix(p0, p1)
        val q1 = mix(p1, p2)
        val q2 = mix(p2, p3)
        val r0 = mix(q0, q1)
        val r1 = mix(q1, q2)
        val split = mix(r0, r1)
        fun minus(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)
        return Triple(
            start.copy(outgoingHandle = minus(q0, p0)),
            BezierPathPoint(
                position = split,
                incomingHandle = minus(r0, split),
                outgoingHandle = minus(r1, split)
            ),
            end.copy(incomingHandle = minus(q2, p3))
        )
    }

    private operator fun Vector3.plus(other: Vector3) =
        Vector3(x + other.x, y + other.y, z + other.z)
}
