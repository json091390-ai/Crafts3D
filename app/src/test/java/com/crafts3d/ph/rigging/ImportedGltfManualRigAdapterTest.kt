package com.crafts3d.ph.rigging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class ImportedGltfManualRigAdapterTest {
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

}
