package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import kotlin.math.max
import kotlin.math.sqrt

/**
 * CPU linear-blend skinning for a single-chain rig.
 *
 * Mesh positions and joint positions must be in the same object-local coordinate space.
 * The binding captures the undeformed mesh and rest pose once; every deformation is
 * calculated from that immutable rest state to avoid cumulative vertex drift.
 */
class ManualRigSkinBinding private constructor(
    val objectId: String,
    private val restPositions: List<Float>,
    private val restJointPositions: Map<String, Vector3>,
    private val boneIds: List<Pair<String, String>>
) {
    fun originalMesh(): List<Float> = restPositions.toList()

    fun deform(currentJointPositions: Map<String, Vector3>): List<Float>? {
        if (boneIds.isEmpty() || restPositions.size % 3 != 0) return null
        val transforms = boneIds.map { (parentId, childId) ->
            val restA = restJointPositions[parentId] ?: return null
            val restB = restJointPositions[childId] ?: return null
            val currentA = currentJointPositions[parentId] ?: return null
            val currentB = currentJointPositions[childId] ?: return null
            BoneTransform(restA, restB, currentA, currentB)
        }
        if (transforms.any { !it.isValid }) return null

        val output = ArrayList<Float>(restPositions.size)
        var index = 0
        while (index < restPositions.size) {
            val point = Vector3(restPositions[index], restPositions[index + 1], restPositions[index + 2])
            val influences = transforms.mapIndexed { boneIndex, bone ->
                boneIndex to pointSegmentDistanceSquared(point, bone.restStart, bone.restEnd)
            }.sortedBy { it.second }.take(2)

            val rawWeights = influences.map { 1f / max(it.second, 1e-6f) }
            val weightSum = rawWeights.sum().takeIf { it.isFinite() && it > 0f } ?: return null
            var x = 0f
            var y = 0f
            var z = 0f
            influences.forEachIndexed { influenceIndex, influence ->
                val transformed = transforms[influence.first].apply(point)
                val weight = rawWeights[influenceIndex] / weightSum
                x += transformed.x * weight
                y += transformed.y * weight
                z += transformed.z * weight
            }
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
            output += x
            output += y
            output += z
            index += 3
        }
        return output
    }

    private data class BoneTransform(
        val restStart: Vector3,
        val restEnd: Vector3,
        val currentStart: Vector3,
        val currentEnd: Vector3
    ) {
        private val restDirection = subtract(restEnd, restStart)
        private val currentDirection = subtract(currentEnd, currentStart)
        val isValid = restDirection.length() > 1e-6f &&
            currentDirection.length() > 1e-6f &&
            listOf(restStart, restEnd, currentStart, currentEnd).all { it.isFinite() }

        fun apply(point: Vector3): Vector3 {
            val local = subtract(point, restStart)
            val rotated = rotateFromTo(local, restDirection, currentDirection)
            return add(currentStart, rotated)
        }
    }

    companion object {
        fun create(
            objectId: String,
            positions: List<Float>,
            rig: ManualRig,
            jointPositionsInMeshSpace: Map<String, Vector3> = rig.joints.associate { it.id to it.position }
        ): ManualRigSkinBinding? {
            if (objectId.isBlank() || positions.isEmpty() || positions.size % 3 != 0 || !rig.isValid()) return null
            if (positions.any { !it.isFinite() }) return null
            val bones = rig.joints.mapNotNull { child ->
                child.parentJointId?.let { parentId -> parentId to child.id }
            }
            if (bones.isEmpty() || bones.any { (a, b) -> a !in jointPositionsInMeshSpace || b !in jointPositionsInMeshSpace }) return null
            val rest = jointPositionsInMeshSpace.toMap()
            if (rest.values.any { !it.isFinite() }) return null
            return ManualRigSkinBinding(objectId, positions.toList(), rest, bones)
        }
    }
}

private fun pointSegmentDistanceSquared(point: Vector3, start: Vector3, end: Vector3): Float {
    val segment = subtract(end, start)
    val lengthSquared = dot(segment, segment)
    if (lengthSquared <= 1e-12f) return dot(subtract(point, start), subtract(point, start))
    val t = (dot(subtract(point, start), segment) / lengthSquared).coerceIn(0f, 1f)
    val closest = add(start, scale(segment, t))
    val delta = subtract(point, closest)
    return dot(delta, delta)
}

private fun rotateFromTo(vector: Vector3, from: Vector3, to: Vector3): Vector3 {
    val a = normalize(from)
    val b = normalize(to)
    val cosine = dot(a, b).coerceIn(-1f, 1f)
    if (cosine > 0.999999f) return vector
    val axis = if (cosine < -0.999999f) {
        normalize(cross(a, if (kotlin.math.abs(a.x) < 0.8f) Vector3(1f, 0f, 0f) else Vector3(0f, 1f, 0f)))
    } else {
        normalize(cross(a, b))
    }
    val angle = kotlin.math.acos(cosine)
    val c = kotlin.math.cos(angle)
    val s = kotlin.math.sin(angle)
    return add(add(scale(vector, c), scale(cross(axis, vector), s)), scale(axis, dot(axis, vector) * (1f - c)))
}

private fun normalize(v: Vector3): Vector3 {
    val length = v.length().coerceAtLeast(1e-12f)
    return scale(v, 1f / length)
}
private fun subtract(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)
private fun add(a: Vector3, b: Vector3) = Vector3(a.x + b.x, a.y + b.y, a.z + b.z)
private fun scale(a: Vector3, s: Float) = Vector3(a.x * s, a.y * s, a.z * s)
private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
private fun cross(a: Vector3, b: Vector3) = Vector3(
    a.y * b.z - a.z * b.y,
    a.z * b.x - a.x * b.z,
    a.x * b.y - a.y * b.x
)
private fun Vector3.length() = sqrt(x * x + y * y + z * z)
private fun Vector3.isFinite() = x.isFinite() && y.isFinite() && z.isFinite()
