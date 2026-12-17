package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.importer.ImportedGltfSkinningData
import com.crafts3d.ph.scene.importer.ImportedGltfSkinningDecoder

/**
 * Native glTF skinning binding for one imported mesh primitive instance.
 * It preserves JOINTS_0, WEIGHTS_0, inverse-bind matrices and triangle draw order.
 */
class ImportedGltfSkinBinding private constructor(
    val objectId: String,
    private val structure: ImportedGltfRigStructure,
    private val skinIndex: Int,
    private val meshNodeIndex: Int,
    private val skinning: ImportedGltfSkinningData,
    private val assetId: String
) {
    fun deformToObjectLocalPositions(rig: ManualRig, objectWorldMatrix: FloatArray): List<Float>? {
        if (objectId.isBlank() || objectWorldMatrix.size != 16 ||
            objectWorldMatrix.any { !it.isFinite() }) return null
        return runCatching {
            val scenePositions = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
                skinning, structure, skinIndex, meshNodeIndex, rig, assetId
            )
            val inverseObjectWorld = invert(objectWorldMatrix)
            val expanded = FloatArray(skinning.triangleIndices.size * 3)
            skinning.triangleIndices.forEachIndexed { drawIndex, sourceIndex ->
                val sourceOffset = sourceIndex * 3
                val x = scenePositions[sourceOffset]
                val y = scenePositions[sourceOffset + 1]
                val z = scenePositions[sourceOffset + 2]
                val w = inverseObjectWorld[3] * x + inverseObjectWorld[7] * y +
                    inverseObjectWorld[11] * z + inverseObjectWorld[15]
                require(w.isFinite() && kotlin.math.abs(w) > 1e-8f)
                val offset = drawIndex * 3
                expanded[offset] = (inverseObjectWorld[0] * x + inverseObjectWorld[4] * y +
                    inverseObjectWorld[8] * z + inverseObjectWorld[12]) / w
                expanded[offset + 1] = (inverseObjectWorld[1] * x + inverseObjectWorld[5] * y +
                    inverseObjectWorld[9] * z + inverseObjectWorld[13]) / w
                expanded[offset + 2] = (inverseObjectWorld[2] * x + inverseObjectWorld[6] * y +
                    inverseObjectWorld[10] * z + inverseObjectWorld[14]) / w
            }
            require(expanded.all { it.isFinite() })
            expanded.toList()
        }.getOrNull()
    }

    companion object {
        fun create(
            objectId: String,
            rigDataJson: String,
            structure: ImportedGltfRigStructure,
            meshIndex: Int,
            primitiveIndex: Int,
            meshNodeIndex: Int,
            assetId: String
        ): ImportedGltfSkinBinding? = runCatching {
            require(objectId.isNotBlank() && assetId.isNotBlank())
            val skinIndex = structure.node(meshNodeIndex)?.skinIndex
                ?: error("Imported mesh node is not attached to a glTF skin")
            val skinning = ImportedGltfSkinningDecoder.decode(
                rigDataJson, meshIndex, primitiveIndex, skinIndex
            )
            fromDecoded(objectId, structure, skinIndex, meshNodeIndex, skinning, assetId)
                ?: error("Imported glTF skin binding is invalid")
        }.getOrNull()

        internal fun fromDecoded(
            objectId: String,
            structure: ImportedGltfRigStructure,
            skinIndex: Int,
            meshNodeIndex: Int,
            skinning: ImportedGltfSkinningData,
            assetId: String
        ): ImportedGltfSkinBinding? {
            if (objectId.isBlank() || assetId.isBlank() ||
                structure.skins.getOrNull(skinIndex) == null ||
                structure.node(meshNodeIndex)?.skinIndex != skinIndex) return null
            return ImportedGltfSkinBinding(
                objectId, structure, skinIndex, meshNodeIndex, skinning, assetId
            )
        }
    }
}

private fun invert(matrix: FloatArray): FloatArray {
    require(matrix.size == 16 && matrix.all { it.isFinite() })
    val rows = Array(4) { row -> DoubleArray(8) { column ->
        when {
            column < 4 -> matrix[column * 4 + row].toDouble()
            column - 4 == row -> 1.0
            else -> 0.0
        }
    } }
    for (pivot in 0..3) {
        var best = pivot
        for (row in pivot + 1..3) {
            if (kotlin.math.abs(rows[row][pivot]) > kotlin.math.abs(rows[best][pivot])) best = row
        }
        require(kotlin.math.abs(rows[best][pivot]) > 1e-10) {
            "Scene object transform is not invertible"
        }
        val swap = rows[pivot]
        rows[pivot] = rows[best]
        rows[best] = swap
        val divisor = rows[pivot][pivot]
        for (column in 0..7) rows[pivot][column] /= divisor
        for (row in 0..3) if (row != pivot) {
            val factor = rows[row][pivot]
            for (column in 0..7) rows[row][column] -= factor * rows[pivot][column]
        }
    }
    return FloatArray(16) { index ->
        rows[index % 4][4 + index / 4].toFloat()
    }.also { require(it.all(Float::isFinite)) }
}
