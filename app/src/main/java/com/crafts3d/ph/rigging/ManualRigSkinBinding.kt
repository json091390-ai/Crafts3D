package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import kotlin.math.max
import kotlin.math.sqrt

/**
 * CPU mesh deformation from connected bone segments and independently attached
 * point-control Bones. Rest data is immutable so repeated drags never accumulate drift.
 * All positions are expressed in the bound object's local coordinate space.
 */
class ManualRigSkinBinding private constructor(
    val objectId: String,
    private val restPositions: List<Float>,
    private val restJointPositions: Map<String, Vector3>,
    private val boneIds: List<Pair<String, String>>,
    private val precomputedBoneInfluences: List<List<Pair<Int, Float>>>,
    private val pointControlIds: List<String>,
    private val pointVertexWeights: Map<String, Map<Int, Float>>
) {
    val attachedPointControlIds: List<String> get() = pointControlIds.toList()

    fun withoutPointControls(ids: Collection<String>): ManualRigSkinBinding? {
        val removed = ids.toSet()
        val remainingIds = pointControlIds.filterNot { it in removed }
        if (boneIds.isEmpty() && remainingIds.isEmpty()) return null
        return ManualRigSkinBinding(
            objectId,
            restPositions,
            restJointPositions,
            boneIds,
            precomputedBoneInfluences,
            remainingIds,
            pointVertexWeights.filterKeys { it in remainingIds }
        )
    }

    fun originalMesh(): List<Float> = restPositions.toList()

    fun deform(currentJointPositions: Map<String, Vector3>): List<Float>? {
        if ((boneIds.isEmpty() && pointControlIds.isEmpty()) || restPositions.size % 3 != 0) return null
        val transforms = boneIds.map { (parentId, childId) ->
            val restA = restJointPositions[parentId] ?: return null
            val restB = restJointPositions[childId] ?: return null
            val currentA = currentJointPositions[parentId] ?: return null
            val currentB = currentJointPositions[childId] ?: return null
            BoneTransform(restA, restB, currentA, currentB)
        }
        if (transforms.any { !it.isValid }) return null
        val pointDeltas = pointControlIds.associateWith { id ->
            val rest = restJointPositions[id] ?: return null
            val current = currentJointPositions[id] ?: return null
            subtract(current, rest)
        }
        val output = ArrayList<Float>(restPositions.size)
        var vertexIndex = 0
        while (vertexIndex < restPositions.size / 3) {
            val offset = vertexIndex * 3
            val point = Vector3(restPositions[offset], restPositions[offset + 1], restPositions[offset + 2])
            var x = point.x
            var y = point.y
            var z = point.z
            val influences = precomputedBoneInfluences.getOrNull(vertexIndex).orEmpty()
            if (influences.isNotEmpty()) {
                x = 0f; y = 0f; z = 0f
                influences.forEach { (boneIndex, weight) ->
                    val transformed = transforms.getOrNull(boneIndex)?.apply(point) ?: return null
                    x += transformed.x * weight; y += transformed.y * weight; z += transformed.z * weight
                }
            }
            // Point controls pin the nearest mesh vertices and softly influence their
            // immediate neighbours. Each point has its own sparse per-vertex weights.
            pointControlIds.forEach { id ->
                val weight = pointVertexWeights[id]?.get(vertexIndex) ?: 0f
                if (weight > 0f) {
                    val delta = pointDeltas[id] ?: return null
                    x += delta.x * weight; y += delta.y * weight; z += delta.z * weight
                }
            }
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
            output += x; output += y; output += z
            vertexIndex++
        }
        return output
    }

    private data class BoneTransform(
        val restStart: Vector3, val restEnd: Vector3,
        val currentStart: Vector3, val currentEnd: Vector3
    ) {
        private val restDirection = subtract(restEnd, restStart)
        private val currentDirection = subtract(currentEnd, currentStart)
        val isValid = restDirection.length() > 1e-6f &&
            currentDirection.length() > 1e-6f &&
            listOf(restStart, restEnd, currentStart, currentEnd).all { it.isFinite() }
        fun apply(point: Vector3): Vector3 =
            add(currentStart, rotateFromTo(subtract(point, restStart), restDirection, currentDirection))
    }

    companion object {
        fun create(
            objectId: String,
            positions: List<Float>,
            rig: ManualRig,
            jointPositionsInMeshSpace: Map<String, Vector3> = rig.joints.associate { it.id to it.position },
            pointControlJointIds: Collection<String> = emptyList()
        ): ManualRigSkinBinding? {
            if (objectId.isBlank() || positions.isEmpty() || positions.size % 3 != 0 || !rig.isValid()) return null
            if (positions.any { !it.isFinite() }) return null
            val bones = rig.joints.mapNotNull { child ->
                child.parentJointId?.let { parentId -> parentId to child.id }
            }
            val pointIds = pointControlJointIds.distinct()
            if (bones.isEmpty() && pointIds.isEmpty()) return null
            if (bones.any { (a, b) -> a !in jointPositionsInMeshSpace || b !in jointPositionsInMeshSpace } ||
                pointIds.any { id -> rig.joints.none { it.id == id && it.parentJointId == null } ||
                    id !in jointPositionsInMeshSpace }) return null
            val rest = jointPositionsInMeshSpace.toMap()
            if (rest.values.any { !it.isFinite() }) return null
            val vertexCount = positions.size / 3
            // Render meshes may duplicate the same geometric vertex for separate
            // triangle faces (common on hard-edged primitives such as a Cube).
            // Build influence weights per unique position, then apply each weight
            // to every duplicate index so deformation cannot split face seams.
            val vertexIndicesByPosition = linkedMapOf<Triple<Float, Float, Float>, MutableList<Int>>()
            for (index in 0 until vertexCount) {
                val offset = index * 3
                val key = Triple(positions[offset], positions[offset + 1], positions[offset + 2])
                vertexIndicesByPosition.getOrPut(key) { mutableListOf() }.add(index)
            }
            val uniqueVertices = vertexIndicesByPosition.keys.map { key ->
                val point = Vector3(key.first, key.second, key.third)
                key to point
            }
            // Compute nearest bone-segment influences once at bind time. The previous
            // implementation sorted every bone segment for every vertex on every
            // drag frame, making camera/IK interaction scale as O(vertices*bones*log bones).
            val restBoneSegments = bones.map { (parentId, childId) ->
                rest[parentId]!! to rest[childId]!!
            }
            val boneInfluences = positions.indices.step(3).map { offset ->
                val point = Vector3(positions[offset], positions[offset + 1], positions[offset + 2])
                restBoneSegments.mapIndexed { boneIndex, segment ->
                    boneIndex to pointSegmentDistanceSquared(point, segment.first, segment.second)
                }.sortedBy { it.second }.take(2).let { nearest ->
                    val raw = nearest.map { 1f / max(it.second, 1e-6f) }
                    val total = raw.sum()
                    if (!total.isFinite() || total <= 0f) emptyList()
                    else nearest.mapIndexed { index, pair -> pair.first to (raw[index] / total) }
                }
            }
            val pointWeights = pointIds.associateWith { id ->
                val control = rest[id]!!
                val sorted = uniqueVertices.map { (key, point) ->
                    key to distanceSquared(point, control)
                }.sortedBy { it.second }
                val nearestDistance = sorted.first().second
                val nearestKey = sorted.first().first
                val nearestVertex = Vector3(nearestKey.first, nearestKey.second, nearestKey.third)
                val localSpacingSquared = sorted.asSequence().drop(1)
                    .map { pair ->
                        val key = pair.first
                        distanceSquared(nearestVertex, Vector3(key.first, key.second, key.third))
                    }.firstOrNull { it > 1e-6f } ?: 1e-4f
                val influenceRadiusSquared = if (nearestDistance <= 1e-6f) {
                    localSpacingSquared * 1.56f
                } else {
                    nearestDistance * 4f
                }
                // Select up to four unique geometric vertices, then mirror each
                // influence onto all face-local duplicates of that vertex.
                val nearest = sorted.take(minOf(4, uniqueVertices.size))
                    .filter { it.second <= max(influenceRadiusSquared, 1e-6f) }
                val raw = nearest.map { 1f / max(it.second, 1e-5f) }
                val sum = raw.sum().coerceAtLeast(1e-6f)
                buildMap {
                    nearest.forEachIndexed { index, pair ->
                        val weight = raw[index] / sum
                        vertexIndicesByPosition[pair.first].orEmpty().forEach { vertexIndex ->
                            put(vertexIndex, weight)
                        }
                    }
                }
            }
            return ManualRigSkinBinding(objectId, positions.toList(), rest, bones, boneInfluences, pointIds, pointWeights)
        }
    }
}

