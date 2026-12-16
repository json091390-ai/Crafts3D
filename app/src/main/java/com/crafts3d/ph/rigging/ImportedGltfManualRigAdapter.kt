package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.asin
import kotlin.math.sqrt

/**
 * Converts one glTF skin's joint-node subset into the editor's ManualRig data model.
 * Non-joint transform nodes are traversed for world positions; bone links connect to
 * the nearest ancestor that is itself listed in the skin's joints array.
 */
object ImportedGltfManualRigAdapter {
    /**
     * Builds one editor rig for every skin referenced by this imported model.
     * Each skin keeps its own stable joint IDs; independent skin roots remain
     * separate branches in the combined ManualRig.
     */
    fun toCombinedManualRig(
        structure: ImportedGltfRigStructure,
        skinIndices: Collection<Int>,
        assetId: String,
        sceneObjectParentId: String? = null
    ): ManualRig {
        val requested = skinIndices.toList()
        require(requested.isNotEmpty() && requested.distinct().size == requested.size) {
            "Imported model has no unique glTF skins to convert"
        }
        val converted = requested.map { skinIndex ->
            toManualRig(structure, skinIndex, assetId, sceneObjectParentId)
        }
        val combined = ManualRig(
            id = stableId("$assetId:combined-manual-rig"),
            name = converted.map { it.name }.distinct().let { names ->
                if (names.size == 1) names.single() else "Imported Character Rig"
            },
            joints = converted.flatMap { it.joints },
            sceneObjectParentId = sceneObjectParentId
        )
        require(combined.isValid()) {
            "Imported glTF skins cannot be combined into one editable Crafts3D rig"
        }
        return combined
    }

    fun toManualRig(
        structure: ImportedGltfRigStructure,
        skinIndex: Int,
        assetId: String,
        sceneObjectParentId: String? = null
    ): ManualRig {
        require(assetId.isNotBlank()) { "Imported rig asset ID is missing" }
        require(sceneObjectParentId?.isNotBlank() != false) { "Scene object parent ID is invalid" }
        val skin = structure.skins.getOrNull(skinIndex)
            ?: throw IllegalArgumentException("Imported glTF skin does not exist")
        val jointNodeSet = skin.jointNodeIndices.toSet()
        val parentJointByNode = skin.jointNodeIndices.associateWith { nodeIndex ->
            var ancestor = structure.node(nodeIndex)?.parentNodeIndex
            val visited = HashSet<Int>()
            var nearest: Int? = null
            while (ancestor != null) {
                require(visited.add(ancestor)) { "glTF node hierarchy contains a cycle" }
                if (ancestor in jointNodeSet) {
                    nearest = ancestor
                    break
                }
                ancestor = structure.node(ancestor)?.parentNodeIndex
            }
            nearest
        }
        val childCounts = parentJointByNode.values.filterNotNull().groupingBy { it }.eachCount()
        val idByNode = skin.jointNodeIndices.associateWith { nodeIndex ->
            stableId("$assetId:skin:$skinIndex:node:$nodeIndex")
        }
        val joints = skin.jointNodeIndices.map { nodeIndex ->
            val node = structure.node(nodeIndex)
                ?: throw IllegalArgumentException("Imported skin references a missing node")
            val parentNode = parentJointByNode[nodeIndex]
            val role = when {
                parentNode == null -> RigJointRole.ROOT
                childCounts[nodeIndex].orZero() > 0 -> RigJointRole.MIDDLE
                else -> RigJointRole.END
            }
            val world = worldTransform(structure, nodeIndex)
            RigJoint(
                id = idByNode.getValue(nodeIndex),
                name = node.name.ifBlank { "Bone ${nodeIndex + 1}" },
                position = world.translation,
                parentJointId = parentNode?.let(idByNode::get),
                role = role,
                locked = role == RigJointRole.ROOT,
                rotation = quaternionToEulerDegrees(world.rotation.toList()),
                scale = world.scale
            )
        }
        val rig = ManualRig(
            id = stableId("$assetId:skin:$skinIndex:manual-rig"),
            name = skin.name.ifBlank { "Imported Rig ${skinIndex + 1}" },
            joints = joints,
            sceneObjectParentId = sceneObjectParentId
        )
        require(rig.isValid()) { "Imported glTF skeleton cannot be represented as an editable rig" }
        return rig
    }

