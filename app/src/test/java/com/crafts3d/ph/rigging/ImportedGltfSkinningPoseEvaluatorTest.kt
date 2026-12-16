package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import com.crafts3d.ph.scene.importer.ImportedGltfSkinningData
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ImportedGltfSkinningPoseEvaluatorTest {
    private val assetId = "pose-evaluator-test-asset"

    private fun fixture(rootPosition: Vector3): Triple<ImportedGltfSkinningData, ImportedGltfRigStructure, ManualRig> {
        val skinning = ImportedGltfSkinningData(
            positions = floatArrayOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f),
            jointIndices = IntArray(12),
            jointWeights = FloatArray(12) { index -> if (index % 4 == 0) 1f else 0f },
            inverseBindMatrices = listOf(FloatArray(16).also {
                it[0]=1f; it[5]=1f; it[10]=1f; it[15]=1f
            }),
            jointCount = 1
        )
        val structure = ImportedGltfRigStructure(
            nodes = listOf(
                ImportedGltfNode(0,"Mesh",null,Vector3(),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),0,0),
                ImportedGltfNode(1,"Root",null,Vector3(),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),null,null)
            ),
            skins = listOf(ImportedGltfSkin(0,"Skin",listOf(1),1,null)),
            animationNames = emptyList()
        )
        val joint = RigJoint(
            id = ImportedGltfSkinningPoseEvaluator.stableJointId(assetId,0,1),
            name = "Root",
            position = rootPosition,
            role = RigJointRole.ROOT,
            locked = true
        )
        val rig = ManualRig(name="Imported Rig",joints=listOf(joint))
        return Triple(skinning,structure,rig)
    }

    @Test fun bindPoseKeepsImportedVerticesUnchanged() {
        val (skinning,structure,rig)=fixture(Vector3())
        val result=ImportedGltfSkinningPoseEvaluator.deformToScenePositions(skinning,structure,0,0,rig,assetId)
        assertArrayEquals(skinning.positions,result,0.00001f)
    }

    @Test fun movingImportedRootBoneDeformsAllWeightedVertices() {
        val (skinning,structure,rig)=fixture(Vector3(2f,3f,4f))
        val result=ImportedGltfSkinningPoseEvaluator.deformToScenePositions(skinning,structure,0,0,rig,assetId)
        assertArrayEquals(floatArrayOf(2f,3f,4f, 3f,3f,4f, 2f,4f,4f),result,0.00001f)
    }
}
