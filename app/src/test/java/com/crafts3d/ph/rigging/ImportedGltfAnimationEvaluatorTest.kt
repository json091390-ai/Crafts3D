package com.crafts3d.ph.rigging

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class ImportedGltfAnimationEvaluatorTest {
    @Test
    fun samplesLinearTranslationAndBuildsAnimatedRigPose() {
        val binary = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0f)
            putFloat(1f)
            putFloat(0f); putFloat(0f); putFloat(0f)
            putFloat(2f); putFloat(0f); putFloat(0f)
        }.array()
        val bufferUri = "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(binary)
        val gltf = org.json.JSONObject()
            .put("asset", org.json.JSONObject().put("version", "2.0"))
            .put("buffers", org.json.JSONArray().put(org.json.JSONObject()
                .put("uri", bufferUri).put("byteLength", binary.size)))
            .put("bufferViews", org.json.JSONArray()
                .put(org.json.JSONObject().put("buffer", 0).put("byteOffset", 0).put("byteLength", 8))
                .put(org.json.JSONObject().put("buffer", 0).put("byteOffset", 8).put("byteLength", 24)))
            .put("accessors", org.json.JSONArray()
                .put(org.json.JSONObject().put("bufferView", 0).put("componentType", 5126).put("count", 2).put("type", "SCALAR"))
                .put(org.json.JSONObject().put("bufferView", 1).put("componentType", 5126).put("count", 2).put("type", "VEC3")))
            .put("nodes", org.json.JSONArray().put(org.json.JSONObject()
                .put("name", "Root").put("mesh", 0).put("skin", 0)))
            .put("skins", org.json.JSONArray().put(org.json.JSONObject()
                .put("name", "Character").put("joints", org.json.JSONArray().put(0))))
            .put("animations", org.json.JSONArray().put(org.json.JSONObject()
                .put("name", "Walk")
                .put("samplers", org.json.JSONArray().put(org.json.JSONObject()
                    .put("input", 0).put("output", 1).put("interpolation", "LINEAR")))
                .put("channels", org.json.JSONArray().put(org.json.JSONObject()
                    .put("sampler", 0).put("target", org.json.JSONObject()
                        .put("node", 0).put("path", "translation"))))))
        val rigData = org.json.JSONObject()
            .put("format", "crafts3d-gltf-rig-v1")
            .put("gltf", gltf)
            .toString()
        val structure = ImportedGltfRigDecoder.decode(rigData)
        val assetId = "animation-test-asset"
        val baseRig = ImportedGltfManualRigAdapter.toCombinedManualRig(
            structure, listOf(0), assetId
        )

        val pose = ImportedGltfAnimationEvaluator.evaluate(
            rigDataJson = rigData,
            structure = structure,
            animationIndex = 0,
            timeSeconds = 0.5f,
            baseRig = baseRig,
            assetId = assetId
        )

        assertEquals(1f, pose.rig.joints.single().position.x, 0.0001f)
        assertEquals(0f, pose.rig.joints.single().position.y, 0.0001f)

        // Deleting an imported diamond must rewrite the embedded glTF sampler,
        // not merely hide the marker in the timeline.
        val editedSource = ImportedGltfAnimationEvaluator.deleteKeyframesAtFrame(
            rigDataJson = rigData,
            animationIndex = 0,
            frame = 30,
            framesPerSecond = 30
        )
        org.junit.Assert.assertNotNull(editedSource)
        assertEquals(
            listOf(0),
            ImportedGltfAnimationEvaluator.keyframeFrames(editedSource!!, 0, 30)
        )
        val afterDelete = ImportedGltfAnimationEvaluator.evaluate(
            rigDataJson = editedSource,
            structure = ImportedGltfRigDecoder.decode(editedSource),
            animationIndex = 0,
            timeSeconds = 1f,
            baseRig = baseRig,
            assetId = assetId
        )
        assertEquals(0f, afterDelete.rig.joints.single().position.x, 0.0001f)

        // Deleting the final remaining sample keeps the animation index stable
        // while leaving a valid, empty clip that evaluates to the rest structure.
        val emptySource = ImportedGltfAnimationEvaluator.deleteKeyframesAtFrame(
            rigDataJson = editedSource,
            animationIndex = 0,
            frame = 0,
            framesPerSecond = 30
        )
        org.junit.Assert.assertNotNull(emptySource)
        assertEquals(
            emptyList<Int>(),
            ImportedGltfAnimationEvaluator.keyframeFrames(emptySource!!, 0, 30)
        )
        val emptyPose = ImportedGltfAnimationEvaluator.evaluate(
            rigDataJson = emptySource,
            structure = ImportedGltfRigDecoder.decode(emptySource),
            animationIndex = 0,
            timeSeconds = 0.5f,
            baseRig = baseRig,
            assetId = assetId
        )
        assertEquals(0f, emptyPose.rig.joints.single().position.x, 0.0001f)
    }
}
