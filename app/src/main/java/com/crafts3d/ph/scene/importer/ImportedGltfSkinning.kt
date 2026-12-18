package com.crafts3d.ph.scene.importer

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Decoded glTF vertex skin attributes, kept in the source primitive's vertex order. */
data class ImportedGltfSkinningData(
    val positions: FloatArray,
    /** Four skin-local joint palette indices per source vertex. */
    val jointIndices: IntArray,
    /** Four normalized influence weights per source vertex. */
    val jointWeights: FloatArray,
    /** One column-major inverse-bind MAT4 per skin joint. */
    val inverseBindMatrices: List<FloatArray>,
    val jointCount: Int,
    /** Source-vertex indices in triangle draw order; defaults to non-indexed sequential triangles. */
    val triangleIndices: IntArray = IntArray(positions.size / 3) { it },
    /** Optional source vertex normals in the same source-vertex order as positions. */
    val normals: FloatArray? = null
) {
    init {
        require(positions.size % 3 == 0)
        val vertices = positions.size / 3
        require(jointIndices.size == vertices * 4 && jointWeights.size == vertices * 4)
        require(inverseBindMatrices.size == jointCount && inverseBindMatrices.all { it.size == 16 })
        require(triangleIndices.isNotEmpty() && triangleIndices.size % 3 == 0)
        require(triangleIndices.all { it in 0 until vertices })
        require(normals == null || (normals.size == positions.size && normals.all(Float::isFinite)))
    }

    /**
     * CPU linear-blend skinning. Each palette matrix must already be expressed in
     * mesh-local space: inverse(meshWorld) * jointWorld * inverseBindMatrix.
     * The returned array is independent and does not mutate the imported bind mesh.
     */
    fun deform(meshLocalJointMatrices: List<FloatArray>): FloatArray {
        require(meshLocalJointMatrices.size == jointCount) { "Skin palette does not match imported joints" }
        require(meshLocalJointMatrices.all { it.size == 16 && it.all(Float::isFinite) }) {
            "Skin palette contains an invalid matrix"
        }
        val output = FloatArray(positions.size)
        val vertices = positions.size / 3
        for (vertex in 0 until vertices) {
            val px = positions[vertex * 3]
            val py = positions[vertex * 3 + 1]
            val pz = positions[vertex * 3 + 2]
            var x = 0f
            var y = 0f
            var z = 0f
            for (influence in 0 until 4) {
                val slot = vertex * 4 + influence
                val weight = jointWeights[slot]
                if (weight <= 0f) continue
                val matrix = meshLocalJointMatrices[jointIndices[slot]]
                x += (matrix[0] * px + matrix[4] * py + matrix[8] * pz + matrix[12]) * weight
                y += (matrix[1] * px + matrix[5] * py + matrix[9] * pz + matrix[13]) * weight
                z += (matrix[2] * px + matrix[6] * py + matrix[10] * pz + matrix[14]) * weight
            }
            output[vertex * 3] = x
            output[vertex * 3 + 1] = y
            output[vertex * 3 + 2] = z
        }
        return output
    }

    /**
     * Linear-blend skinning for normals. Each joint's inverse-transpose 3x3
     * matrix is applied without translation; the weighted result is normalized.
     */
    fun deformNormals(meshLocalJointMatrices: List<FloatArray>): FloatArray? {
        val source = normals ?: return null
        require(meshLocalJointMatrices.size == jointCount && meshLocalJointMatrices.all {
            it.size == 16 && it.all(Float::isFinite)
        }) { "Skin palette contains an invalid normal matrix" }

        // The inverse-transpose 3x3 for a joint is constant for every vertex in
        // this pose. Cache its cofactors and inverse determinant once per joint,
        // rather than rebuilding the same matrix for every vertex influence.
        val normalPalettes = Array(jointCount) { FloatArray(10) }
        val validNormalPalettes = BooleanArray(jointCount)
        for (jointIndex in 0 until jointCount) {
            val m = meshLocalJointMatrices[jointIndex]
            val a = m[0]; val b = m[4]; val c = m[8]
            val d = m[1]; val e = m[5]; val f = m[9]
            val g = m[2]; val h = m[6]; val i = m[10]
            val normal = normalPalettes[jointIndex]
            normal[0] = e * i - f * h
            normal[1] = f * g - d * i
            normal[2] = d * h - e * g
            normal[3] = c * h - b * i
            normal[4] = a * i - c * g
            normal[5] = b * g - a * h
            normal[6] = b * f - c * e
            normal[7] = c * d - a * f
            normal[8] = a * e - b * d
            val determinant = a * normal[0] + b * normal[1] + c * normal[2]
            if (determinant.isFinite() && kotlin.math.abs(determinant) > 1e-10f) {
                normal[9] = 1f / determinant
                validNormalPalettes[jointIndex] = true
            }
        }

        val output = FloatArray(source.size)
        for (vertex in 0 until source.size / 3) {
            val offset = vertex * 3
            val sx = source[offset]; val sy = source[offset + 1]; val sz = source[offset + 2]
            var nx = 0f; var ny = 0f; var nz = 0f
            for (influence in 0 until 4) {
                val slot = vertex * 4 + influence
                val weight = jointWeights[slot]
                if (weight <= 0f) continue
                val jointIndex = jointIndices[slot]
                if (!validNormalPalettes[jointIndex]) continue
                val normal = normalPalettes[jointIndex]
                val invDet = normal[9]
                nx += (normal[0] * sx + normal[1] * sy + normal[2] * sz) * invDet * weight
                ny += (normal[3] * sx + normal[4] * sy + normal[5] * sz) * invDet * weight
                nz += (normal[6] * sx + normal[7] * sy + normal[8] * sz) * invDet * weight
            }
            var length = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            if (!length.isFinite() || length <= 1e-8f) {
                nx = sx; ny = sy; nz = sz
                length = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            }
            if (length.isFinite() && length > 1e-8f) {
                nx /= length; ny /= length; nz /= length
            } else {
                nx = 0f; ny = 1f; nz = 0f
            }
            output[offset] = nx; output[offset + 1] = ny; output[offset + 2] = nz
        }
        return output
    }}

