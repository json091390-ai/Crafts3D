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
        if (!rig.isValid() || maxIterations <= 0 || !tolerance.isFinite() || tolerance <= 0f) return null
        val handle = rig.ikHandles.firstOrNull { it.id == handleId } ?: return null
        val byId = rig.joints.associateBy { it.id }
        val end = byId[handle.targetJointId] ?: return null
        val chain = mutableListOf<RigJoint>()
        var current: RigJoint? = end
        while (current != null) {
            chain.add(current)
            current = current.parentJointId?.let(byId::get)
        }
        chain.reverse()
        if (chain.size < 2 || chain.first().role != RigJointRole.ROOT) return null

        val points = chain.map { it.position }.toMutableList()
        val lengths = (0 until points.lastIndex).map { index -> distance(points[index], points[index + 1]) }
        if (lengths.any { !it.isFinite() || it <= 1e-6f }) return null
        val root = points.first()
        val totalLength = lengths.sum()
        val target = handle.position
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
        val positions = chain.indices.associate { chain[it].id to points[it] }
        return rig.copy(joints = rig.joints.map { joint ->
            positions[joint.id]?.let { joint.copy(position = it) } ?: joint
        }).takeIf { it.isValid() }
    }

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
