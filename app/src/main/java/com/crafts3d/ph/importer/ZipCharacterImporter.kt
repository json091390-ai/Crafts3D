package com.crafts3d.ph.importer

import android.content.ContentResolver
import android.net.Uri
import android.opengl.Matrix
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

/** In-memory ZIP reader for glTF 2.0 / GLB character geometry. Never extracts archive entries. */
object ZipCharacterImporter {
    data class VertexSkinInfluence(val joints: List<Int>, val weights: List<Float>)
    data class MeshPart(
        val name: String,
        val positions: List<Float>,
        val color: Int,
        /** Expanded triangle-list UV coordinates; empty when TEXCOORD_0 is absent. */
        val uvs: List<Float> = emptyList(),
        /** Expanded, world-transformed normals; empty when NORMAL is absent. */
        val normals: List<Float> = emptyList(),
        val skinIndex: Int? = null,
        val skinInfluences: List<VertexSkinInfluence> = emptyList(),
        val skinMatrices: List<List<Float>> = emptyList(),
        val skinJointNodeIndices: List<Int> = emptyList(),
        /** Original glTF material label and embedded base-color image payload. */
        val materialName: String? = null,
        val baseColorTextureMimeType: String? = null,
        val baseColorTextureBase64: String? = null
    )
    data class SkeletonBone(val name: String, val nodeIndex: Int, val parentNodeIndex: Int?, val localMatrix: List<Float>, val jointIndex: Int?)
    data class SkinDefinition(
        val skinIndex: Int,
        val jointNodeIndices: List<Int>,
        val inverseBindMatrices: List<List<Float>>
    )
    data class Result(
        val modelPath: String,
        val parts: List<MeshPart>,
        val bones: List<SkeletonBone> = emptyList(),
        val skins: List<SkinDefinition> = emptyList()
    )
    private const val MAX_TOTAL = 180 * 1024 * 1024
    private const val MAX_ENTRY = 96 * 1024 * 1024
    private const val MAX_VERTICES = 300_000
    @Volatile private var glbBinary: ByteArray? = null