/**
 * Decodes actual binary JOINTS_0 / WEIGHTS_0 and inverse-bind accessor contents
 * from the losslessly embedded glTF payload. Metadata-only validation is not enough:
 * this rejects bad indices, non-finite values, empty weight sums and truncated data.
 */
object ImportedGltfSkinningDecoder {
    fun decode(
        rigDataJson: String,
        meshIndex: Int,
        primitiveIndex: Int,
        skinIndex: Int
    ): ImportedGltfSkinningData {
        require(rigDataJson.length <= 96 * 1024 * 1024) { "Imported glTF rig data is too large" }
        val wrapper = JSONObject(rigDataJson)
        require(wrapper.optString("format") == "crafts3d-gltf-rig-v1") {
            "Unsupported imported glTF rig data format"
        }
        val gltf = wrapper.getJSONObject("gltf")
        val meshes = gltf.getJSONArray("meshes")
        val skins = gltf.getJSONArray("skins")
        val accessors = gltf.getJSONArray("accessors")
        val views = gltf.getJSONArray("bufferViews")
        val buffers = decodeBuffers(gltf.optJSONArray("buffers"))
        val mesh = meshes.getJSONObject(meshIndex)
        val primitive = mesh.getJSONArray("primitives").getJSONObject(primitiveIndex)
        val attributes = primitive.getJSONObject("attributes")
        val positionAccessor = attributes.getInt("POSITION")
        val jointsAccessor = attributes.getInt("JOINTS_0")
        val weightsAccessor = attributes.getInt("WEIGHTS_0")
        val skin = skins.getJSONObject(skinIndex)
        val jointCount = skin.getJSONArray("joints").length()
        require(jointCount > 0) { "glTF skin contains no joints" }

        val positions = readFloatAccessor(positionAccessor, 3, accessors, views, buffers)
        val normals = attributes.optInt("NORMAL", -1).takeIf { it >= 0 }?.let { readNormalAccessor(it, accessors, views, buffers) }
        require(normals == null || normals.size == positions.size) { "glTF NORMAL count does not match POSITION" }
        val joints = readJointAccessor(jointsAccessor, accessors, views, buffers)
        val weights = readWeightAccessor(weightsAccessor, accessors, views, buffers)
        val vertexCount = positions.size / 3
        val triangleIndices = readTriangleIndices(primitive, accessors, views, buffers, vertexCount)
        require(joints.size == vertexCount * 4 && weights.size == vertexCount * 4) {
            "glTF skin attributes do not match POSITION vertex count"
        }
        for (vertex in 0 until vertexCount) {
            var sum = 0f
            for (slot in 0 until 4) {
                val index = vertex * 4 + slot
                require(joints[index] in 0 until jointCount) {
                    "glTF vertex references a joint outside its skin palette"
                }
                val weight = weights[index]
                require(weight.isFinite() && weight >= 0f) { "glTF vertex has an invalid skin weight" }
                sum += weight
            }
            require(sum.isFinite() && sum > 1e-8f) { "glTF vertex has no usable skin weights" }
            for (slot in 0 until 4) weights[vertex * 4 + slot] /= sum
        }

        val inverseBind = if (skin.has("inverseBindMatrices")) {
            readFloatAccessor(skin.getInt("inverseBindMatrices"), 16, accessors, views, buffers)
                .also { require(it.size == jointCount * 16) { "glTF inverse-bind count does not match skin joints" } }
                .toList().chunked(16).map { it.toFloatArray() }
        } else {
            List(jointCount) { identityMatrix() }
        }
        require(inverseBind.all { matrix -> matrix.all { value -> value.isFinite() } && abs(matrix[3]) < 1e-5f &&
            abs(matrix[7]) < 1e-5f && abs(matrix[11]) < 1e-5f && abs(matrix[15]) > 1e-8f }) {
            "glTF inverse-bind matrix data is invalid"
        }
        return ImportedGltfSkinningData(positions, joints, weights, inverseBind, jointCount, triangleIndices, normals)
    }

