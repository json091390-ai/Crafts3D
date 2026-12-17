package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import com.crafts3d.ph.scene.importer.ImportedGltfSkinningData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
            jointCount = 1,
            normals = floatArrayOf(1f,0f,0f, 1f,0f,0f, 1f,0f,0f)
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

    @Test
    fun exactShearedBindMatrixKeepsWeightedVerticesUnchangedAtBindPose() {
        val shear = listOf(
            1f,0f,0f,0f,
            0.5f,1f,0f,0f,
            0f,0f,1f,0f,
            0f,0f,0f,1f
        )
        val inverseShear = floatArrayOf(
            1f,0f,0f,0f,
            -0.5f,1f,0f,0f,
            0f,0f,1f,0f,
            0f,0f,0f,1f
        )
        val positions = floatArrayOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f)
        val skinning = ImportedGltfSkinningData(
            positions = positions,
            jointIndices = IntArray(12) { if (it % 4 == 0) 0 else 0 },
            jointWeights = FloatArray(12) { if (it % 4 == 0) 1f else 0f },
            inverseBindMatrices = listOf(inverseShear),
            jointCount = 1
        )
        val structure = ImportedGltfRigStructure(
            nodes = listOf(
                ImportedGltfNode(0,"Mesh",null,Vector3(),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),0,0),
                ImportedGltfNode(
                    1,"ShearedRoot",null,Vector3(),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),
                    null,null,localMatrix=shear
                )
            ),
            skins = listOf(ImportedGltfSkin(0,"ShearedSkin",listOf(1),1,null)),
            animationNames = emptyList()
        )
        val rig = ImportedGltfManualRigAdapter.toManualRig(structure,0,assetId)

        val result = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning,structure,0,0,rig,assetId
        )

        assertArrayEquals(positions,result,0.0002f)

        val movedRig = rig.copy(joints = rig.joints.map { it.copy(position = Vector3(1f,0f,0f)) })
        val moved = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning,structure,0,0,movedRig,assetId
        )
        assertArrayEquals(
            floatArrayOf(1f,0f,0f, 2f,0f,0f, 1f,1f,0f),
            moved,
            0.0002f
        )
    }

    @Test
    fun rotatingImportedJointTransformsNormalsAndKeepsThemUnitLength() {
        val (skinning, structure, rig) = fixture(Vector3())
        val rotated = rig.copy(joints = rig.joints.map {
            it.copy(rotation = Vector3(0f, 0f, 90f))
        })
        val normals = ImportedGltfSkinningPoseEvaluator.deformToSceneNormals(
            skinning, structure, 0, 0, rotated, assetId
        )
        assertArrayEquals(
            floatArrayOf(0f,1f,0f, 0f,1f,0f, 0f,1f,0f),
            normals!!,
            0.0002f
        )
        assertTrue(normals!!.all { it.isFinite() })
        for (vertex in 0 until normals.size / 3) {
            val offset = vertex * 3
            val length = kotlin.math.sqrt(
                normals[offset] * normals[offset] +
                    normals[offset + 1] * normals[offset + 1] +
                    normals[offset + 2] * normals[offset + 2]
            )
            assertEquals(1f, length, 0.0002f)
        }
    }

    @Test fun bindPoseKeepsImportedVerticesUnchanged() {
        val (skinning,structure,rig)=fixture(Vector3())
        val result=ImportedGltfSkinningPoseEvaluator.deformToScenePositions(skinning,structure,0,0,rig,assetId)
        assertArrayEquals(skinning.positions,result,0.00001f)
    }

    @Test fun nestedRotatedAndScaledImportedJointsKeepTheBindPose() {
        val positions = floatArrayOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f)
        val rootInverse = floatArrayOf(
            0f,-0.5f,0f,0f,
            0.5f,0f,0f,0f,
            0f,0f,0.5f,0f,
            0f,0f,0f,1f
        )
        val childInverse = rootInverse.copyOf().also { it[12]=-1f; it[13]=-1f }
        val skinning = ImportedGltfSkinningData(
            positions = positions,
            jointIndices = IntArray(12) { if (it % 4 == 0) 1 else 0 },
            jointWeights = FloatArray(12) { if (it % 4 == 0) 1f else 0f },
            inverseBindMatrices = listOf(rootInverse, childInverse),
            jointCount = 2
        )
        val qz90 = listOf(0f,0f,0.7071068f,0.7071068f)
        val structure = ImportedGltfRigStructure(
            nodes = listOf(
                ImportedGltfNode(0,"Mesh",null,Vector3(),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),0,0),
                ImportedGltfNode(1,"Root",null,Vector3(),qz90,Vector3(2f,2f,2f),null,null),
                ImportedGltfNode(2,"Offset",1,Vector3(1f,0f,0f),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),null,null),
                ImportedGltfNode(3,"Child",2,Vector3(0f,1f,0f),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),null,null)
            ),
            skins = listOf(ImportedGltfSkin(0,"NestedSkin",listOf(1,3),1,null)),
            animationNames = emptyList()
        )
        val rootId = ImportedGltfSkinningPoseEvaluator.stableJointId(assetId,0,1)
        val childId = ImportedGltfSkinningPoseEvaluator.stableJointId(assetId,0,3)
        val rig = ManualRig(
            name = "Nested Rig",
            joints = listOf(
                RigJoint(id=rootId,name="Root",position=Vector3(),role=RigJointRole.ROOT,
                    rotation=Vector3(0f,0f,90f),scale=Vector3(2f,2f,2f)),
                RigJoint(id=childId,name="Child",position=Vector3(-2f,2f,0f),parentJointId=rootId,
                    role=RigJointRole.END,rotation=Vector3(0f,0f,90f),scale=Vector3(2f,2f,2f))
            )
        )
        val result = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning,structure,0,0,rig,assetId
        )
        assertArrayEquals(positions,result,0.0002f)
    }

    @Test fun movingImportedRootBoneDeformsAllWeightedVertices() {
        val (skinning,structure,rig)=fixture(Vector3(2f,3f,4f))
        val result=ImportedGltfSkinningPoseEvaluator.deformToScenePositions(skinning,structure,0,0,rig,assetId)
        assertArrayEquals(floatArrayOf(2f,3f,4f, 3f,3f,4f, 2f,4f,4f),result,0.00001f)
    }
    @Test fun rotatingAChildJointDeformsOnlyItsWeightedVerticesAroundTheJointPivot() {
        val identity = FloatArray(16).also {
            it[0]=1f; it[5]=1f; it[10]=1f; it[15]=1f
        }
        val childInverseBind = identity.copyOf().also { it[12] = -1f }
        val positions = floatArrayOf(0f,0f,0f, 2f,0f,0f, 0f,1f,0f)
        val skinning = ImportedGltfSkinningData(
            positions = positions,
            jointIndices = intArrayOf(
                0,0,0,0,
                1,0,0,0,
                0,0,0,0
            ),
            jointWeights = floatArrayOf(
                1f,0f,0f,0f,
                1f,0f,0f,0f,
                1f,0f,0f,0f
            ),
            inverseBindMatrices = listOf(identity, childInverseBind),
            jointCount = 2
        )
        val structure = ImportedGltfRigStructure(
            nodes = listOf(
                ImportedGltfNode(0,"Mesh",null,Vector3(),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),0,0),
                ImportedGltfNode(1,"Root",null,Vector3(),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),null,null),
                ImportedGltfNode(2,"Child",1,Vector3(1f,0f,0f),listOf(0f,0f,0f,1f),Vector3(1f,1f,1f),null,null)
            ),
            skins = listOf(ImportedGltfSkin(0,"TwoJointSkin",listOf(1,2),1,null)),
            animationNames = emptyList()
        )
        val rootId = ImportedGltfSkinningPoseEvaluator.stableJointId(assetId,0,1)
        val childId = ImportedGltfSkinningPoseEvaluator.stableJointId(assetId,0,2)
        val rig = ManualRig(
            name = "Two Joint Rig",
            joints = listOf(
                RigJoint(id=rootId,name="Root",position=Vector3(),role=RigJointRole.ROOT,locked=true),
                RigJoint(id=childId,name="Child",position=Vector3(1f,0f,0f),parentJointId=rootId,
                    role=RigJointRole.END,rotation=Vector3(0f,0f,90f))
            )
        )

        val result = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning,structure,0,0,rig,assetId
        )

        assertArrayEquals(floatArrayOf(0f,0f,0f, 1f,1f,0f, 0f,1f,0f),result,0.0002f)
    }


    @Test
    fun meshNodeWorldTransformIsAppliedOnceAroundTheSkinPalette() {
        val positions = floatArrayOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f)
        val skinning = ImportedGltfSkinningData(
            positions = positions,
            jointIndices = IntArray(12),
            jointWeights = FloatArray(12) { if (it % 4 == 0) 1f else 0f },
            inverseBindMatrices = listOf(FloatArray(16).also {
                it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
            }),
            jointCount = 1
        )
        // Both mesh and joint are authored in the same translated scene space.
        // With an identity inverse-bind matrix, the bind-pose palette is identity
        // in mesh-local coordinates; the evaluator must then return scene positions
        // with the mesh-node translation applied exactly once.
        val structure = ImportedGltfRigStructure(
            nodes = listOf(
                ImportedGltfNode(
                    0, "Mesh", null, Vector3(10f,0f,0f), listOf(0f,0f,0f,1f),
                    Vector3(1f,1f,1f), 0, 0
                ),
                ImportedGltfNode(
                    1, "Root", null, Vector3(10f,0f,0f), listOf(0f,0f,0f,1f),
                    Vector3(1f,1f,1f), null, null
                )
            ),
            skins = listOf(ImportedGltfSkin(0, "TranslatedSkin", listOf(1), 1, null)),
            animationNames = emptyList()
        )
        val rig = ImportedGltfManualRigAdapter.toManualRig(structure, 0, assetId)

        val bindPose = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning, structure, 0, 0, rig, assetId
        )
        assertArrayEquals(
            floatArrayOf(10f,0f,0f, 11f,0f,0f, 10f,1f,0f),
            bindPose,
            0.0002f
        )

        val movedRig = rig.copy(joints = rig.joints.map {
            it.copy(position = Vector3(it.position.x + 1f, it.position.y, it.position.z))
        })
        val moved = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning, structure, 0, 0, movedRig, assetId
        )
        assertArrayEquals(
            floatArrayOf(11f,0f,0f, 12f,0f,0f, 11f,1f,0f),
            moved,
            0.0002f
        )
    }


    @Test
    fun matrixAuthoredNonJointMeshAncestorIsPreservedInSceneSpace() {
        val authoredMatrix = listOf(
            1f,0f,0f,0f,
            0.5f,1f,0f,0f,
            0f,0f,1f,0f,
            3f,2f,0f,1f
        )
        val positions = floatArrayOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f)
        val skinning = ImportedGltfSkinningData(
            positions = positions,
            jointIndices = IntArray(12),
            jointWeights = FloatArray(12) { if (it % 4 == 0) 1f else 0f },
            // At bind pose, IBM maps mesh-local coordinates through the
            // matrix-authored intermediary back to the root joint space.
            inverseBindMatrices = listOf(authoredMatrix.toFloatArray()),
            jointCount = 1
        )
        val structure = ImportedGltfRigStructure(
            nodes = listOf(
                ImportedGltfNode(
                    0, "RootJoint", null, Vector3(), listOf(0f,0f,0f,1f),
                    Vector3(1f,1f,1f), null, null
                ),
                ImportedGltfNode(
                    1, "AffineMeshAncestor", 0, Vector3(), listOf(0f,0f,0f,1f),
                    Vector3(1f,1f,1f), null, null, localMatrix = authoredMatrix
                ),
                ImportedGltfNode(
                    2, "Mesh", 1, Vector3(), listOf(0f,0f,0f,1f),
                    Vector3(1f,1f,1f), 0, 0
                )
            ),
            skins = listOf(ImportedGltfSkin(0, "AffineAncestorSkin", listOf(0), 0, null)),
            animationNames = emptyList()
        )
        val rig = ImportedGltfManualRigAdapter.toManualRig(structure, 0, assetId)

        val result = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning, structure, 0, 2, rig, assetId
        )

        assertArrayEquals(
            floatArrayOf(3f,2f,0f, 4f,2f,0f, 3.5f,3f,0f),
            result,
            0.0002f
        )
    }


    @Test
    fun movingOneImportedArmHandleKeepsTorsoAndOppositeArmSkinVerticesFixed() {
        val jointPositions = listOf(
            Vector3(0f, 0f, 0f),
            Vector3(-1f, 0f, 0f),
            Vector3(-2f, 0f, 0f),
            Vector3(1f, 0f, 0f),
            Vector3(2f, 0f, 0f)
        )
        val inverseBinds = jointPositions.map { p ->
            FloatArray(16).also {
                it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
                it[12] = -p.x; it[13] = -p.y; it[14] = -p.z
            }
        }
        val positions = floatArrayOf(
            0f, 0f, 0f,       // torso/root
            -1f, 0f, 0f,      // left shoulder
            -2f, 0f, 0f,      // left elbow/hand
            1f, 0f, 0f,       // right shoulder
            2f, 0f, 0f        // right elbow/hand
        )
        val vertexJointSlots = intArrayOf(0, 1, 2, 3, 4)
        val skinning = ImportedGltfSkinningData(
            positions = positions,
            jointIndices = IntArray(20) { index ->
                if (index % 4 == 0) vertexJointSlots[index / 4] else 0
            },
            jointWeights = FloatArray(20) { index -> if (index % 4 == 0) 1f else 0f },
            inverseBindMatrices = inverseBinds,
            jointCount = 5,
            triangleIndices = intArrayOf(0, 1, 2, 0, 3, 4)
        )
        val identityRotation = listOf(0f, 0f, 0f, 1f)
        val unitScale = Vector3(1f, 1f, 1f)
        val structure = ImportedGltfRigStructure(
            nodes = listOf(
                ImportedGltfNode(0, "Mesh", null, Vector3(), identityRotation, unitScale, 0, 0),
                ImportedGltfNode(1, "Torso", null, jointPositions[0], identityRotation, unitScale, null, null),
                ImportedGltfNode(2, "Left Shoulder", 1, Vector3(-1f, 0f, 0f), identityRotation, unitScale, null, null),
                ImportedGltfNode(3, "Left Elbow", 2, Vector3(-1f, 0f, 0f), identityRotation, unitScale, null, null),
                ImportedGltfNode(4, "Right Shoulder", 1, Vector3(1f, 0f, 0f), identityRotation, unitScale, null, null),
                ImportedGltfNode(5, "Right Elbow", 4, Vector3(1f, 0f, 0f), identityRotation, unitScale, null, null)
            ),
            skins = listOf(ImportedGltfSkin(0, "Two Arm Skin", listOf(1, 2, 3, 4, 5), 1, null)),
            animationNames = emptyList()
        )
        val rig = ImportedGltfManualRigAdapter.toManualRig(structure, 0, assetId)
        val leftElbow = rig.joints.single { it.name == "Left Elbow" }
        val rightBranchIds = rig.joints.filter {
            it.name.startsWith("Right ")
        }.map { it.id }.toSet()
        val before = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning, structure, 0, 0, rig, assetId
        )

        val solved = ManualRigSolver.solveToTarget(
            rig, leftElbow.id, Vector3(-1.5f, 1f, 0f)
        ) ?: throw AssertionError("Expected the selected left arm chain to solve")
        val after = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
            skinning, structure, 0, 0, solved.rig, assetId
        )

        assertArrayEquals(floatArrayOf(0f, 0f, 0f), after.copyOfRange(0, 3), 0.0002f)
        assertArrayEquals(before.copyOfRange(9, 15), after.copyOfRange(9, 15), 0.0002f)
        assertTrue(after.copyOfRange(3, 9).zip(before.copyOfRange(3, 9)).any { (a, b) ->
            kotlin.math.abs(a - b) > 0.0002f
        })
        assertTrue(rightBranchIds.all { id ->
            val beforeJoint = rig.joints.single { it.id == id }
            val afterJoint = solved.rig.joints.single { it.id == id }
            beforeJoint.position == afterJoint.position && beforeJoint.rotation == afterJoint.rotation
        })
        assertEquals(rig.joints.first().position, solved.rig.joints.first().position)
    }

}