    fun read(resolver: ContentResolver, uri: Uri): Result {
        glbBinary = null
        val files = LinkedHashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream((resolver.openInputStream(uri) ?: error("Unable to open ZIP")).buffered()).use { zip ->
            var count = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++count <= 4096) { "ZIP contains too many files" }
                val path = safePath(entry.name)
                if (!entry.isDirectory && path.isNotBlank()) {
                    val out = ByteArrayOutputStream()
                    val chunk = ByteArray(32768)
                    var size = 0
                    while (true) {
                        val n = zip.read(chunk)
                        if (n < 0) break
                        size += n
                        total += n
                        require(size <= MAX_ENTRY && total <= MAX_TOTAL) { "ZIP is too large to import safely" }
                        out.write(chunk, 0, n)
                    }
                    files[path] = out.toByteArray()
                }
                zip.closeEntry()
            }
        }
        require(files.isNotEmpty()) { "ZIP archive is empty" }
        val model = files.keys.filter { it.endsWith(".glb", true) || it.endsWith(".gltf", true) }
            .sortedWith(compareBy<String> { if (it.endsWith(".glb", true)) 0 else 1 }
                .thenBy { it.count { c -> c == '/' } }.thenBy { it.length })
            .firstOrNull() ?: error("No .glb or .gltf model found in ZIP")
        val jsonBytes = if (model.endsWith(".glb", true)) glbJson(files[model]!!) else files[model]!!
        val root = JSONObject(jsonBytes.toString(Charsets.UTF_8).trimEnd('\u0000',' ','\r','\n','\t'))
        val skins = readSkinDefinitions(root, files, model)
        val parts = parse(root, files, model, skins)
        require(parts.isNotEmpty()) { "No supported triangle meshes found in the ZIP model" }
        val bones = readSkeleton(root)
        return Result(model, parts, bones, skins)
    }

    private fun safePath(value: String): String {
        val path = value.replace('\\', '/')
        require(!path.startsWith("/") && path.split('/').none { it == ".." }) { "ZIP contains an unsafe path" }
        return path.split('/').filter { it.isNotBlank() && it != "." }.joinToString("/")
    }

    private fun glbJson(bytes: ByteArray): ByteArray {
        require(bytes.size >= 20) { "GLB is truncated" }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(b.int == 0x46546C67 && b.int == 2) { "Only glTF 2.0 GLB is supported" }
        val length = b.int
        require(length in 20..bytes.size) { "Invalid GLB length" }
        var jsonChunk: ByteArray? = null
        glbBinary = null
        while (b.position() + 8 <= length) {
            val size = b.int
            val type = b.int
            require(size >= 0 && b.position().toLong() + size <= length) { "Invalid GLB chunk" }
            val data = ByteArray(size)
            b.get(data)
            if (type == 0x4E4F534A) jsonChunk = data
            if (type == 0x004E4942) glbBinary = data
        }
        return jsonChunk ?: error("GLB JSON chunk is missing")
    }

    private fun parse(root: JSONObject, files: Map<String, ByteArray>, modelPath: String, skins: List<SkinDefinition>): List<MeshPart> {
        val buffers = readBuffers(root, files, modelPath)
        val views = root.optJSONArray("bufferViews") ?: JSONArray()
        val accessors = root.optJSONArray("accessors") ?: JSONArray()
        val meshes = root.optJSONArray("meshes") ?: JSONArray()
        val materials = root.optJSONArray("materials") ?: JSONArray()
        val textures = root.optJSONArray("textures") ?: JSONArray()
        val images = root.optJSONArray("images") ?: JSONArray()
        val modelBase = modelPath.substringBeforeLast('/', "")
        val texturePayloads = HashMap<Int, Pair<String, String>>()
        fun texturePayload(textureIndex: Int): Pair<String, String>? {
            if (textureIndex !in 0 until textures.length()) return null
            texturePayloads[textureIndex]?.let { return it }
            val texture = textures.getJSONObject(textureIndex)
            val imageIndex = texture.optInt("source", -1)
            if (imageIndex !in 0 until images.length()) return null
            val image = images.getJSONObject(imageIndex)
            val mime = image.optString("mimeType").takeIf { it.isNotBlank() }
            val bytes = when {
                image.optString("uri").startsWith("data:") -> {
                    val uri = image.getString("uri")
                    val comma = uri.indexOf(',')
                    require(comma > 0 && uri.substring(0, comma).contains(";base64")) {
                        "Unsupported embedded glTF image URI"
                    }
                    android.util.Base64.decode(uri.substring(comma + 1), android.util.Base64.DEFAULT)
                }
                image.optString("uri").isNotBlank() -> {
                    val relative = safePath(image.getString("uri"))
                    files[safePath(if (modelBase.isBlank()) relative else "$modelBase/$relative")]
                        ?: error("A required ZIP texture image is missing: $relative")
                }
                image.has("bufferView") -> {
                    val viewIndex = image.optInt("bufferView", -1)
                    require(viewIndex in 0 until views.length()) { "Texture bufferView is invalid" }
                    val view = views.getJSONObject(viewIndex)
                    val bufferIndex = view.optInt("buffer", -1)
                    require(bufferIndex in buffers.indices) { "Texture buffer is invalid" }
                    val offset = view.optInt("byteOffset", 0)
                    val length = view.optInt("byteLength", -1)
                    require(offset >= 0 && length in 1..(8 * 1024 * 1024) &&
                        offset.toLong() + length <= buffers[bufferIndex].size) { "Texture image exceeds safe limits" }
                    buffers[bufferIndex].copyOfRange(offset, offset + length)
                }
                else -> error("glTF image has no supported source")
            }
            require(bytes.isNotEmpty() && bytes.size <= 8 * 1024 * 1024) { "Texture image exceeds the 8 MB per-image limit" }
            val contentType = mime ?: when {
                bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
                bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
                else -> error("Texture image format is unsupported")
            }
            require(contentType == "image/png" || contentType == "image/jpeg") { "Only PNG and JPEG base-color textures are supported" }
            val payload = contentType to android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            texturePayloads[textureIndex] = payload
            return payload
        }
        val result = ArrayList<MeshPart>()
        val jointWorldMatrices = nodeWorldMatrices(root)

        fun emit(meshIndex: Int, world: FloatArray, nodeName: String?, skinIndex: Int? = null) {
            if (meshIndex !in 0 until meshes.length()) return
            val mesh = meshes.getJSONObject(meshIndex)
            val primitives = mesh.optJSONArray("primitives") ?: return
            for (pi in 0 until primitives.length()) {
                val primitive = primitives.getJSONObject(pi)
                if (primitive.optInt("mode", 4) != 4) continue
                val accessor = primitive.optJSONObject("attributes")?.optInt("POSITION", -1) ?: -1
                if (accessor !in 0 until accessors.length()) continue
                val vertices = readPositions(accessor, accessors, views, buffers)
                val attributes = primitive.optJSONObject("attributes") ?: JSONObject()
                val uvAccessor = attributes.optInt("TEXCOORD_0", -1)
                val sourceUvs = if (uvAccessor >= 0) readVec2Accessor(uvAccessor, vertices.size, accessors, views, buffers) else null
                val normalAccessor = attributes.optInt("NORMAL", -1)
                val sourceNormals = if (normalAccessor >= 0) readVec3Accessor(normalAccessor, vertices.size, accessors, views, buffers) else null
                val indexAccessor = primitive.optInt("indices", -1)
                val indices = if (indexAccessor >= 0) readIndices(indexAccessor, accessors, views, buffers)
                    else vertices.indices.toList()
                require(indices.size % 3 == 0) { "Triangle mesh index count is invalid" }
                val skin = skinIndex?.let { index ->
                    require(index in 0 until (root.optJSONArray("skins")?.length() ?: 0)) { "Mesh references an invalid skin" }
                    readSkinInfluences(primitive.optJSONObject("attributes") ?: JSONObject(), vertices.size, root, views, buffers, index)
                }
                val positions = ArrayList<Float>(indices.size * 3)
                val expandedUvs = ArrayList<Float>(if (sourceUvs == null) 0 else indices.size * 2)
                val expandedNormals = ArrayList<Float>(if (sourceNormals == null) 0 else indices.size * 3)
                val normalMatrix = if (sourceNormals != null) inverseTranspose3x3(world) else null
                for (index in indices) {
                    require(index in vertices.indices) { "Mesh index is outside POSITION accessor" }
                    val v = vertices[index]
                    val out = FloatArray(4)
                    Matrix.multiplyMV(out, 0, world, 0, floatArrayOf(v[0],v[1],v[2],1f), 0)
                    val w = if (kotlin.math.abs(out[3]) > 0.000001f) out[3] else 1f
                    positions.add(out[0]/w); positions.add(out[1]/w); positions.add(out[2]/w)
                    sourceUvs?.get(index)?.let { uv -> expandedUvs.add(uv[0]); expandedUvs.add(uv[1]) }
                    sourceNormals?.get(index)?.let { normal ->
                        val transformed = transformNormal(normalMatrix!!, normal)
                        expandedNormals.add(transformed[0]); expandedNormals.add(transformed[1]); expandedNormals.add(transformed[2])
                    }
                }
                if (positions.size < 9) continue
                require(positions.size / 3 <= MAX_VERTICES) { "Mesh exceeds the safe import size" }
                val materialIndex = primitive.optInt("material", -1)
                val factor = if (materialIndex in 0 until materials.length())
                    materials.getJSONObject(materialIndex).optJSONObject("pbrMetallicRoughness")?.optJSONArray("baseColorFactor")
                else null
                val color = if (factor != null && factor.length() >= 3)
                    android.graphics.Color.argb((factor.optDouble(3,1.0)*255).toInt().coerceIn(0,255),
                        (factor.optDouble(0,.65)*255).toInt().coerceIn(0,255),
                        (factor.optDouble(1,.65)*255).toInt().coerceIn(0,255),
                        (factor.optDouble(2,.65)*255).toInt().coerceIn(0,255))
                else android.graphics.Color.rgb(166,184,210)
                val material = materials.optJSONObject(materialIndex)
                val baseTextureIndex = material?.optJSONObject("pbrMetallicRoughness")
                    ?.optJSONObject("baseColorTexture")?.optInt("index", -1) ?: -1
                val texturePayload = if (baseTextureIndex >= 0) texturePayload(baseTextureIndex) else null
                val materialName = material?.optString("name")?.takeIf { it.isNotBlank() }
                val name = nodeName ?: mesh.optString("name", "Character Mesh")
                val expandedInfluences = if (skin != null) indices.map { skin[it] } else emptyList()
                val skinMatrices = if (skinIndex != null) {
                    val definition = skins.getOrNull(skinIndex) ?: error("Mesh references an unavailable skin")
                    val inverseMeshWorld = FloatArray(16)
                    require(Matrix.invertM(inverseMeshWorld, 0, world, 0)) { "Skinned mesh node transform is not invertible" }
                    definition.jointNodeIndices.mapIndexed { jointIndex, nodeIndex ->
                        val jointWorld = jointWorldMatrices.getOrNull(nodeIndex) ?: error("Skin joint has no world transform")
                        val jointBind = FloatArray(16)
                        val mapped = FloatArray(16)
                        Matrix.multiplyMM(jointBind, 0, jointWorld, 0, FloatArray(16) { definition.inverseBindMatrices[jointIndex][it] }, 0)
                        Matrix.multiplyMM(mapped, 0, jointBind, 0, inverseMeshWorld, 0)
                        mapped.toList()
                    }
                } else emptyList()
                result.add(MeshPart(
                    if (primitives.length() > 1) "$name ${pi + 1}" else name,
                    positions, color, expandedUvs, expandedNormals, skinIndex, expandedInfluences, skinMatrices,
                    skinIndex?.let { skins.getOrNull(it)?.jointNodeIndices }.orEmpty(),
                    materialName,
                    texturePayload?.first,
                    texturePayload?.second
                ))
            }
        }

        val nodes = root.optJSONArray("nodes")
        if (nodes == null || nodes.length() == 0) {
            for (i in 0 until meshes.length()) emit(i, identity(), null)
        } else {
            val scenes = root.optJSONArray("scenes")
            val sceneIndex = root.optInt("scene", 0)
            val roots = if (scenes != null && sceneIndex in 0 until scenes.length())
                scenes.getJSONObject(sceneIndex).optJSONArray("nodes") else null
            val visited = HashSet<Int>()
            fun visit(index: Int, parent: FloatArray) {
                if (index !in 0 until nodes.length() || !visited.add(index)) return
                val node = nodes.getJSONObject(index)
                val local = nodeMatrix(node)
                val world = FloatArray(16)
                Matrix.multiplyMM(world, 0, parent, 0, local, 0)
                if (node.has("mesh")) emit(node.optInt("mesh", -1), world, node.optString("name").takeIf { it.isNotBlank() }, node.optInt("skin", -1).takeIf { it >= 0 })
                val children = node.optJSONArray("children") ?: JSONArray()
                for (i in 0 until children.length()) visit(children.optInt(i,-1), world)
            }
            if (roots != null) for (i in 0 until roots.length()) visit(roots.optInt(i,-1), identity())
            else for (i in 0 until nodes.length()) if (nodes.getJSONObject(i).has("mesh")) visit(i, identity())
        }
        return result
    }

    /** Computes every glTF node's world matrix, including joints outside the active scene root list. */
    private fun nodeWorldMatrices(root: JSONObject): List<FloatArray> {
        val nodes = root.optJSONArray("nodes") ?: return emptyList()
        val result = MutableList(nodes.length()) { identity() }
        val resolved = BooleanArray(nodes.length())
        val resolving = BooleanArray(nodes.length())
        fun resolve(index: Int): FloatArray {
            require(index in 0 until nodes.length()) { "Skeleton contains an invalid node index" }
            if (resolved[index]) return result[index]
            require(!resolving[index]) { "Skeleton hierarchy contains a cycle" }
            resolving[index] = true
            val node = nodes.getJSONObject(index)
            var parent = identity()
            for (candidate in 0 until nodes.length()) {
                val children = nodes.getJSONObject(candidate).optJSONArray("children") ?: continue
                for (child in 0 until children.length()) if (children.optInt(child, -1) == index) {
                    parent = resolve(candidate)
                    break
                }
            }
            val world = FloatArray(16)
            Matrix.multiplyMM(world, 0, parent, 0, nodeMatrix(node), 0)
            result[index] = world
            resolving[index] = false
            resolved[index] = true
            return world
        }
        for (index in 0 until nodes.length()) resolve(index)
        return result
    }

    /**
     * Reads each glTF skin's joint-node mapping and inverse bind matrices.
     * Missing inverseBindMatrices is legal in glTF and means identity matrices.
     */
    private fun readSkinDefinitions(
        root: JSONObject,
        files: Map<String, ByteArray>,
        modelPath: String
    ): List<SkinDefinition> {
        val skins = root.optJSONArray("skins") ?: return emptyList()
        val buffers = readBuffers(root, files, modelPath)
        val views = root.optJSONArray("bufferViews") ?: JSONArray()
        val accessors = root.optJSONArray("accessors") ?: JSONArray()
        return List(skins.length()) { skinIndex ->
            val skin = skins.getJSONObject(skinIndex)
            val joints = skin.optJSONArray("joints") ?: error("Skin has no joints array")
            require(joints.length() in 1..65536) { "Skin joint count is invalid" }
            val jointNodes = List(joints.length()) { joints.optInt(it, -1) }
            val nodes = root.optJSONArray("nodes") ?: JSONArray()
            require(jointNodes.all { it in 0 until nodes.length() }) { "Skin references an invalid joint node" }
            val inverseAccessor = skin.optInt("inverseBindMatrices", -1)
            val matrices = if (inverseAccessor < 0) {
                List(joints.length()) { identity().toList() }
            } else {
                readMat4Accessor(inverseAccessor, joints.length(), accessors, views, buffers)
            }
            SkinDefinition(skinIndex, jointNodes, matrices)
        }
    }

    private fun readSkinInfluences(
        attributes: JSONObject,
        vertexCount: Int,
        root: JSONObject,
        views: JSONArray,
        buffers: List<ByteArray>,
        skinIndex: Int
    ): List<VertexSkinInfluence> {
        val skins = root.optJSONArray("skins") ?: error("Mesh has skin attributes but no skins")
        val skin = skins.getJSONObject(skinIndex)
        val jointCount = skin.optJSONArray("joints")?.length() ?: 0
        require(jointCount > 0) { "Skin has no joints" }
        val jointAccessor = attributes.optInt("JOINTS_0", -1)
        val weightAccessor = attributes.optInt("WEIGHTS_0", -1)
        require(jointAccessor >= 0 && weightAccessor >= 0) { "Skinned mesh is missing JOINTS_0 or WEIGHTS_0" }
        val joints = readUnsignedVec4Accessor(jointAccessor, vertexCount, root, views, buffers)
        val weights = readWeightVec4Accessor(weightAccessor, vertexCount, root, views, buffers)
        return List(vertexCount) { vertex ->
            val rawWeights = weights[vertex]
            val sum = rawWeights.sum()
            require(rawWeights.all { it.isFinite() && it >= 0f } && sum > 0.000001f) {
                "Skin vertex has invalid or zero weights"
            }
            val jointValues = joints[vertex]
            require(jointValues.all { it in 0 until jointCount }) { "Skin vertex references an invalid joint index" }
            VertexSkinInfluence(jointValues, rawWeights.map { it / sum })
        }
    }

    private fun readUnsignedVec4Accessor(
        index: Int, expectedCount: Int, root: JSONObject, views: JSONArray, buffers: List<ByteArray>
    ): List<List<Int>> {
        val accessors = root.optJSONArray("accessors") ?: JSONArray()
        require(index in 0 until accessors.length())
        val a = accessors.getJSONObject(index)
        require(a.optString("type") == "VEC4") { "JOINTS_0 must be VEC4" }
        val component = a.optInt("componentType")
        val size = when (component) { 5121 -> 1; 5123 -> 2; else -> error("JOINTS_0 must use unsigned byte or unsigned short") }
        val count = a.optInt("count", -1)
        require(count == expectedCount) { "JOINTS_0 count does not match POSITION" }
        val vi = a.optInt("bufferView", -1); require(vi in 0 until views.length())
        val view = views.getJSONObject(vi); val bi = view.optInt("buffer", -1); require(bi in buffers.indices)
        val stride = view.optInt("byteStride", size * 4); require(stride >= size * 4)
        val start = view.optInt("byteOffset", 0) + a.optInt("byteOffset", 0)
        val bytes = buffers[bi]
        require(start >= 0 && start.toLong() + (count - 1L) * stride + size * 4 <= bytes.size) { "JOINTS_0 exceeds buffer" }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count) { vertex ->
            val offset = start + vertex * stride
            List(4) { lane ->
                val at = offset + lane * size
                if (size == 1) b.get(at).toInt() and 255 else b.getShort(at).toInt() and 65535
            }
        }
    }

    private fun readWeightVec4Accessor(
        index: Int, expectedCount: Int, root: JSONObject, views: JSONArray, buffers: List<ByteArray>
    ): List<List<Float>> {
        val accessors = root.optJSONArray("accessors") ?: JSONArray()
        require(index in 0 until accessors.length())
        val a = accessors.getJSONObject(index)
        require(a.optString("type") == "VEC4") { "WEIGHTS_0 must be VEC4" }
        val component = a.optInt("componentType")
        val size = when (component) { 5126 -> 4; 5121 -> 1; 5123 -> 2; else -> error("Unsupported WEIGHTS_0 component type") }
        if (component != 5126) require(a.optBoolean("normalized", false)) { "Integer WEIGHTS_0 must be normalized" }
        val count = a.optInt("count", -1)
        require(count == expectedCount) { "WEIGHTS_0 count does not match POSITION" }
        val vi = a.optInt("bufferView", -1); require(vi in 0 until views.length())
        val view = views.getJSONObject(vi); val bi = view.optInt("buffer", -1); require(bi in buffers.indices)
        val stride = view.optInt("byteStride", size * 4); require(stride >= size * 4)
        val start = view.optInt("byteOffset", 0) + a.optInt("byteOffset", 0)
        val bytes = buffers[bi]
        require(start >= 0 && start.toLong() + (count - 1L) * stride + size * 4 <= bytes.size) { "WEIGHTS_0 exceeds buffer" }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count) { vertex ->
            val offset = start + vertex * stride
            List(4) { lane ->
                val at = offset + lane * size
                when (component) {
                    5126 -> b.getFloat(at)
                    5121 -> (b.get(at).toInt() and 255) / 255f
                    else -> (b.getShort(at).toInt() and 65535) / 65535f
                }
            }
        }
    }

    private fun readMat4Accessor(
        index: Int, expectedCount: Int, accessors: JSONArray, views: JSONArray, buffers: List<ByteArray>
    ): List<List<Float>> {
        require(index in 0 until accessors.length())
        val a = accessors.getJSONObject(index)
        require(a.optString("type") == "MAT4" && a.optInt("componentType") == 5126) {
            "inverseBindMatrices must be FLOAT MAT4"
        }
        val count = a.optInt("count", -1)
        require(count == expectedCount) { "inverseBindMatrices count must match skin joints" }
        val vi = a.optInt("bufferView", -1); require(vi in 0 until views.length())
        val view = views.getJSONObject(vi); val bi = view.optInt("buffer", -1); require(bi in buffers.indices)
        val stride = view.optInt("byteStride", 64); require(stride >= 64)
        val start = view.optInt("byteOffset", 0) + a.optInt("byteOffset", 0)
        val bytes = buffers[bi]
        require(start >= 0 && start.toLong() + (count - 1L) * stride + 64 <= bytes.size) { "inverseBindMatrices exceeds buffer" }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count) { matrix ->
            List(16) { lane -> b.getFloat(start + matrix * stride + lane * 4).also { require(it.isFinite()) } }
        }
    }

    /**
     * Reads the complete glTF node hierarchy and marks joints referenced by every skin.
     * Non-joint helper nodes are retained because they can be ancestors of actual joints.
     */
    private fun readSkeleton(root: JSONObject): List<SkeletonBone> {
        val nodes = root.optJSONArray("nodes") ?: return emptyList()
        if (nodes.length() == 0) return emptyList()
        val parents = IntArray(nodes.length()) { -1 }
        for (parentIndex in 0 until nodes.length()) {
            val children = nodes.getJSONObject(parentIndex).optJSONArray("children") ?: continue
            for (childIndex in 0 until children.length()) {
                val child = children.optInt(childIndex, -1)
                require(child in 0 until nodes.length()) { "Skeleton contains an invalid child node" }
                require(parents[child] == -1) { "Skeleton node has multiple parents" }
                parents[child] = parentIndex
            }
        }
        val jointIndices = HashMap<Int, Int>()
        val skins = root.optJSONArray("skins") ?: JSONArray()
        for (skinIndex in 0 until skins.length()) {
            val joints = skins.getJSONObject(skinIndex).optJSONArray("joints") ?: JSONArray()
            for (jointIndex in 0 until joints.length()) {
                val nodeIndex = joints.optInt(jointIndex, -1)
                require(nodeIndex in 0 until nodes.length()) { "Skin references an invalid joint node" }
                jointIndices.putIfAbsent(nodeIndex, jointIndex)
            }
        }
        return List(nodes.length()) { index ->
            val node = nodes.getJSONObject(index)
            SkeletonBone(
                name = node.optString("name").takeIf { it.isNotBlank() } ?: "Bone " + (index + 1),
                nodeIndex = index,
                parentNodeIndex = parents[index].takeIf { it >= 0 },
                localMatrix = nodeMatrix(node).toList(),
                jointIndex = jointIndices[index]
            )
        }
    }

    private fun nodeMatrix(node: JSONObject): FloatArray {
        val m = node.optJSONArray("matrix")
        if (m != null && m.length() == 16) return FloatArray(16) { m.optDouble(it).toFloat() }
        val t=node.optJSONArray("translation"); val r=node.optJSONArray("rotation"); val s=node.optJSONArray("scale")
        val out=identity()
        Matrix.translateM(out,0,t?.optDouble(0,0.0)?.toFloat()?:0f,t?.optDouble(1,0.0)?.toFloat()?:0f,t?.optDouble(2,0.0)?.toFloat()?:0f)
        val x=r?.optDouble(0,0.0)?.toFloat()?:0f; val y=r?.optDouble(1,0.0)?.toFloat()?:0f
        val z=r?.optDouble(2,0.0)?.toFloat()?:0f; val w=r?.optDouble(3,1.0)?.toFloat()?:1f
        val len=kotlin.math.sqrt(x*x+y*y+z*z+w*w).coerceAtLeast(0.000001f)
        val q=identity(); val xx=x/len; val yy=y/len; val zz=z/len; val ww=w/len
        q[0]=1-2*(yy*yy+zz*zz); q[1]=2*(xx*yy+zz*ww); q[2]=2*(xx*zz-yy*ww)
        q[4]=2*(xx*yy-zz*ww); q[5]=1-2*(xx*xx+zz*zz); q[6]=2*(yy*zz+xx*ww)
        q[8]=2*(xx*zz+yy*ww); q[9]=2*(yy*zz-xx*ww); q[10]=1-2*(xx*xx+yy*yy)
        Matrix.multiplyMM(out,0,out,0,q,0)
        Matrix.scaleM(out,0,s?.optDouble(0,1.0)?.toFloat()?:1f,s?.optDouble(1,1.0)?.toFloat()?:1f,s?.optDouble(2,1.0)?.toFloat()?:1f)
        return out
    }

    private fun readBuffers(root: JSONObject, files: Map<String,ByteArray>, model: String): List<ByteArray> {
        val defs=root.optJSONArray("buffers")?:JSONArray()
        val base=model.substringBeforeLast('/',"")
        return List(defs.length()) { i ->
            val def=defs.getJSONObject(i); val uri=def.optString("uri")
            val data=when {
                uri.startsWith("data:") -> {
                    val comma=uri.indexOf(',')
                    require(comma>0 && uri.substring(0,comma).contains(";base64")) { "Unsupported data URI buffer" }
                    android.util.Base64.decode(uri.substring(comma+1), android.util.Base64.DEFAULT)
                }
                uri.isNotBlank() -> files[safePath(if(base.isBlank()) uri else "$base/$uri")]
                    ?: error("A required ZIP buffer is missing: $uri")
                else -> glbBinary ?: error("GLB binary chunk is missing")
            }
            require(data.size.toLong() >= def.optLong("byteLength",-1)) { "Buffer is shorter than declared" }
            data
        }
    }

    private fun readPositions(index:Int, accessors:JSONArray, views:JSONArray, buffers:List<ByteArray>):List<FloatArray>{
        val a=accessors.getJSONObject(index)
        require(a.optString("type")=="VEC3" && a.optInt("componentType")==5126) { "POSITION must be FLOAT VEC3" }
        val count=a.optInt("count",-1); require(count in 1..MAX_VERTICES) { "Invalid mesh vertex count" }
        val vi=a.optInt("bufferView",-1); require(vi in 0 until views.length()) { "Sparse POSITION accessors are unsupported" }
        val v=views.getJSONObject(vi); val bi=v.optInt("buffer",-1); require(bi in buffers.indices)
        val stride=v.optInt("byteStride",12); require(stride>=12)
        val start=v.optInt("byteOffset",0)+a.optInt("byteOffset",0); val bytes=buffers[bi]
        require(start>=0 && start.toLong()+(count-1L)*stride+12<=bytes.size) { "POSITION accessor exceeds buffer" }
        val b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count){i->val o=start+i*stride;floatArrayOf(b.getFloat(o),b.getFloat(o+4),b.getFloat(o+8))}
    }

    private fun readIndices(index:Int,accessors:JSONArray,views:JSONArray,buffers:List<ByteArray>):List<Int>{
        require(index in 0 until accessors.length())
        val a=accessors.getJSONObject(index);require(a.optString("type")=="SCALAR")
        val count=a.optInt("count",-1);require(count in 3..(MAX_VERTICES*3))
        val component=a.optInt("componentType");val size=when(component){5121->1;5123->2;5125->4;else->error("Unsupported index type")}
        val vi=a.optInt("bufferView",-1);require(vi in 0 until views.length())
        val v=views.getJSONObject(vi);val bi=v.optInt("buffer",-1);require(bi in buffers.indices)
        val start=v.optInt("byteOffset",0)+a.optInt("byteOffset",0);val bytes=buffers[bi]
        require(start>=0 && start.toLong()+count.toLong()*size<=bytes.size)
        val b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count){i->val o=start+i*size;when(component){5121->b.get(o).toInt() and 255;5123->b.getShort(o).toInt() and 65535;else->b.getInt(o).also{require(it>=0)}}}
    }


    /** Reads TEXCOORD_0 as FLOAT or normalized unsigned byte/short VEC2 data. */
    private fun readVec2Accessor(
        index: Int, expectedCount: Int, accessors: JSONArray, views: JSONArray, buffers: List<ByteArray>
    ): List<FloatArray> {
        require(index in 0 until accessors.length()) { "TEXCOORD_0 accessor index is invalid" }
        val accessor = accessors.getJSONObject(index)
        require(accessor.optString("type") == "VEC2") { "TEXCOORD_0 must be VEC2" }
        val component = accessor.optInt("componentType")
        val size = when (component) { 5126 -> 4; 5121 -> 1; 5123 -> 2; else -> error("Unsupported TEXCOORD_0 component type") }
        if (component != 5126) require(accessor.optBoolean("normalized", false)) { "Integer TEXCOORD_0 must be normalized" }
        val count = accessor.optInt("count", -1)
        require(count == expectedCount) { "TEXCOORD_0 count does not match POSITION" }
        val viewIndex = accessor.optInt("bufferView", -1)
        require(viewIndex in 0 until views.length()) { "Sparse TEXCOORD_0 accessors are unsupported" }
        val view = views.getJSONObject(viewIndex)
        val bufferIndex = view.optInt("buffer", -1)
        require(bufferIndex in buffers.indices)
        val elementSize = size * 2
        val stride = view.optInt("byteStride", elementSize)
        require(stride >= elementSize)
        val start = view.optInt("byteOffset", 0) + accessor.optInt("byteOffset", 0)
        val bytes = buffers[bufferIndex]
        require(start >= 0 && start.toLong() + (count - 1L) * stride + elementSize <= bytes.size) { "TEXCOORD_0 exceeds buffer" }
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count) { vertex ->
            val offset = start + vertex * stride
            FloatArray(2) { lane ->
                val at = offset + lane * size
                when (component) {
                    5126 -> data.getFloat(at)
                    5121 -> (data.get(at).toInt() and 255) / 255f
                    else -> (data.getShort(at).toInt() and 65535) / 65535f
                }.also { require(it.isFinite()) { "TEXCOORD_0 contains a non-finite value" } }
            }
        }
    }

    /** Reads NORMAL as FLOAT VEC3 or normalized signed byte/short VEC3 data. */
    private fun readVec3Accessor(
        index: Int, expectedCount: Int, accessors: JSONArray, views: JSONArray, buffers: List<ByteArray>
    ): List<FloatArray> {
        require(index in 0 until accessors.length()) { "NORMAL accessor index is invalid" }
        val accessor = accessors.getJSONObject(index)
        require(accessor.optString("type") == "VEC3") { "NORMAL must be VEC3" }
        val component = accessor.optInt("componentType")
        val size = when (component) { 5126 -> 4; 5120 -> 1; 5122 -> 2; else -> error("Unsupported NORMAL component type") }
        if (component != 5126) require(accessor.optBoolean("normalized", false)) { "Integer NORMAL must be normalized" }
        val count = accessor.optInt("count", -1)
        require(count == expectedCount) { "NORMAL count does not match POSITION" }
        val viewIndex = accessor.optInt("bufferView", -1)
        require(viewIndex in 0 until views.length()) { "Sparse NORMAL accessors are unsupported" }
        val view = views.getJSONObject(viewIndex)
        val bufferIndex = view.optInt("buffer", -1)
        require(bufferIndex in buffers.indices)
        val elementSize = size * 3
        val stride = view.optInt("byteStride", elementSize)
        require(stride >= elementSize)
        val start = view.optInt("byteOffset", 0) + accessor.optInt("byteOffset", 0)
        val bytes = buffers[bufferIndex]
        require(start >= 0 && start.toLong() + (count - 1L) * stride + elementSize <= bytes.size) { "NORMAL exceeds buffer" }
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count) { vertex ->
            val offset = start + vertex * stride
            FloatArray(3) { lane ->
                val at = offset + lane * size
                when (component) {
                    5126 -> data.getFloat(at)
                    5120 -> (data.get(at).toInt() / 127f).coerceAtLeast(-1f)
                    else -> (data.getShort(at).toInt() / 32767f).coerceAtLeast(-1f)
                }.also { require(it.isFinite()) { "NORMAL contains a non-finite value" } }
            }
        }
    }

    /** Returns the inverse-transpose upper-left 3x3 matrix in column-major order. */
    private fun inverseTranspose3x3(matrix: FloatArray): FloatArray {
        require(matrix.size >= 16)
        val inverse = FloatArray(16)
        require(Matrix.invertM(inverse, 0, matrix, 0)) { "Mesh node transform is not invertible" }
        return FloatArray(9) { index ->
            val row = index % 3
            val column = index / 3
            inverse[row * 4 + column]
        }
    }

    private fun transformNormal(matrix: FloatArray, normal: FloatArray): FloatArray {
        val x = matrix[0] * normal[0] + matrix[3] * normal[1] + matrix[6] * normal[2]
        val y = matrix[1] * normal[0] + matrix[4] * normal[1] + matrix[7] * normal[2]
        val z = matrix[2] * normal[0] + matrix[5] * normal[1] + matrix[8] * normal[2]
        val length = kotlin.math.sqrt(x * x + y * y + z * z)
        require(length.isFinite() && length > 0.000001f) { "NORMAL becomes zero after node transform" }
        return floatArrayOf(x / length, y / length, z / length)
    }

    private fun identity()=FloatArray(16).also{Matrix.setIdentityM(it,0)}
}