    private fun readTriangleIndices(
        primitive: JSONObject,
        accessors: JSONArray,
        views: JSONArray,
        buffers: List<ByteArray>,
        vertexCount: Int
    ): IntArray {
        if (!primitive.has("indices")) return IntArray(vertexCount) { it }.also {
            require(it.size % 3 == 0) { "glTF non-indexed primitive is not a triangle list" }
        }
        val accessorIndex = primitive.getInt("indices")
        require(accessorIndex in 0 until accessors.length()) { "glTF primitive references an invalid index accessor" }
        val accessor = accessors.getJSONObject(accessorIndex)
        require(accessor.optString("type") == "SCALAR" && !accessor.optBoolean("normalized") &&
            !accessor.has("sparse")) { "glTF triangle indices use an unsupported accessor layout" }
        val componentType = accessor.optInt("componentType")
        val componentBytes = when (componentType) {
            5121 -> 1
            5123 -> 2
            5125 -> 4
            else -> error("glTF triangle indices must use unsigned byte, short, or int")
        }
        val viewIndex = accessor.optInt("bufferView", -1)
        require(viewIndex in 0 until views.length()) { "glTF index accessor has no bufferView" }
        val view = views.getJSONObject(viewIndex)
        val bufferIndex = view.optInt("buffer", -1)
        require(bufferIndex in buffers.indices) { "glTF index accessor references a missing buffer" }
        val count = accessor.optInt("count", -1)
        val startLong = view.optLong("byteOffset", 0L) + accessor.optLong("byteOffset", 0L)
        val stride = view.optInt("byteStride", componentBytes)
        require(count > 0 && count % 3 == 0 && startLong >= 0L &&
            stride >= componentBytes && startLong <= Int.MAX_VALUE)
        val end = startLong + (count - 1L) * stride + componentBytes
        require(end <= buffers[bufferIndex].size.toLong()) { "glTF index accessor exceeds its buffer" }
        val source = ByteBuffer.wrap(buffers[bufferIndex]).order(ByteOrder.LITTLE_ENDIAN)
        return IntArray(count) { index ->
            val offset = startLong.toInt() + index * stride
            val value = when (componentType) {
                5121 -> source.get(offset).toInt() and 0xFF
                5123 -> source.getShort(offset).toInt() and 0xFFFF
                else -> source.getInt(offset).toLong().also {
                    require(it >= 0L && it <= Int.MAX_VALUE) { "glTF triangle index is out of range" }
                }.toInt()
            }
            require(value in 0 until vertexCount) { "glTF triangle index references a missing vertex" }
            value
        }
    }

