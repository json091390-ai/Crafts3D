package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * FABRIK solver for a single parent-child chain. The ROOT remains anchored;
 * intermediate joints and the END joint are repositioned to reach the IK handle.
 */
object ManualRigSolver {
    data class Result(val rig: ManualRig, val reachedTarget: Boolean, val iterations: Int)

    fun solve(rig: ManualRig, handleId: String, maxIterations: Int = 24, tolerance: Float = 0.001f): Result? {
        if (!rig.isValid()) return null
        val handle = rig.ikHandles.firstOrNull { it.id == handleId } ?: return null
        return solveToTarget(rig, handle.targetJointId, handle.position, maxIterations, tolerance)
    }

    /**
     * Solves the root-to-joint chain toward an arbitrary world-space target.
     * Used by independent Bone Handles without creating or conflating an IK Handle.
     * The selected ancestry chain is solved while movable sibling branches inherit the
     * nearest chain joint's rigid transform. Locked branches remain fixed. The root
     * anchor and every chain segment length are preserved.
     */
    fun solveToTarget(
        rig: ManualRig,
        targetJointId: String,
        target: Vector3,
        maxIterations: Int = 24,
        tolerance: Float = 0.001f
    ): Result? {
        if (!rig.isValid() || !target.x.isFinite() || !target.y.isFinite() ||
            !target.z.isFinite() || maxIterations <= 0 || !tolerance.isFinite() || tolerance <= 0f
        ) return null
        val byId = rig.joints.associateBy { it.id }
        val end = byId[targetJointId] ?: return null
        val ancestryChain = mutableListOf<RigJoint>()
        var current: RigJoint? = end
        while (current != null) {
            ancestryChain.add(current)
            current = current.parentJointId?.let(byId::get)
        }
        ancestryChain.reverse()
        if (ancestryChain.size < 2 || ancestryChain.first().role != RigJointRole.ROOT) return null
        // A locked joint is an immovable anchor, not a reason to disable the
        // entire descendant chain. Solve only the movable suffix after the
        // last locked joint. A locked target itself remains non-editable.
        if (ancestryChain.last().locked) return null
        // A limb must not pull the torso or the opposite limbs when its handle
        // moves. The nearest branching ancestor is the limb's structural anchor:
        // sibling branches (neck, opposite arm, legs, etc.) remain fixed while
        // only the selected branch below that joint is solved. Explicitly locked
        // joints still take precedence when they occur farther down the chain.
        val childCounts = rig.joints.mapNotNull { it.parentJointId }
            .groupingBy { it }.eachCount()
        val lockedAnchorIndex = maxOf(0, ancestryChain.indexOfLast { it.locked }) // ROOT is always a hard IK anchor, even if its editor lock toggle is off.
        val branchingAnchorIndex = ancestryChain.dropLast(1)
            .indexOfLast { (childCounts[it.id] ?: 0) > 1 }
        val anchorIndex = maxOf(lockedAnchorIndex, branchingAnchorIndex)
        val chain = ancestryChain.drop(anchorIndex)
        if (chain.size < 2) return null
        val points = chain.map { it.position }.toMutableList()
        val lengths = (0 until points.lastIndex).map { index -> distance(points[index], points[index + 1]) }
        if (lengths.any { !it.isFinite() || it <= 1e-6f }) return null
        val root = points.first()
        val totalLength = lengths.sum()
        if (distance(root, target) >= totalLength) {
            val direction = normalized(subtract(target, root)) ?: return null
            for (i in 1 until points.size) points[i] = add(points[i - 1], scale(direction, lengths[i - 1]))
            val updated = replaceChain(rig, chain, points) ?: return null
            return Result(updated, distance(points.last(), target) <= tolerance, 1)
        }

        var iterations = 0
        while (iterations < maxIterations && distance(points.last(), target) > tolerance) {
            points[points.lastIndex] = target
            for (i in points.lastIndex - 1 downTo 0) {
                val direction = normalized(subtract(points[i], points[i + 1])) ?: return null
                points[i] = add(points[i + 1], scale(direction, lengths[i]))
            }
            points[0] = root
            for (i in 0 until points.lastIndex) {
                val direction = normalized(subtract(points[i + 1], points[i])) ?: return null
                points[i + 1] = add(points[i], scale(direction, lengths[i]))
            }
            iterations++
        }
        val updated = replaceChain(rig, chain, points) ?: return null
        return Result(updated, distance(points.last(), target) <= tolerance, iterations)
    }

