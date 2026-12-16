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
}
