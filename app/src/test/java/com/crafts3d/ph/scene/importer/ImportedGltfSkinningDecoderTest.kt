package com.crafts3d.ph.scene.importer

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class ImportedGltfSkinningDecoderTest {
    private fun fixture(): String {
        val bytes = ByteBuffer.allocate(36 + 36 + 12 + 48 + 64).order(ByteOrder.LITTLE_ENDIAN)
        // Three source positions.
        listOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f).forEach(bytes::putFloat)
        // NORMAL: source normals point along +X.
        repeat(3) { bytes.putFloat(1f); bytes.putFloat(0f); bytes.putFloat(0f) }
        // JOINTS_0: each vertex uses joint 0 for all four slots.
        repeat(12) { bytes.put(0) }
        // WEIGHTS_0: each vertex uses full influence from slot 0.
        repeat(3) { bytes.putFloat(1f); repeat(3) { bytes.putFloat(0f) } }
        // One identity inverse-bind matrix.
        val identity = FloatArray(16)
        identity[0] = 1f; identity[5] = 1f; identity[10] = 1f; identity[15] = 1f
        identity.forEach(bytes::putFloat)
        val uri = "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(bytes.array())
        val gltf = JSONObject()
            .put("asset", JSONObject().put("version", "2.0"))
            .put("buffers", JSONArray().put(JSONObject().put("uri", uri).put("byteLength", bytes.capacity())))
            .put("bufferViews", JSONArray()
                .put(JSONObject().put("buffer",0).put("byteOffset",0).put("byteLength",36))
                .put(JSONObject().put("buffer",0).put("byteOffset",36).put("byteLength",36))
                .put(JSONObject().put("buffer",0).put("byteOffset",72).put("byteLength",12))
                .put(JSONObject().put("buffer",0).put("byteOffset",84).put("byteLength",48))
                .put(JSONObject().put("buffer",0).put("byteOffset",132).put("byteLength",64)))
            .put("accessors", JSONArray()
                .put(JSONObject().put("bufferView",0).put("componentType",5126).put("count",3).put("type","VEC3"))
                .put(JSONObject().put("bufferView",1).put("componentType",5126).put("count",3).put("type","VEC3"))
                .put(JSONObject().put("bufferView",2).put("componentType",5121).put("count",3).put("type","VEC4"))
                .put(JSONObject().put("bufferView",3).put("componentType",5126).put("count",3).put("type","VEC4"))
                .put(JSONObject().put("bufferView",4).put("componentType",5126).put("count",1).put("type","MAT4")))
            .put("meshes", JSONArray().put(JSONObject().put("primitives", JSONArray().put(
                JSONObject().put("attributes", JSONObject().put("POSITION",0).put("NORMAL",1).put("JOINTS_0",2).put("WEIGHTS_0",3))
            ))))
            .put("skins", JSONArray().put(JSONObject().put("joints", JSONArray().put(0)).put("inverseBindMatrices",4)))
        return JSONObject().put("format","crafts3d-gltf-rig-v1").put("gltf",gltf).toString()
    }

    @Test fun decodesSparseNormalAccessorWithoutBaseBufferView() {
        val wrapper = JSONObject(fixture())
        val gltf = wrapper.getJSONObject("gltf")
        val buffer = gltf.getJSONArray("buffers").getJSONObject(0)
        val original = Base64.getDecoder().decode(buffer.getString("uri").substringAfter(','))
        // glTF sparse FLOAT values must begin on a 4-byte boundary.
        val sparseValueOffset = (original.size + 4) and -4
        val sparseBytes = ByteBuffer.allocate(sparseValueOffset + 12).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(original)
            put(1)
            while (position() < sparseValueOffset) put(0)
            putFloat(0f); putFloat(1f); putFloat(0f)
        }.array()
        buffer.put("byteLength", sparseBytes.size)
        buffer.put("uri", "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(sparseBytes))
        val views = gltf.getJSONArray("bufferViews")
        views.put(JSONObject().put("buffer", 0).put("byteOffset", original.size).put("byteLength", 1))
        views.put(JSONObject().put("buffer", 0).put("byteOffset", sparseValueOffset).put("byteLength", 12))
        val normalAccessor = gltf.getJSONArray("accessors").getJSONObject(1)
        normalAccessor.remove("bufferView")
        normalAccessor.put("sparse", JSONObject().put("count", 1)
            .put("indices", JSONObject().put("bufferView", 5).put("componentType", 5121))
            .put("values", JSONObject().put("bufferView", 6)))

        val decoded = ImportedGltfSkinningDecoder.decode(wrapper.toString(), 0, 0, 0)

        assertArrayEquals(floatArrayOf(1f,0f,0f, 0f,1f,0f, 1f,0f,0f), decoded.normals!!, 0f)
    }

    @Test fun decodesIndexedPrimitiveTriangleOrder() {
        val wrapper = JSONObject(fixture())
        val gltf = wrapper.getJSONObject("gltf")
        val bufferObject = gltf.getJSONArray("buffers").getJSONObject(0)
        val raw = Base64.getDecoder().decode(bufferObject.getString("uri").substringAfter(','))
        val expanded = raw + byteArrayOf(2, 1, 0)
        bufferObject.put("byteLength", expanded.size)
        bufferObject.put("uri", "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(expanded))
        gltf.getJSONArray("bufferViews").put(
            JSONObject().put("buffer", 0).put("byteOffset", raw.size).put("byteLength", 3)
        )
        gltf.getJSONArray("accessors").put(
            JSONObject().put("bufferView", 5).put("componentType", 5121).put("count", 3).put("type", "SCALAR")
        )
        gltf.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives").getJSONObject(0).put("indices", 5)

        val decoded = ImportedGltfSkinningDecoder.decode(wrapper.toString(), 0, 0, 0)
        assertArrayEquals(intArrayOf(2, 1, 0), decoded.triangleIndices)
    }

    @Test fun decodesBinarySkinAttributesAndInverseBindMatrices() {
        val decoded = ImportedGltfSkinningDecoder.decode(fixture(), 0, 0, 0)
        assertEquals(9, decoded.positions.size)
        val expectedNormals = floatArrayOf(1f,0f,0f, 1f,0f,0f, 1f,0f,0f)
        decoded.normals!!.forEachIndexed { index, value -> assertEquals(expectedNormals[index], value, 0f) }
        assertEquals(12, decoded.jointIndices.size)
        assertEquals(12, decoded.jointWeights.size)
        assertEquals(1, decoded.jointCount)
        assertEquals(1f, decoded.jointWeights[0], 0f)
        assertEquals(1f, decoded.inverseBindMatrices.single()[15], 0f)
    }

    @Test fun identityPaletteKeepsBindPoseAndTranslationPaletteDeformsVertices() {
        val decoded = ImportedGltfSkinningDecoder.decode(fixture(), 0, 0, 0)
        val identity = FloatArray(16).also { it[0]=1f; it[5]=1f; it[10]=1f; it[15]=1f }
        assertArrayEquals(decoded.positions, decoded.deform(listOf(identity)), 0.00001f)
        val translated = identity.copyOf().also { it[12]=2f; it[13]=3f; it[14]=4f }
        val result = decoded.deform(listOf(translated))
        assertArrayEquals(floatArrayOf(2f,3f,4f, 3f,3f,4f, 2f,4f,4f), result, 0.00001f)
    }

    @Test fun rejectsJointIndicesOutsideTheSkinPalette() {
        val source = fixture().replace("\"count\":3,\"type\":\"VEC4\"", "\"count\":3,\"type\":\"VEC4\"")
        // Corrupt the first JOINTS_0 byte in the embedded payload to point past the one-joint skin.
        val wrapper = JSONObject(source)
        val gltf = wrapper.getJSONObject("gltf")
        val uri = gltf.getJSONArray("buffers").getJSONObject(0).getString("uri")
        val raw = Base64.getDecoder().decode(uri.substringAfter(','))
        raw[72] = 1
        gltf.getJSONArray("buffers").getJSONObject(0).put("uri",
            "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(raw))
        val failure = runCatching { ImportedGltfSkinningDecoder.decode(wrapper.toString(),0,0,0) }.exceptionOrNull()
        assertTrue(failure?.message?.contains("outside its skin palette") == true)
    }
    @Test fun nonUniformJointScaleUsesInverseTransposeForNormals() {
        val identity = FloatArray(16).also {
            it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
        }
        val skinning = ImportedGltfSkinningData(
            positions = floatArrayOf(0f, 0f, 0f),
            jointIndices = intArrayOf(0, 0, 0, 0),
            jointWeights = floatArrayOf(1f, 0f, 0f, 0f),
            inverseBindMatrices = listOf(identity),
            jointCount = 1,
            triangleIndices = intArrayOf(0, 0, 0),
            normals = floatArrayOf(1f, 1f, 0f)
        )
        val nonUniformScale = identity.copyOf().also {
            it[0] = 2f
        }

        val result = skinning.deformNormals(listOf(nonUniformScale))!!

        assertEquals(0.4472136f, result[0], 0.0002f)
        assertEquals(0.8944272f, result[1], 0.0002f)
        assertEquals(0f, result[2], 0.0002f)
    }

    @Test fun blendsNormalsFromMultipleJointInfluencesBeforeNormalization() {
        val identity = FloatArray(16).also {
            it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
        }
        val quarterTurn = FloatArray(16).also {
            it[1] = 1f; it[4] = -1f; it[10] = 1f; it[15] = 1f
        }
        val skinning = ImportedGltfSkinningData(
            positions = floatArrayOf(0f, 0f, 0f),
            jointIndices = intArrayOf(0, 1, 0, 0),
            jointWeights = floatArrayOf(0.75f, 0.25f, 0f, 0f),
            inverseBindMatrices = listOf(identity, identity),
            jointCount = 2,
            triangleIndices = intArrayOf(0, 0, 0),
            normals = floatArrayOf(1f, 0f, 0f)
        )

        val result = skinning.deformNormals(listOf(identity, quarterTurn))!!

        val length = kotlin.math.sqrt(0.75f * 0.75f + 0.25f * 0.25f)
        assertEquals(0.75f / length, result[0], 0.0002f)
        assertEquals(0.25f / length, result[1], 0.0002f)
        assertEquals(0f, result[2], 0.0002f)
    }

}