    private fun replaceChain(rig: ManualRig, chain: List<RigJoint>, points: List<Vector3>): ManualRig? {
        val solvedPositions = chain.indices.associate { chain[it].id to points[it] }
        val originalById = rig.joints.associateBy { it.id }
        val chainIndexById = chain.indices.associateBy { chain[it].id }

        // Each movable joint owns the orientation of its child branch. Interior
        // joints follow their outgoing segment; the selected end joint follows its
        // incoming segment so attached hands/fingers rotate with the forearm.
        // The locked anchor at index 0 is never rotated.
        val rotationDeltaByChainIndex = mutableMapOf<Int, FloatArray>()
        for (index in 1..chain.lastIndex) {
            val joint = chain[index]
            if (!joint.locked) {
                val segmentStart = if (index == chain.lastIndex) index - 1 else index
                val segmentEnd = segmentStart + 1
                rotationDeltaByChainIndex[index] = shortestArcQuaternion(
                    subtract(chain[segmentEnd].position, chain[segmentStart].position),
                    subtract(points[segmentEnd], points[segmentStart])
                ) ?: continue
            }
        }

        // Propagate a chain joint's rigid rotation through its movable side branches.
        // A locked joint is a hard boundary: it and all descendants remain untouched.
        val updatedJoints = rig.joints.map { joint ->
            val solvedPosition = solvedPositions[joint.id]
            if (solvedPosition != null) {
                val index = chainIndexById[joint.id]
                val delta = index?.let(rotationDeltaByChainIndex::get)
                val rotation = if (delta != null && !joint.locked) {
                    applyWorldRotation(joint.rotation, delta)
                } else joint.rotation
                joint.copy(position = solvedPosition, rotation = rotation)
            } else if (joint.locked) {
                joint
            } else {
                var ancestor = joint.parentJointId?.let(originalById::get)
                var nearestChainIndex: Int? = null
                var blockedByLockedAncestor = false
                val visited = mutableSetOf<String>()
                while (ancestor != null && visited.add(ancestor.id)) {
                    if (ancestor.locked) {
                        blockedByLockedAncestor = true
                        break
                    }
                    nearestChainIndex = chainIndexById[ancestor.id]
                    if (nearestChainIndex != null) break
                    ancestor = ancestor.parentJointId?.let(originalById::get)
                }
                val index = nearestChainIndex
                if (blockedByLockedAncestor || index == null) joint else {
                    val restPivot = chain[index].position
                    val solvedPivot = points[index]
                    val delta = rotationDeltaByChainIndex[index]
                    if (delta != null) {
                        val offset = subtract(joint.position, restPivot)
                        joint.copy(
                            position = add(solvedPivot, rotateVector(offset, delta)),
                            rotation = applyWorldRotation(joint.rotation, delta)
                        )
                    } else {
                        val translation = subtract(solvedPivot, restPivot)
                        joint.copy(position = add(joint.position, translation))
                    }
                }
            }
        }
        return rig.copy(joints = updatedJoints).takeIf { it.isValid() }
    }

    
    /** Returns the shortest world-space rotation carrying one segment direction to another. */
    private fun shortestArcQuaternion(fromDirection: Vector3, toDirection: Vector3): FloatArray? {
        val from = normalized(fromDirection) ?: return null
        val to = normalized(toDirection) ?: return null
        val cosine = dot(from, to).coerceIn(-1f, 1f)
        if (cosine > 0.999999f) return floatArrayOf(0f, 0f, 0f, 1f)
        val axis = if (cosine < -0.999999f) {
            normalized(cross(from, if (kotlin.math.abs(from.x) < 0.8f)
                Vector3(1f, 0f, 0f) else Vector3(0f, 1f, 0f))) ?: return null
        } else normalized(cross(from, to)) ?: return null
        val halfAngle = kotlin.math.acos(cosine) * 0.5f
        val sine = kotlin.math.sin(halfAngle)
        return floatArrayOf(axis.x * sine, axis.y * sine, axis.z * sine, kotlin.math.cos(halfAngle))
    }

