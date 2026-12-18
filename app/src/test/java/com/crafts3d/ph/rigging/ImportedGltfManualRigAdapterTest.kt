package com.crafts3d.ph.rigging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

class ImportedGltfManualRigAdapterTest {
    private fun distance(a: Vector3, b: Vector3): Float {
        val x = a.x - b.x
        val y = a.y - b.y
        val z = a.z - b.z
        return sqrt(x * x + y * y + z * z)
    }

    private fun structure(): ImportedGltfRigStructure {
        val wrapper = JSONObject().put("format", "crafts3d-gltf-rig-v1").put(
            "gltf",
            JSONObject(
                """{
                  "asset":{"version":"2.0"},
                  "nodes":[
                    {"name":"Armature","translation":[1,0,0],"children":[1]},
                    {"name":"NonJointOffset","translation":[0,2,0],"children":[2]},
                    {"name":"UpperArm","translation":[0,0,3],"children":[3]},
                    {"name":"Forearm","translation":[0,1,0]}
                  ],
                  "skins":[{"name":"CharacterRig","joints":[0,2,3],"skeleton":0}]
                }"""
            )
        )
        return ImportedGltfRigDecoder.decode(wrapper.toString())
    }

    @Test
    fun convertsSkinJointsAndSkipsIntermediaryNonJointNodesInBoneLinks() {
        val rig = ImportedGltfManualRigAdapter.toManualRig(
            structure = structure(),
            skinIndex = 0,
            assetId = "test-asset"
        )

        assertTrue(rig.isValid())
        assertEquals("CharacterRig", rig.name)
        assertEquals(3, rig.joints.size)
        val root = rig.joints.single { it.name == "Armature" }
        val upper = rig.joints.single { it.name == "UpperArm" }
        val forearm = rig.joints.single { it.name == "Forearm" }
        assertEquals(RigJointRole.ROOT, root.role)
        assertEquals(RigJointRole.MIDDLE, upper.role)
        assertEquals(RigJointRole.END, forearm.role)
        assertEquals(root.id, upper.parentJointId)
        assertEquals(upper.id, forearm.parentJointId)
        // The non-joint node contributes to the world position but is not emitted as a Bone.
        assertEquals(1f, upper.position.x, 0.0001f)
        assertEquals(2f, upper.position.y, 0.0001f)
        assertEquals(3f, upper.position.z, 0.0001f)
        assertEquals(3f, forearm.position.y, 0.0001f)
    }

    @Test
    fun generatedJointIdsAreStableForSameAssetAndSkin() {
        val first = ImportedGltfManualRigAdapter.toManualRig(structure(), 0, "stable-asset")
        val second = ImportedGltfManualRigAdapter.toManualRig(structure(), 0, "stable-asset")
        assertEquals(first.id, second.id)
        assertEquals(first.joints.map { it.id }, second.joints.map { it.id })
        val otherAsset = ImportedGltfManualRigAdapter.toManualRig(structure(), 0, "different-asset")
        assertNotEquals(first.id, otherAsset.id)
    }

    @Test
    fun supportsMultipleIndependentRootBranches() {
        val wrapper = JSONObject().put("format", "crafts3d-gltf-rig-v1").put(
            "gltf",
            JSONObject(
                """{
                  "asset":{"version":"2.0"},
                  "nodes":[{"name":"RootA"},{"name":"RootB","translation":[2,0,0]}],
                  "skins":[{"name":"TwoRoots","joints":[0,1]}]
                }"""
            )
        )
        val rig = ImportedGltfManualRigAdapter.toManualRig(
            ImportedGltfRigDecoder.decode(wrapper.toString()), 0, "multi-root"
        )
        assertTrue(rig.isValid())
        assertEquals(2, rig.rootJoints.size)
    }

    @Test
    fun combinesMultipleImportedSkinsIntoOneEditableRig() {
        val wrapper = JSONObject().put("format", "crafts3d-gltf-rig-v1").put(
            "gltf",
            JSONObject(
                """{
                  "asset":{"version":"2.0"},
                  "nodes":[
                    {"name":"BodyRoot","children":[1]},
                    {"name":"BodyEnd"},
                    {"name":"AccessoryRoot"}
                  ],
                  "skins":[
                    {"name":"BodyRig","joints":[0,1]},
                    {"name":"AccessoryRig","joints":[2]}
                  ]
                }"""
            )
        )
        val structure = ImportedGltfRigDecoder.decode(wrapper.toString())
        val rig = ImportedGltfManualRigAdapter.toCombinedManualRig(
            structure = structure,
            skinIndices = listOf(0, 1),
            assetId = "multi-skin-character",
            sceneObjectParentId = "character-group"
        )

        assertTrue(rig.isValid())
        assertEquals("character-group", rig.sceneObjectParentId)
        assertEquals(3, rig.joints.size)
        assertEquals(2, rig.rootJoints.size)
        assertEquals(1, rig.endJoints.size)
        assertEquals(3, rig.joints.map { it.id }.distinct().size)
    }