private fun pointSegmentDistanceSquared(point: Vector3, start: Vector3, end: Vector3): Float {
    val segment = subtract(end, start)
    val lengthSquared = dot(segment, segment)
    if (lengthSquared <= 1e-12f) return dot(subtract(point, start), subtract(point, start))
    val t = (dot(subtract(point, start), segment) / lengthSquared).coerceIn(0f, 1f)
    val delta = subtract(point, add(start, scale(segment, t)))
    return dot(delta, delta)
}
private fun rotateFromTo(vector: Vector3, from: Vector3, to: Vector3): Vector3 {
    val a = normalize(from); val b = normalize(to)
    val cosine = dot(a, b).coerceIn(-1f, 1f)
    if (cosine > 0.999999f) return vector
    val axis = if (cosine < -0.999999f) normalize(cross(a, if (kotlin.math.abs(a.x) < 0.8f) Vector3(1f,0f,0f) else Vector3(0f,1f,0f))) else normalize(cross(a,b))
    val angle = kotlin.math.acos(cosine); val c = kotlin.math.cos(angle); val s = kotlin.math.sin(angle)
    return add(add(scale(vector,c),scale(cross(axis,vector),s)),scale(axis,dot(axis,vector)*(1f-c)))
}
private fun normalize(v: Vector3): Vector3 = scale(v, 1f / v.length().coerceAtLeast(1e-12f))
private fun subtract(a: Vector3,b: Vector3)=Vector3(a.x-b.x,a.y-b.y,a.z-b.z)
private fun add(a: Vector3,b: Vector3)=Vector3(a.x+b.x,a.y+b.y,a.z+b.z)
private fun scale(a: Vector3,s: Float)=Vector3(a.x*s,a.y*s,a.z*s)
private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
private fun cross(a: Vector3,b: Vector3)=Vector3(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x)
private fun distanceSquared(a: Vector3,b: Vector3)=dot(subtract(a,b),subtract(a,b))
private fun Vector3.length()=sqrt(x*x+y*y+z*z)
private fun Vector3.isFinite()=x.isFinite()&&y.isFinite()&&z.isFinite()