    private fun applyWorldRotation(eulerDegrees: Vector3, delta: FloatArray): Vector3 =
        quaternionToEulerDegrees(normalizeQuaternion(multiplyQuaternion(delta, eulerDegreesToQuaternion(eulerDegrees))))

    private fun rotateVector(vector: Vector3, q: FloatArray): Vector3 {
        val u = Vector3(q[0], q[1], q[2])
        val uv = dot(u, vector)
        val uu = dot(u, u)
        val cross = cross(u, vector)
        val w = q[3]
        return Vector3(
            2f * uv * u.x + (w * w - uu) * vector.x + 2f * w * cross.x,
            2f * uv * u.y + (w * w - uu) * vector.y + 2f * w * cross.y,
            2f * uv * u.z + (w * w - uu) * vector.z + 2f * w * cross.z
        )
    }

    private fun eulerDegreesToQuaternion(rotation: Vector3): FloatArray {
        val hx = Math.toRadians(rotation.x.toDouble()).toFloat() * 0.5f
        val hy = Math.toRadians(rotation.y.toDouble()).toFloat() * 0.5f
        val hz = Math.toRadians(rotation.z.toDouble()).toFloat() * 0.5f
        val sx = kotlin.math.sin(hx); val cx = kotlin.math.cos(hx)
        val sy = kotlin.math.sin(hy); val cy = kotlin.math.cos(hy)
        val sz = kotlin.math.sin(hz); val cz = kotlin.math.cos(hz)
        return floatArrayOf(
            sx * cy * cz - cx * sy * sz,
            cx * sy * cz + sx * cy * sz,
            cx * cy * sz - sx * sy * cz,
            cx * cy * cz + sx * sy * sz
        )
    }

    private fun multiplyQuaternion(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
    )

    private fun normalizeQuaternion(q: FloatArray): FloatArray {
        val length = sqrt(q.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        if (!length.isFinite() || length <= 1e-8f) return floatArrayOf(0f, 0f, 0f, 1f)
        return FloatArray(4) { q[it] / length }
    }

    private fun quaternionToEulerDegrees(q: FloatArray): Vector3 {
        val x = q[0]; val y = q[1]; val z = q[2]; val w = q[3]
        val sinr = 2f * (w * x + y * z)
        val cosr = 1f - 2f * (x * x + y * y)
        val sinp = 2f * (w * y - z * x)
        val siny = 2f * (w * z + x * y)
        val cosy = 1f - 2f * (y * y + z * z)
        return Vector3(
            Math.toDegrees(kotlin.math.atan2(sinr, cosr).toDouble()).toFloat(),
            Math.toDegrees(kotlin.math.asin(sinp.coerceIn(-1f, 1f).toDouble())).toFloat(),
            Math.toDegrees(kotlin.math.atan2(siny, cosy).toDouble()).toFloat()
        )
    }

    private fun dot(a: Vector3, b: Vector3) = a.x*b.x + a.y*b.y + a.z*b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y*b.z - a.z*b.y, a.z*b.x - a.x*b.z, a.x*b.y - a.y*b.x
    )
    private fun subtract(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun add(a: Vector3, b: Vector3) = Vector3(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun scale(a: Vector3, s: Float) = Vector3(a.x * s, a.y * s, a.z * s)
    private fun distance(a: Vector3, b: Vector3) = sqrt(
        (a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y) + (a.z - b.z) * (a.z - b.z)
    )
    private fun normalized(v: Vector3): Vector3? {
        val length = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
        return if (!length.isFinite() || length <= 1e-7f) null else scale(v, 1f / length)
    }
}
