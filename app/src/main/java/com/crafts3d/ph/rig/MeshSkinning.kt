package com.crafts3d.ph.rig

import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs

/**
 * One normalized bone influence for a mesh vertex.
 * Bone IDs deliberately match RigBone.id so skin data remains stable when bone order changes.
 */
data class BoneInfluence(
    val boneId: String,
    val weight: Float
)

/** Up to four bone influences for one bind-pose vertex. */
data class VertexSkinWeights(
    val influences: List<BoneInfluence>
) {
    fun isValid(maxInfluences: Int = MAX_INFLUENCES): Boolean =
        influences.size <= maxInfluences &&
            influences.all { it.boneId.isNotBlank() && it.weight.isFinite() && it.weight >= 0f } &&
            (influences.isEmpty() || abs(influences.sumOf { it.weight.toDouble() } - 1.0) <= WEIGHT_EPSILON)

    companion object {
        const val MAX_INFLUENCES = 4
        const val WEIGHT_EPSILON = 0.0001

        /** Keep the strongest influences and normalize them to a stable sum of one. */
        fun normalized(values: List<BoneInfluence>): VertexSkinWeights {
            val strongest = values
                .filter { it.boneId.isNotBlank() && it.weight.isFinite() && it.weight > 0f }
                .groupBy { it.boneId }
                .map { (id, entries) -> BoneInfluence(id, entries.sumOf { it.weight.toDouble() }.toFloat()) }
                .sortedByDescending { it.weight }
                .take(MAX_INFLUENCES)
            val total = strongest.sumOf { it.weight.toDouble() }.toFloat()
            if (total <= 0f) return VertexSkinWeights(emptyList())
            return VertexSkinWeights(strongest.map { it.copy(weight = it.weight / total) })
        }
    }
}

/**
 * Immutable 4x4 column-major transform matrix. The convention matches OpenGL:
 * translation is stored at indices 12, 13, and 14.
 */
data class SkinningMatrix4(val values: List<Float>) {
    init {
        require(values.size == 16 && values.all { it.isFinite() }) {
            "A skinning matrix must contain 16 finite values"
        }
    }

    operator fun times(other: SkinningMatrix4): SkinningMatrix4 {
        val out = MutableList(16) { 0f }
        for (column in 0..3) {
            for (row in 0..3) {
                var sum = 0f
                for (k in 0..3) sum += values[k * 4 + row] * other.values[column * 4 + k]
                out[column * 4 + row] = sum
            }
        }
        return SkinningMatrix4(out)
    }

    fun transformPoint(point: Vector3): Vector3 {
        val x = values[0] * point.x + values[4] * point.y + values[8] * point.z + values[12]
        val y = values[1] * point.x + values[5] * point.y + values[9] * point.z + values[13]
        val z = values[2] * point.x + values[6] * point.y + values[10] * point.z + values[14]
        val w = values[3] * point.x + values[7] * point.y + values[11] * point.z + values[15]
        return if (abs(w) > 0.000001f && abs(w - 1f) > 0.000001f) {
            Vector3(x / w, y / w, z / w)
        } else Vector3(x, y, z)
    }

    companion object {
        fun identity() = SkinningMatrix4(
            listOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            )
        )

        fun translation(x: Float, y: Float, z: Float) = SkinningMatrix4(
            listOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                x, y, z, 1f
            )
        )
    }
}

/**
 * Bind-pose data for one skinned mesh. All vertices are object-local and retain
 * their original indexing; render-triangle expansion happens after deformation.
 */
data class MeshSkinBinding(
    val ownerId: String,
    val bindVertices: List<Vector3>,
    val vertexWeights: List<VertexSkinWeights>,
    /** Inverse bind matrix for each stable RigBone.id. */
    val inverseBindMatrices: Map<String, SkinningMatrix4>
) {
    fun isValid(rig: IkRigData): Boolean {
        if (ownerId.isBlank() || bindVertices.isEmpty() ||
            bindVertices.size != vertexWeights.size ||
            bindVertices.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() } ||
            vertexWeights.any { !it.isValid() }
        ) return false
        val boneIds = rig.bones.map { it.id }.toSet()
        return inverseBindMatrices.isNotEmpty() &&
            inverseBindMatrices.keys.all { it in boneIds } &&
            vertexWeights.all { vertex -> vertex.influences.all { it.boneId in inverseBindMatrices } }
    }
}

/** Deterministic CPU linear-blend skinning reference implementation. */
object MeshSkinning {
    /**
     * Applies currentBoneMatrix * inverseBindMatrix to each bind-pose vertex.
     * Vertices with no assigned weights remain unchanged.
     */
    fun deform(
        binding: MeshSkinBinding,
        currentBoneMatrices: Map<String, SkinningMatrix4>
    ): List<Vector3> {
        require(binding.bindVertices.size == binding.vertexWeights.size) {
            "Every bind-pose vertex must have one weight record"
        }
        return binding.bindVertices.mapIndexed { index, bindVertex ->
            val influences = binding.vertexWeights[index].influences
            if (influences.isEmpty()) return@mapIndexed bindVertex
            var x = 0f
            var y = 0f
            var z = 0f
            influences.forEach { influence ->
                val inverseBind = binding.inverseBindMatrices[influence.boneId]
                    ?: throw IllegalArgumentException("Missing inverse bind matrix for ${influence.boneId}")
                val current = currentBoneMatrices[influence.boneId]
                    ?: throw IllegalArgumentException("Missing current bone matrix for ${influence.boneId}")
                val transformed = (current * inverseBind).transformPoint(bindVertex)
                x += transformed.x * influence.weight
                y += transformed.y * influence.weight
                z += transformed.z * influence.weight
            }
            Vector3(x, y, z)
        }
    }
}
