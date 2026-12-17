package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import com.crafts3d.ph.scene.importer.ImportedGltfSkinningData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ImportedGltfSkinBindingTest {
    private val assetId = "native-skin-binding-test"

    private fun fixture(): Pair<ImportedGltfSkinBinding, ManualRig> {
        val identity = FloatArray(16).also {
            it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
        }
        val positions = floatArrayOf(
            0f, 0f, 0f,
            1f, 0f, 0f,
            0f, 1f, 0f,
            1f, 1f, 0f
        )
        val skinning = ImportedGltfSkinningData(
            positions = positions,
            jointIndices = IntArray(16),
            jointWeights = FloatArray(16) { if (it % 4 == 0) 1f else 0f },
            inverseBindMatrices = listOf(identity),
            jointCount = 1,
            triangleIndices = intArrayOf(0, 1, 2, 2, 1, 3)
        )
        val structure = ImportedGltfRigStructure(
            nodes = listOf(
                ImportedGltfNode(
                    0, "Mesh", null, Vector3(), listOf(0f, 0f, 0f, 1f),
                    Vector3(1f, 1f, 1f), 0, 0
                ),
                ImportedGltfNode(
                    1, "Root", null, Vector3(), listOf(0f, 0f, 0f, 1f),
                    Vector3(1f, 1f, 1f), null, null
                )
            ),
            skins = listOf(ImportedGltfSkin(0, "Skin", listOf(1), 1, null)),
            animationNames = emptyList()
        )
        val rig = ManualRig(
            name = "Native GLB Rig",
            joints = listOf(
                RigJoint(
                    id = ImportedGltfSkinningPoseEvaluator.stableJointId(assetId, 0, 1),
                    name = "Root",
                    position = Vector3(1f, 0f, 0f),
                    role = RigJointRole.ROOT,
                    locked = true
                )
            )
        )
        val binding = ImportedGltfSkinBinding.fromDecoded(
            "mesh-object", structure, 0, 0, skinning, assetId
        )
        assertNotNull(binding)
        return binding!! to rig
    }

    @Test
    fun expandsNativeSkinnedVerticesInOriginalTriangleDrawOrder() {
        val (binding, rig) = fixture()
        val identity = FloatArray(16).also {
            it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
        }

        val result = binding.deformToObjectLocalPositions(rig, identity)

        assertNotNull(result)
        assertArrayEquals(
            floatArrayOf(
                1f, 0f, 0f,
                2f, 0f, 0f,
                1f, 1f, 0f,
                1f, 1f, 0f,
                2f, 0f, 0f,
                2f, 1f, 0f
            ),
            result!!.toFloatArray(),
            0.0002f
        )
    }

    @Test
    fun convertsSceneSpaceSkinningBackToTransformedSceneObjectLocalSpace() {
        val (binding, rig) = fixture()
        val objectWorld = FloatArray(16).also {
            it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
            it[12] = 10f
        }

        val result = binding.deformToObjectLocalPositions(rig, objectWorld)

        assertNotNull(result)
        assertArrayEquals(
            floatArrayOf(
                -9f, 0f, 0f,
                -8f, 0f, 0f,
                -9f, 1f, 0f,
                -9f, 1f, 0f,
                -8f, 0f, 0f,
                -8f, 1f, 0f
            ),
            result!!.toFloatArray(),
            0.0002f
        )
    }
}