    private fun decodeBuffers(array: JSONArray?): List<ByteArray> {
        require(array != null && array.length() > 0) { "glTF skin data has no embedded buffers" }
        return (0 until array.length()).map { index ->
            val uri = array.getJSONObject(index).optString("uri")
            require(uri.startsWith("data:") && uri.substringBefore(',').contains(";base64")) {
                "Imported glTF skin buffer is not embedded"
            }
            val comma = uri.indexOf(',')
            require(comma >= 0)
            decodeBase64(uri.substring(comma + 1))
        }
    }

    private data class AccessorLayout(
        val source: ByteArray,
        val start: Int,
        val stride: Int,
        val count: Int,
        val componentType: Int,
        val normalized: Boolean
    )

    private fun layout(
        index: Int, components: Int, componentBytes: Int,
        accessors: JSONArray, views: JSONArray, buffers: List<ByteArray>
    ): AccessorLayout {
        require(index in 0 until accessors.length()) { "glTF references an invalid skin accessor" }
        val accessor = accessors.getJSONObject(index)
        require(accessor.optString("type") == when (components) { 3 -> "VEC3"; 4 -> "VEC4"; 16 -> "MAT4"; else -> "" })
        val packed = components * componentBytes
        val count = accessor.optInt("count", -1)
        require(count in 1..2_000_000) { "glTF skin accessor count is invalid" }
        val dense = ByteArray(count * packed)
        if (accessor.has("bufferView")) {
            val viewIndex = accessor.getInt("bufferView")
            require(viewIndex in 0 until views.length()) { "glTF skin accessor has an invalid bufferView" }
            val view = views.getJSONObject(viewIndex)
            val bufferIndex = view.optInt("buffer", -1)
            require(bufferIndex in buffers.indices) { "glTF skin accessor references a missing buffer" }
            val start = view.optLong("byteOffset", 0L) + accessor.optLong("byteOffset", 0L)
            val stride = view.optInt("byteStride", packed)
            require(start >= 0L && stride >= packed && stride % componentBytes == 0) {
                "glTF skin accessor layout is invalid"
            }
            val end = start + (count - 1L) * stride + packed
            require(end <= buffers[bufferIndex].size.toLong()) { "glTF skin accessor exceeds its buffer" }
            repeat(count) { element ->
                System.arraycopy(buffers[bufferIndex], (start + element.toLong() * stride).toInt(),
                    dense, element * packed, packed)
            }
        } else {
            require(accessor.has("sparse")) { "glTF skin accessor has no bufferView or sparse values" }
        }
        if (accessor.has("sparse")) {
            val sparse = accessor.getJSONObject("sparse")
            val sparseCount = sparse.optInt("count", -1)
            require(sparseCount in 1..count) { "glTF skin sparse count is invalid" }
            val indices = sparse.getJSONObject("indices")
            val indexType = indices.optInt("componentType")
            val indexBytes = when (indexType) {
                5121 -> 1
                5123 -> 2
                5125 -> 4
                else -> error("glTF sparse indices must use unsigned byte, short, or int")
            }
            val indexViewIndex = indices.optInt("bufferView", -1)
            require(indexViewIndex in 0 until views.length()) { "glTF skin sparse indices have no bufferView" }
            val indexView = views.getJSONObject(indexViewIndex)
            require(!indexView.has("byteStride")) { "glTF sparse index bufferView cannot be strided" }
            val indexBufferIndex = indexView.optInt("buffer", -1)
            require(indexBufferIndex in buffers.indices) { "glTF skin sparse indices reference a missing buffer" }
            val indexStart = indexView.optLong("byteOffset", 0L) + indices.optLong("byteOffset", 0L)
            val indexEnd = indexStart + sparseCount.toLong() * indexBytes
            require(indexStart >= 0L && indexEnd <= buffers[indexBufferIndex].size.toLong()) {
                "glTF skin sparse indices exceed their buffer"
            }
            val indexBuffer = ByteBuffer.wrap(buffers[indexBufferIndex]).order(ByteOrder.LITTLE_ENDIAN)
            val values = sparse.getJSONObject("values")
            val valueViewIndex = values.optInt("bufferView", -1)
            require(valueViewIndex in 0 until views.length()) { "glTF skin sparse values have no bufferView" }
            val valueView = views.getJSONObject(valueViewIndex)
            require(!valueView.has("byteStride")) { "glTF sparse value bufferView cannot be strided" }
            val valueBufferIndex = valueView.optInt("buffer", -1)
            require(valueBufferIndex in buffers.indices) { "glTF skin sparse values reference a missing buffer" }
            val valueStart = valueView.optLong("byteOffset", 0L) + values.optLong("byteOffset", 0L)
            val valueEnd = valueStart + sparseCount.toLong() * packed
            require(valueStart >= 0L && valueEnd <= buffers[valueBufferIndex].size.toLong()) {
                "glTF skin sparse values exceed their buffer"
            }
            var previous = -1
            repeat(sparseCount) { sparseIndex ->
                val offset = (indexStart + sparseIndex.toLong() * indexBytes).toInt()
                val element = when (indexType) {
                    5121 -> indexBuffer.get(offset).toInt() and 0xFF
                    5123 -> indexBuffer.getShort(offset).toInt() and 0xFFFF
                    else -> indexBuffer.getInt(offset).toLong().also {
                        require(it in 0..Int.MAX_VALUE.toLong()) { "glTF skin sparse index is out of range" }
                    }.toInt()
                }
                require(element in 0 until count && element > previous) {
                    "glTF skin sparse indices must be unique, increasing, and in range"
                }
                previous = element
                System.arraycopy(buffers[valueBufferIndex], (valueStart + sparseIndex.toLong() * packed).toInt(),
                    dense, element * packed, packed)
            }
        }
        return AccessorLayout(dense, 0, packed, count,
            accessor.optInt("componentType"), accessor.optBoolean("normalized"))
    }