    @Test
    fun composesParentRotationAndScaleIntoImportedBoneWorldTransform() {
        val wrapper = JSONObject().put("format", "crafts3d-gltf-rig-v1").put(
            "gltf",
            JSONObject(
                """{
                  "asset":{"version":"2.0"},
                  "nodes":[
                    {"name":"Root","rotation":[0,0,0.7071068,0.7071068],"scale":[2,2,2],"children":[1]},
                    {"name":"Child","translation":[1,0,0]}
                  ],
                  "skins":[{"name":"RotatedRig","joints":[0,1]}]
                }"""
            )
        )
        val rig = ImportedGltfManualRigAdapter.toManualRig(
            ImportedGltfRigDecoder.decode(wrapper.toString()), 0, "rotated-asset"
        )
        val child = rig.joints.single { it.name == "Child" }

        assertEquals(0f, child.position.x, 0.0002f)
        assertEquals(2f, child.position.y, 0.0002f)
        assertEquals(90f, child.rotation.z, 0.01f)
        assertEquals(2f, child.scale.x, 0.0001f)
    }

    @Test
    fun preservesHierarchyInducedShearInExactJointBindWorldMatrix() {
        val wrapper = JSONObject().put("format", "crafts3d-gltf-rig-v1").put(
            "gltf",
            JSONObject(
                """{
                  "asset":{"version":"2.0"},
                  "nodes":[
                    {"name":"Root","scale":[2,1,1],"children":[1]},
                    {"name":"RotatedChild","rotation":[0,0,0.38268343,0.9238795]}
                  ],
                  "skins":[{"name":"ShearedHierarchy","joints":[0,1]}]
                }"""
            )
        )
        val rig = ImportedGltfManualRigAdapter.toManualRig(
            ImportedGltfRigDecoder.decode(wrapper.toString()), 0, "sheared-hierarchy"
        )
        val child = rig.joints.single { it.name == "RotatedChild" }

        assertTrue(rig.isValid())
        assertEquals(16, child.bindWorldMatrix.size)
        assertEquals(16, child.bindPoseMatrix.size)
        // Parent non-uniform scale followed by child rotation produces a
        // non-orthogonal world basis. The exact columns must survive conversion.
        assertEquals(1.4142135f, child.bindWorldMatrix[0], 0.0002f)
        assertEquals(0.7071068f, child.bindWorldMatrix[1], 0.0002f)
        assertEquals(-1.4142135f, child.bindWorldMatrix[4], 0.0002f)
        assertEquals(0.7071068f, child.bindWorldMatrix[5], 0.0002f)
    }


