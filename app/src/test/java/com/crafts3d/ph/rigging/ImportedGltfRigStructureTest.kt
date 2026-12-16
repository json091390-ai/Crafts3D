package com.crafts3d.ph.rigging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class ImportedGltfRigStructureTest {
    private fun payload(gltf: String): String =
        JSONObject().put("format", "crafts3d-gltf-rig-v1")
            .put("gltf", JSONObject(gltf)).toString()

    @Test
    fun decodesJointNodeIndicesAndPreservesIntermediaryHierarchy() {
        val source = payload(
            """{
              "asset":{"version":"2.0"},
              "nodes":[
                {"name":"Root","children":[1]},
                {"name":"Spine","translation":[0,1,0],"children":[2]},
                {"name":"Hand","translation":[0,2,0]},
                {"name":"Character","mesh":0,"skin":0}
              ],
              "skins":[{"name":"Humanoid","joints":[0,2],"skeleton":0}],
              "animations":[{"name":"Idle","samplers":[],"channels":[]}]
            }"""
        )

        val rig = ImportedGltfRigDecoder.decode(source)

        assertEquals(4, rig.nodes.size)
        assertEquals("Spine", rig.node(1)?.name)
        assertEquals(0, rig.node(1)?.parentNodeIndex)
        assertEquals(1, rig.node(2)?.parentNodeIndex)
        assertEquals(1f, rig.node(1)?.translation?.y ?: 0f, 0.0001f)
        assertEquals(listOf(0, 2), rig.skins.single().jointNodeIndices)
        assertEquals(0, rig.skins.single().skeletonRootNodeIndex)
        assertEquals("Idle", rig.animationNames.single())
        assertNull(rig.skinForNode(0))
        assertEquals("Humanoid", rig.skinForNode(3)?.name)
    }

    @Test
    fun rejectsCyclicNodeHierarchy() {
        val source = payload(
            """{
              "asset":{"version":"2.0"},
              "nodes":[{"name":"A","children":[1]},{"name":"B","children":[0]}],
              "skins":[{"joints":[0,1]}]
            }"""
        )
        val failure = runCatching { ImportedGltfRigDecoder.decode(source) }.exceptionOrNull()
        assertTrue(failure?.message?.contains("cycle") == true)
    }

    @Test
    fun rejectsSkinJointOutsideNodeArray() {
        val source = payload(
            """{
              "asset":{"version":"2.0"},
              "nodes":[{"name":"Root"}],
              "skins":[{"joints":[4]}]
            }"""
        )
        val failure = runCatching { ImportedGltfRigDecoder.decode(source) }.exceptionOrNull()
        assertTrue(failure?.message?.contains("invalid joint") == true)
    }

    @Test
    fun decodesMatrixAuthoredNodeTransformForEditableRig() {
        val source = payload(
            """{
              "asset":{"version":"2.0"},
              "nodes":[
                {"name":"Root","matrix":[0,2,0,0,-2,0,0,0,0,0,2,0,3,4,5,1],"children":[1]},
                {"name":"Child","translation":[0,1,0]}
              ],
              "skins":[{"name":"MatrixRig","joints":[0,1]}]
            }"""
        )
        val structure = ImportedGltfRigDecoder.decode(source)
        val root = structure.node(0)!!
        val rig = ImportedGltfManualRigAdapter.toManualRig(structure, 0, "matrix-rig")
        val child = rig.joints.single { it.name == "Child" }

        assertEquals(3f, root.translation.x, 0.0001f)
        assertEquals(4f, root.translation.y, 0.0001f)
        assertEquals(5f, root.translation.z, 0.0001f)
        assertEquals(90f, child.rotation.z, 0.01f)
        assertEquals(2f, child.scale.x, 0.0001f)
        assertEquals(1f, child.position.x, 0.0002f)
        assertEquals(4f, child.position.y, 0.0002f)
    }

    @Test
    fun preservesShearedMatrixAuthoredNodeTransformWithoutPretendingItIsTrs() {
        val source = payload(
            """{
              "asset":{"version":"2.0"},
              "nodes":[{"name":"Root","matrix":[1,0,0,0,0.5,1,0,0,0,0,1,0,0,0,0,1]}],
              "skins":[{"joints":[0]}]
            }"""
        )
        val structure = ImportedGltfRigDecoder.decode(source)
        val node = structure.node(0)!!
        assertEquals(16, node.localMatrix.size)
        assertEquals(0.5f, node.localMatrix[4], 0.0001f)
        val rig = ImportedGltfManualRigAdapter.toManualRig(structure, 0, "sheared-matrix")
        val joint = rig.joints.single()
        assertTrue(rig.isValid())
        assertEquals(16, joint.bindWorldMatrix.size)
        assertEquals(16, joint.bindPoseMatrix.size)
        assertEquals(node.localMatrix, joint.bindWorldMatrix)
    }
}