    private fun readNormalAccessor(index: Int, accessors: JSONArray, views: JSONArray, buffers: List<ByteArray>): FloatArray {
        val accessor = accessors.getJSONObject(index)
        val component = accessor.optInt("componentType")
        val bytes = when (component) { 5126 -> 4; 5120 -> 1; 5122 -> 2; else -> error("glTF NORMAL has an unsupported component type") }
        val layout = layout(index, 3, bytes, accessors, views, buffers)
        require(component == 5126 && !layout.normalized ||
            (component == 5120 || component == 5122) && layout.normalized) {
            "glTF NORMAL normalization is invalid"
        }
        val buffer = ByteBuffer.wrap(layout.source).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(layout.count * 3) { flat ->
            val offset = layout.start + (flat / 3) * layout.stride + (flat % 3) * bytes
            when (component) {
                5126 -> buffer.getFloat(offset)
                5120 -> (buffer.get(offset).toInt() / 127f).coerceAtLeast(-1f)
                else -> (buffer.getShort(offset).toInt() / 32767f).coerceAtLeast(-1f)
            }
        }.also { require(it.all(Float::isFinite)) { "glTF NORMAL contains non-finite values" } }
    }

    private fun readFloatAccessor(index: Int, components: Int, accessors: JSONArray, views: JSONArray, buffers: List<ByteArray>): FloatArray {
        val layout = layout(index, components, 4, accessors, views, buffers)
        require(layout.componentType == 5126 && !layout.normalized) { "glTF float skin accessor has an invalid component type" }
        val buffer = ByteBuffer.wrap(layout.source).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(layout.count * components) { flat ->
            val vertex = flat / components
            val component = flat % components
            buffer.getFloat(layout.start + vertex * layout.stride + component * 4)
        }.also { require(it.all(Float::isFinite)) { "glTF skin accessor contains non-finite values" } }
    }