    @Test
    fun importedStraightHumanoidLegsUseCharacterForwardAfterYawThroughBoneHandleDrag() {
        val wrapper = JSONObject().put("format", "crafts3d-gltf-rig-v1").put(
            "gltf",
            JSONObject(
                """{
                  "asset":{"version":"2.0"},
                  "nodes":[
                    {"name":"Bip001 Pelvis","rotation":[0,0.7071068,0,0.7071068],"children":[1,5]},
                    {"name":"Bip001 L Hip","translation":[-0.2,1.8,0],"children":[2]},
                    {"name":"Bip001 L UpLeg","translation":[0,-0.8,0],"children":[3]},
                    {"name":"Bip001 L Knee","translation":[0,-1,0],"children":[4]},
                    {"name":"Bip001 L Foot","translation":[0,-1,0]},
                    {"name":"Bip001 R Hip","translation":[0.2,1.8,0],"children":[6]},
                    {"name":"Bip001 R UpLeg","translation":[0,-0.8,0],"children":[7]},
                    {"name":"Bip001 R Knee","translation":[0,-1,0],"children":[8]},
                    {"name":"Bip001 R Foot","translation":[0,-1,0]}
                  ],
                  "skins":[{"name":"Humanoid","joints":[0,1,2,3,4,5,6,7,8],"skeleton":0}]
                }"""
            )
        )
        val rig = ImportedGltfManualRigAdapter.toManualRig(
            ImportedGltfRigDecoder.decode(wrapper.toString()), 0, "yawed-humanoid"
        )
        assertTrue(rig.isValid())
        val pelvis = rig.rootJoint!!
        assertTrue("imported pelvis remains locked", pelvis.locked)
        val forward = Vector3(1f, 0f, 0f) // glTF +Z after the pelvis' +90-degree Y rotation.
        var withHandles = rig
        listOf("L", "R").forEach { side ->
            val foot = withHandles.joints.single { it.name == "Bip001 ${side} Foot" }
            withHandles = withHandles.createBoneHandleForJoint(
                foot.id, foot.position, "${side} Foot Handle"
            )!!
        }

        val session = ManualRigSession()
        assertTrue(session.setRig(withHandles))
        listOf("L", "R").forEachIndexed { index, side ->
            val before = session.snapshot()!!
            val foot = before.joints.single { it.name == "Bip001 ${side} Foot" }
            val handle = before.boneHandles.single { it.sourceJointId == foot.id }
            val hipBefore = before.joints.single { it.name == "Bip001 ${side} Hip" }.position
            val otherSide = if (side == "L") "R" else "L"
            val otherSideBefore = before.joints.filter { it.name.startsWith("Bip001 ${otherSide} ") }
                .associate { it.id to it.position }
            // Move the handle sideways in opposite directions for the two legs.
            // The knee must retain the character-forward bend plane, not flip
            // behind the character as the gizmo moves laterally.
            val target = Vector3(
                foot.position.x + if (index == 0) 0.24f else -0.24f,
                foot.position.y + 0.28f,
                foot.position.z + if (index == 0) 0.3f else -0.3f
            )
            assertTrue("${side} imported foot handle must move", session.moveBoneHandle(handle.id, target))
            val solved = session.snapshot()!!
            otherSideBefore.forEach { (jointId, position) ->
                assertEquals("${side} drag must not move the opposite leg joint $jointId",
                    position, solved.joints.single { it.id == jointId }.position)
            }
            assertEquals(
                "${side} foot drag must keep its hip socket anchored to the locked pelvis",
                hipBefore,
                solved.joints.single { it.name == "Bip001 ${side} Hip" }.position
            )
            val thigh = solved.joints.single { it.name == "Bip001 ${side} UpLeg" }.position
            val knee = solved.joints.single { it.name == "Bip001 ${side} Knee" }.position
            val solvedFoot = solved.joints.single { it.name == "Bip001 ${side} Foot" }.position
            val midpoint = Vector3(
                (thigh.x + solvedFoot.x) * 0.5f,
                (thigh.y + solvedFoot.y) * 0.5f,
                (thigh.z + solvedFoot.z) * 0.5f
            )
            val forwardBend = (knee.x - midpoint.x) * forward.x +
                (knee.y - midpoint.y) * forward.y + (knee.z - midpoint.z) * forward.z
            assertTrue(
                "${side} knee must bend toward the imported character forward axis: knee=$knee midpoint=$midpoint",
                forwardBend > 0f
            )
            assertEquals("locked pelvis position must remain fixed", pelvis.position, solved.rootJoint!!.position)
            assertEquals(
                distance(before.joints.single { it.name == "Bip001 ${side} UpLeg" }.position,
                    before.joints.single { it.name == "Bip001 ${side} Knee" }.position),
                distance(thigh, knee), 0.0002f
            )
            assertEquals(
                distance(before.joints.single { it.name == "Bip001 ${side} Knee" }.position, foot.position),
                distance(knee, solvedFoot), 0.0002f
            )
            assertTrue(solved.isValid())

            // A second drag in the opposite lateral direction must keep the
            // original bind-pose bend plane; it must not accumulate a flipped
            // pole direction from the first solved pose.
            val secondTarget = Vector3(
                solvedFoot.x + if (index == 0) -0.38f else 0.38f,
                solvedFoot.y + 0.12f,
                solvedFoot.z + if (index == 0) -0.28f else 0.28f
            )
            assertTrue(
                "${side} repeated opposite-side handle drag must remain solvable",
                session.moveBoneHandle(handle.id, secondTarget)
            )
            val repeated = session.snapshot()!!
            val repeatedThigh = repeated.joints.single { it.name == "Bip001 ${side} UpLeg" }.position
            val repeatedKnee = repeated.joints.single { it.name == "Bip001 ${side} Knee" }.position
            val repeatedFoot = repeated.joints.single { it.name == "Bip001 ${side} Foot" }.position
            val repeatedMidpoint = Vector3(
                (repeatedThigh.x + repeatedFoot.x) * 0.5f,
                (repeatedThigh.y + repeatedFoot.y) * 0.5f,
                (repeatedThigh.z + repeatedFoot.z) * 0.5f
            )
            val repeatedForwardBend = (repeatedKnee.x - repeatedMidpoint.x) * forward.x +
                (repeatedKnee.y - repeatedMidpoint.y) * forward.y +
                (repeatedKnee.z - repeatedMidpoint.z) * forward.z
            assertTrue(
                "${side} knee must retain bind-forward bend after repeated lateral drag",
                repeatedForwardBend > 0f
            )
            assertEquals(
                "${side} repeated drag must keep hip socket anchored",
                hipBefore,
                repeated.joints.single { it.name == "Bip001 ${side} Hip" }.position
            )
            assertEquals(pelvis.position, repeated.rootJoint!!.position)
            assertTrue(repeated.isValid())
        }
    }

}