    private data class WorldTransform(val translation: Vector3, val rotation: FloatArray, val scale: Vector3)

    private fun worldTransform(structure: ImportedGltfRigStructure, nodeIndex: Int): WorldTransform {
        val chain = mutableListOf<ImportedGltfNode>()
        val visited = HashSet<Int>()
        var cursor: ImportedGltfNode? = structure.node(nodeIndex)
            ?: throw IllegalArgumentException("Imported glTF node does not exist")
        while (cursor != null) {
            require(visited.add(cursor.index)) { "glTF node hierarchy contains a cycle" }
            chain += cursor
            cursor = cursor.parentNodeIndex?.let { structure.node(it) }
        }
        var translation = Vector3()
        var rotation = floatArrayOf(0f, 0f, 0f, 1f)
        var scale = Vector3(1f, 1f, 1f)
        for (node in chain.asReversed()) {
            val localRotation = node.rotation.toFloatArray()
            val scaledTranslation = Vector3(
                node.translation.x * scale.x,
                node.translation.y * scale.y,
                node.translation.z * scale.z
            )
            val rotatedTranslation = rotate(scaledTranslation, rotation)
            translation = Vector3(
                translation.x + rotatedTranslation.x,
                translation.y + rotatedTranslation.y,
                translation.z + rotatedTranslation.z
            )
            rotation = normalizeQuaternion(multiplyQuaternion(rotation, localRotation))
            scale = Vector3(scale.x * node.scale.x, scale.y * node.scale.y, scale.z * node.scale.z)
        }
        require(listOf(translation.x, translation.y, translation.z, scale.x, scale.y, scale.z).all { it.isFinite() }) {
            "Imported glTF joint transform is not finite"
        }
        require(kotlin.math.abs(scale.x) > 1e-6f && kotlin.math.abs(scale.y) > 1e-6f && kotlin.math.abs(scale.z) > 1e-6f) {
            "Imported glTF joint has a zero world scale"
        }
        return WorldTransform(translation, rotation, scale)
    }

    private fun rotate(v: Vector3, q: FloatArray): Vector3 {
        val u = Vector3(q[0], q[1], q[2])
        val dotUV = u.x * v.x + u.y * v.y + u.z * v.z
        val dotUU = u.x * u.x + u.y * u.y + u.z * u.z
        val cross = Vector3(
            u.y * v.z - u.z * v.y,
            u.z * v.x - u.x * v.z,
            u.x * v.y - u.y * v.x
        )
        val s = q[3]
        return Vector3(
            2f * dotUV * u.x + (s * s - dotUU) * v.x + 2f * s * cross.x,
            2f * dotUV * u.y + (s * s - dotUU) * v.y + 2f * s * cross.y,
            2f * dotUV * u.z + (s * s - dotUU) * v.z + 2f * s * cross.z
        )
    }

    private fun multiplyQuaternion(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
    )

    private fun normalizeQuaternion(q: FloatArray): FloatArray {
        val length = sqrt(q.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        require(length.isFinite() && length > 1e-8f) { "Imported glTF node has an invalid rotation quaternion" }
        return FloatArray(4) { q[it] / length }
    }

    private fun quaternionToEulerDegrees(q: List<Float>): Vector3 {
        require(q.size == 4 && q.all { it.isFinite() }) { "Imported glTF node has an invalid rotation quaternion" }
        val normalized = normalizeQuaternion(q.toFloatArray())
        val x = normalized[0]; val y = normalized[1]; val z = normalized[2]; val w = normalized[3]
        val sinr = 2f * (w * x + y * z)
        val cosr = 1f - 2f * (x * x + y * y)
        val sinp = 2f * (w * y - z * x)
        val siny = 2f * (w * z + x * y)
        val cosy = 1f - 2f * (y * y + z * z)
        return Vector3(
            Math.toDegrees(atan2(sinr, cosr).toDouble()).toFloat(),
            Math.toDegrees(asin(sinp.coerceIn(-1f, 1f).toDouble())).toFloat(),
            Math.toDegrees(atan2(siny, cosy).toDouble()).toFloat()
        )
    }

    private fun stableId(value: String): String =
        UUID.nameUUIDFromBytes(value.toByteArray(StandardCharsets.UTF_8)).toString()

    private fun Int?.orZero(): Int = this ?: 0
}