    private fun readJointAccessor(index: Int, accessors: JSONArray, views: JSONArray, buffers: List<ByteArray>): IntArray {
        val accessor = accessors.getJSONObject(index)
        val component = accessor.optInt("componentType")
        require(component == 5121 || component == 5123) { "glTF JOINTS_0 must use unsigned byte or short values" }
        val size = if (component == 5121) 1 else 2
        val layout = layout(index, 4, size, accessors, views, buffers)
        require(!layout.normalized) { "glTF JOINTS_0 cannot be normalized" }
        val buffer = ByteBuffer.wrap(layout.source).order(ByteOrder.LITTLE_ENDIAN)
        return IntArray(layout.count * 4) { flat ->
            val offset = layout.start + (flat / 4) * layout.stride + (flat % 4) * size
            if (size == 1) buffer.get(offset).toInt() and 0xFF else buffer.getShort(offset).toInt() and 0xFFFF
        }
    }

    private fun readWeightAccessor(index: Int, accessors: JSONArray, views: JSONArray, buffers: List<ByteArray>): FloatArray {
        val accessor = accessors.getJSONObject(index)
        val component = accessor.optInt("componentType")
        require(component == 5126 || component == 5121 || component == 5123) {
            "glTF WEIGHTS_0 must use float, unsigned byte, or unsigned short values"
        }
        val size = when (component) { 5126 -> 4; 5121 -> 1; else -> 2 }
        val layout = layout(index, 4, size, accessors, views, buffers)
        require(component == 5126 && !layout.normalized || component != 5126 && layout.normalized) {
            "glTF WEIGHTS_0 normalization is invalid"
        }
        val buffer = ByteBuffer.wrap(layout.source).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(layout.count * 4) { flat ->
            val offset = layout.start + (flat / 4) * layout.stride + (flat % 4) * size
            when (component) {
                5126 -> buffer.getFloat(offset)
                5121 -> (buffer.get(offset).toInt() and 0xFF) / 255f
                else -> (buffer.getShort(offset).toInt() and 0xFFFF) / 65535f
            }
        }
    }

    /** API-24-compatible Base64 decoder; java.util.Base64 requires API 26 on Android. */
    private fun decodeBase64(encoded: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val output = java.io.ByteArrayOutputStream(encoded.length * 3 / 4)
        var accumulator = 0
        var bitCount = 0
        var paddingStarted = false
        var paddingCount = 0
        encoded.forEach { char ->
            if (char == '=') {
                paddingStarted = true
                paddingCount++
                require(paddingCount <= 2) { "glTF data URI has invalid Base64 padding" }
            } else {
                require(!paddingStarted) { "glTF data URI has invalid Base64 padding" }
                val value = alphabet.indexOf(char)
                require(value >= 0) { "glTF data URI contains invalid Base64 data" }
                accumulator = (accumulator shl 6) or value
                bitCount += 6
                if (bitCount >= 8) {
                    bitCount -= 8
                    output.write((accumulator shr bitCount) and 0xFF)
                }
            }
        }
        require(encoded.length % 4 == 0 && (paddingCount == 0 || encoded.length >= 4))
        require((paddingCount == 0 && bitCount == 0) ||
            (paddingCount == 1 && bitCount == 2) || (paddingCount == 2 && bitCount == 4)) {
            "glTF data URI has invalid Base64 padding"
        }
        return output.toByteArray()
    }

    private fun identityMatrix() = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }
}
