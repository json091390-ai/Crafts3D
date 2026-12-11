package com.crafts3d.ph.rig

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshSkinningTest {
    private val rootRig = IkRigData(
        ownerId = "character-1",
        bones = listOf(RigBone("root", "Root", null, Vector3(), Vector3(0f, 1f, 0f)))
    )

    @Test fun normalizedWeightsKeepFourStrongestAndSumToOne() {
        val weights = VertexSkinWeights.normalized(
            listOf(
                BoneInfluence("a", 0.1f),
                BoneInfluence("b", 0.2f),
                BoneInfluence("c", 0.3f),
                BoneInfluence("d", 0.4f),
                BoneInfluence("e", 0.5f)
            )
        )
        assertEquals(4, weights.influences.size)
        assertEquals(listOf("e", "d", "c", "b"), weights.influences.map { it.boneId })
        assertEquals(1f, weights.influences.sumOf { it.weight.toDouble() }.toFloat(), 0.0001f)
        assertTrue(weights.isValid())
    }

    @Test fun normalizedWeightsMergeDuplicateBoneEntriesAndDropInvalidValues() {
        val weights = VertexSkinWeights.normalized(
            listOf(BoneInfluence("root", 0.25f), BoneInfluence("root", 0.25f), BoneInfluence("", 1f), BoneInfluence("bad", -1f))
        )
        assertEquals(listOf(BoneInfluence("root", 1f)), weights.influences)
    }

    @Test fun identityCurrentPosePreservesBindPoseVertices() {
        val vertices = listOf(Vector3(1f, 2f, 3f), Vector3(-1f, 0.5f, 2f))
        val binding = MeshSkinBinding(
            "character-1",
            vertices,
            List(2) { VertexSkinWeights(listOf(BoneInfluence("root", 1f))) },
            mapOf("root" to SkinningMatrix4.identity())
        )
        assertTrue(binding.isValid(rootRig))
        assertEquals(vertices, MeshSkinning.deform(binding, mapOf("root" to SkinningMatrix4.identity())))
    }

    @Test fun currentBoneTranslationDeformsWeightedVertex() {
        val binding = MeshSkinBinding(
            "character-1",
            listOf(Vector3(1f, 2f, 3f)),
            listOf(VertexSkinWeights(listOf(BoneInfluence("root", 1f)))),
            mapOf("root" to SkinningMatrix4.identity())
        )
        val result = MeshSkinning.deform(
            binding,
            mapOf("root" to SkinningMatrix4.translation(2f, -1f, 0.5f))
        )
        assertEquals(Vector3(3f, 1f, 3.5f), result.single())
    }

    @Test fun blendedInfluencesAverageTwoBoneTransforms() {
        val binding = MeshSkinBinding(
            "character-1",
            listOf(Vector3(0f, 0f, 0f)),
            listOf(VertexSkinWeights.normalized(listOf(BoneInfluence("root", 0.25f), BoneInfluence("other", 0.75f)))),
            mapOf("root" to SkinningMatrix4.identity(), "other" to SkinningMatrix4.identity())
        )
        val result = MeshSkinning.deform(
            binding,
            mapOf(
                "root" to SkinningMatrix4.translation(4f, 0f, 0f),
                "other" to SkinningMatrix4.translation(0f, 4f, 0f)
            )
        ).single()
        assertEquals(1f, result.x, 0.0001f)
        assertEquals(3f, result.y, 0.0001f)
    }

    @Test fun unweightedVerticesRemainAtBindPose() {
        val original = Vector3(2f, 3f, 4f)
        val binding = MeshSkinBinding(
            "character-1",
            listOf(original),
            listOf(VertexSkinWeights(emptyList())),
            mapOf("root" to SkinningMatrix4.identity())
        )
        assertEquals(original, MeshSkinning.deform(binding, emptyMap()).single())
    }

    @Test fun bindingRejectsWeightsThatReferenceUnknownBones() {
        val binding = MeshSkinBinding(
            "character-1",
            listOf(Vector3()),
            listOf(VertexSkinWeights(listOf(BoneInfluence("missing", 1f)))),
            mapOf("missing" to SkinningMatrix4.identity())
        )
        assertFalse(binding.isValid(rootRig))
    }
}
