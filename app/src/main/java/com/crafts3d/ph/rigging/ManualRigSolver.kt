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
     * Only joints on the selected ancestry chain are repositioned; sibling branches
     * are left untouched. The root anchor and every chain segment length are preserved.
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
        val anchorIndex = ancestryChain.indexOfLast { it.locked }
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

        // Propagate each solved joint's translation through movable side branches.
        // A locked joint is a fixed boundary: neither it nor anything beneath it
        // is translated as a side effect of moving an ancestor.
        val updatedJoints = rig.joints.map { joint ->
            val solvedPosition = solvedPositions[joint.id]
            if (solvedPosition != null) {
                val chainIndex = chainIndexById[joint.id]
                // The anchored root keeps its imported orientation. For every movable
                // joint with a child in the solved chain, rotate its world orientation
                // by the minimal delta that carries the original segment direction
                // onto the solved direction. Position-only FABRIK leaves the skinning
                // palette stale and causes limbs to bend in the wrong direction.
                val solvedRotation = if (chainIndex != null && chainIndex > 0 && !joint.locked) {
                    // A joint's skinning orientation follows the incoming bone segment
                    // (parent -> this joint). The root remains the fixed orientation
                    // anchor; each movable child joint receives the segment's bend.
                    rotateJointOrientation(
                        joint.rotation,
                        subtract(chain[chainIndex].position, chain[chainIndex - 1].position),
                        subtract(points[chainIndex], points[chainIndex - 1])
                    )
                } else joint.rotation
                joint.copy(position = solvedPosition, rotation = solvedRotation)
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
                    val delta = subtract(points[index], chain[index].position)
                    joint.copy(position = add(joint.position, delta))
                }
            }
        }
        return rig.copy(joints = updatedJoints).takeIf { it.isValid() }
    }

    
    /**
     * Applies a shortest-arc world-space rotation to a joint while preserving its
     * existing twist as much as possible. Rotations in imported rigs are stored as
     * world Euler angles by the glTF adapter and consumed as absolute skinning poses.
     */
    private fun rotateJointOrientation(
        eulerDegrees: Vector3,
        restDirection: Vector3,
        solvedDirection: Vector3
    ): Vector3 {
        val from = normalized(restDirection) ?: return eulerDegrees
        val to = normalized(solvedDirection) ?: return eulerDegrees
        val dot = dot(from, to).coerceIn(-1f, 1f)
        if (dot > 0.999999f) return eulerDegrees

        val axis = if (dot < -0.999999f) {
            normalized(cross(from, if (kotlin.math.abs(from.x) < 0.8f)
                Vector3(1f, 0f, 0f) else Vector3(0f, 1f, 0f))) ?: return eulerDegrees
        } else {
            normalized(cross(from, to)) ?: return eulerDegrees
        }
        val halfAngle = kotlin.math.acos(dot) * 0.5f
        val sinHalf = kotlin.math.sin(halfAngle)
        val delta = floatArrayOf(
            axis.x * sinHalf, axis.y * sinHalf, axis.z * sinHalf,
            kotlin.math.cos(halfAngle)
        )
        val original = eulerDegreesToQuaternion(eulerDegrees)
        val rotated = normalizeQuaternion(multiplyQuaternion(delta, original))
        return quaternionToEulerDegrees(rotated)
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
