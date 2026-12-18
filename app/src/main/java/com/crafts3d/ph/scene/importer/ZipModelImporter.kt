package com.crafts3d.ph.scene.importer

import org.json.JSONObject
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

data class ImportedMesh(
    val name: String,
    val positions: List<Float>,
    val rigDataJson: String? = null,
    val rigAssetId: String? = null,
    val sourceMeshIndex: Int? = null,
    val sourcePrimitiveIndex: Int? = null,
    val sourceNodeIndices: List<Int> = emptyList(),
    val materialColor: Int? = null,
    /** Expanded TEXCOORD_0 values, two floats per expanded triangle vertex. */
    val texCoords: List<Float>? = null,
    /** Base-color image bytes encoded as Base64 so imported materials survive project save. */
    val baseColorTextureBase64: String? = null,
    /** Expanded source NORMAL values in triangle draw order. */
    val normals: List<Float>? = null
)

/** Reads OBJ, glTF 2.0 and binary glTF assets from a ZIP without extracting paths to disk. */
object ZipModelImporter {
    private const val MAX_TOTAL_BYTES = 128L * 1024L * 1024L
    private const val MAX_ENTRY_BYTES = 64L * 1024L * 1024L
    private const val MAX_ENTRIES = 2048

    /** Reads one selected model file or a ZIP archive containing model assets. */
    fun readDocument(input: InputStream, fileName: String): List<ImportedMesh> {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        if (extension == "zip") return read(input)
        val bytes = input.readBytesLimited(MAX_TOTAL_BYTES)
        val baseName = fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Imported Model" }
        val meshes = when (extension) {
            "obj" -> parseObj(bytes, baseName)
            "glb" -> parseGlb(emptyMap(), fileName, bytes)
            "gltf" -> parseGltf(emptyMap(), fileName, bytes)
            else -> error("Choose an OBJ, GLB, glTF, or ZIP file")
        }
        require(meshes.isNotEmpty()) { "No supported triangle mesh was found in the selected file" }
        return meshes
    }
    fun read(input: InputStream): List<ImportedMesh> {
        val entries = linkedMapOf<String, ByteArray>()
        var total = 0L
        var entryCount = 0
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    entryCount++
                    require(entryCount <= MAX_ENTRIES) { "ZIP contains too many files (limit 2048)" }
                    val rawName = entry.name.replace('\\', '/')
                    require(
                        rawName.isNotBlank() && !rawName.startsWith("/") &&
                            !rawName.startsWith("//") && !Regex("^[A-Za-z]:").containsMatchIn(rawName) &&
                            rawName.none { it == 0.toChar() } &&
                            rawName.split('/').none { it == ".." }
                    ) { "ZIP contains an unsafe file path" }
                    val name = rawName.split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")
                    require(name.isNotBlank() && name !in entries) { "ZIP contains a duplicate or invalid file path" }
                    val bytes = zip.readBytesLimited(MAX_ENTRY_BYTES)
                    total += bytes.size
                    require(total <= MAX_TOTAL_BYTES) { "ZIP is too large to import (limit 128 MB)" }
                    entries[name] = bytes
                }
                zip.closeEntry()
            }
        }
        return readAssets(entries)
    }

    /**
     * Imports an already enumerated directory/archive asset map. Paths remain
     * relative to the selected root so glTF sidecar buffers resolve correctly.
     */
    fun readAssets(sourceEntries: Map<String, ByteArray>): List<ImportedMesh> {
        require(sourceEntries.size <= MAX_ENTRIES) { "Model folder contains too many files (limit 2048)" }
        val entries = linkedMapOf<String, ByteArray>()
        var totalBytes = 0L
        sourceEntries.forEach { (rawName, bytes) ->
            val normalized = rawName.replace('\\', '/')
            require(normalized.isNotBlank() && !normalized.startsWith("/") &&
                !normalized.startsWith("//") && !Regex("^[A-Za-z]:").containsMatchIn(normalized) &&
                normalized.none { it == 0.toChar() } &&
                normalized.split('/').none { it.isBlank() || it == "." || it == ".." }) {
                "Model folder contains an unsafe file path"
            }
            require(bytes.size <= MAX_ENTRY_BYTES) { "A model asset exceeds the 64 MB file limit" }
            totalBytes += bytes.size
            require(totalBytes <= MAX_TOTAL_BYTES) { "Model folder is too large to import (limit 128 MB)" }
            require(entries.put(normalized, bytes) == null) { "Model folder contains duplicate paths" }
        }
        val assets = entries.keys.filter {
            val ext = it.substringAfterLast('.', "").lowercase()
            ext == "obj" || ext == "gltf" || ext == "glb"
        }
        require(assets.isNotEmpty()) { "ZIP has no supported OBJ, GLB or glTF model" }
        val result = mutableListOf<ImportedMesh>()
        assets.forEach { path ->
            val parsed = when (path.substringAfterLast('.').lowercase()) {
                "obj" -> parseObj(entries.getValue(path), path.substringAfterLast('/').substringBeforeLast('.'), entries, path)
                "gltf" -> parseGltf(entries, path, entries.getValue(path))
                "glb" -> parseGlb(entries, path, entries.getValue(path))
                else -> emptyList()
            }
            result += parsed
        }
        require(result.isNotEmpty()) { "No supported triangle mesh was found in the ZIP" }
        return result
    }

    private fun InputStream.readBytesLimited(limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var count = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            count += read
            require(count <= limit) { "ZIP entry exceeds the 64 MB import limit" }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private data class ObjMaterial(val color: Int, val diffuseTextureBase64: String?)

    private fun parseObj(
        bytes: ByteArray,
        baseName: String,
        entries: Map<String, ByteArray> = emptyMap(),
        modelPath: String? = null
    ): List<ImportedMesh> {
        val sourceLines = bytes.toString(Charsets.UTF_8).lineSequence().toList()
        val materials = linkedMapOf<String, ObjMaterial>()
        if (modelPath != null) {
            sourceLines.filter { it.trimStart().startsWith("mtllib ") }.forEach { line ->
                line.trim().split(Regex("\\s+")).drop(1).forEach { libraryName ->
                    val libraryPath = resolveArchiveUri(modelPath, libraryName)
                    entries[libraryPath]?.let { materialBytes ->
                        materials.putAll(parseMtl(materialBytes, entries, libraryPath))
                    }
                }
            }
        }
        val vertices = mutableListOf<FloatArray>()
        val texCoords = mutableListOf<FloatArray>()
        val output = mutableListOf<Float>()
        val outputTexCoords = mutableListOf<Float>()
        var hasCompleteTexCoords = true
        var objectName = baseName.ifBlank { "Imported OBJ" }
        var currentMaterialColor: Int? = null
        var currentMaterialTexture: String? = null
        val meshes = mutableListOf<ImportedMesh>()
        fun flush() {
            if (output.isNotEmpty()) {
                val expandedUvs = outputTexCoords.takeIf {
                    hasCompleteTexCoords && it.size == output.size / 3 * 2
                }?.toList()
                meshes += ImportedMesh(
                    name = objectName,
                    positions = output.toList(),
                    materialColor = currentMaterialColor,
                    texCoords = expandedUvs,
                    baseColorTextureBase64 = currentMaterialTexture
                )
                output.clear()
                outputTexCoords.clear()
                hasCompleteTexCoords = true
            }
        }
        fun resolveObjIndex(rawIndex: Int, size: Int): Int =
            if (rawIndex > 0) rawIndex - 1 else size + rawIndex

        sourceLines.forEach { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "v" -> if (parts.size >= 4) vertices += floatArrayOf(
                    parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()
                )
                "vt" -> if (parts.size >= 3) texCoords += floatArrayOf(
                    parts[1].toFloat(), parts[2].toFloat()
                )
                "o", "g" -> {
                    flush()
                    objectName = parts.drop(1).joinToString(" ").ifBlank { baseName }
                }
                "usemtl" -> {
                    val material = materials[parts.drop(1).joinToString(" ")]
                    val nextColor = material?.color
                    val nextTexture = material?.diffuseTextureBase64
                    if (nextColor != currentMaterialColor || nextTexture != currentMaterialTexture) {
                        flush()
                        currentMaterialColor = nextColor
                        currentMaterialTexture = nextTexture
                    }
                }
                "f" -> {
                    data class Corner(val vertexIndex: Int, val texCoordIndex: Int?)
                    val face = parts.drop(1).map { token ->
                        val indices = token.split('/')
                        val vertexRaw = indices.firstOrNull()?.toIntOrNull()
                            ?: error("OBJ contains an invalid face vertex")
                        val vertexIndex = resolveObjIndex(vertexRaw, vertices.size)
                        val texRaw = indices.getOrNull(1)?.takeIf { it.isNotBlank() }?.toIntOrNull()
                        val texIndex = texRaw?.let { resolveObjIndex(it, texCoords.size) }
                        require(vertexIndex in vertices.indices && (texIndex == null || texIndex in texCoords.indices)) {
                            "OBJ contains an invalid face or texture coordinate index"
                        }
                        Corner(vertexIndex, texIndex)
                    }
                    require(face.size >= 3) { "OBJ contains an invalid face" }
                    for (i in 1 until face.lastIndex) {
                        listOf(face[0], face[i], face[i + 1]).forEach { corner ->
                            output.addAll(vertices[corner.vertexIndex].toList())
                            val uv = corner.texCoordIndex?.let(texCoords::get)
                            if (uv == null) {
                                hasCompleteTexCoords = false
                                outputTexCoords.add(0f)
                                outputTexCoords.add(0f)
                            } else {
                                outputTexCoords.add(uv[0])
                                outputTexCoords.add(uv[1])
                            }
                        }
                    }
                }
            }
        }
        flush()
        return meshes
    }

    private fun parseMtl(
        bytes: ByteArray,
        entries: Map<String, ByteArray>,
        materialPath: String
    ): Map<String, ObjMaterial> {
        val materials = linkedMapOf<String, ObjMaterial>()
        var currentName: String? = null
        var red = 1f
        var green = 1f
        var blue = 1f
        var alpha = 1f
        var diffuseMap: String? = null
        fun readFinite(value: String): Float = value.toFloat().also {
            require(it.isFinite()) { "OBJ material contains a non-finite color or alpha value" }
        }
        fun flush() {
            val name = currentName ?: return
            fun channel(value: Float) = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            val color = (channel(alpha) shl 24) or (channel(red) shl 16) or
                (channel(green) shl 8) or channel(blue)
            val texture = diffuseMap?.let { mapPath ->
                val resolved = resolveArchiveUri(materialPath, mapPath)
                val image = entries[resolved] ?: error("Missing OBJ diffuse texture: $mapPath")
                require(image.isNotEmpty() && image.size <= MAX_ENTRY_BYTES) {
                    "OBJ diffuse texture is empty or too large"
                }
                encodeBase64(image)
            }
            materials[name] = ObjMaterial(color, texture)
        }
        bytes.toString(Charsets.UTF_8).lineSequence().forEach { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "newmtl" -> {
                    flush()
                    currentName = parts.drop(1).joinToString(" ").ifBlank { null }
                    red = 1f; green = 1f; blue = 1f; alpha = 1f
                    diffuseMap = null
                }
                "Kd" -> if (parts.size >= 4) {
                    red = readFinite(parts[1])
                    green = readFinite(parts[2])
                    blue = readFinite(parts[3])
                }
                "d" -> if (parts.size >= 2) alpha = readFinite(parts[1])
                "Tr" -> if (parts.size >= 2) alpha = 1f - readFinite(parts[1])
                "map_Kd" -> {
                    val mapName = line.substringAfter("map_Kd").trim()
                    diffuseMap = mapName.split(Regex("\\s+")).lastOrNull()
                        ?.removeSurrounding("\"")?.takeIf { it.isNotBlank() }
                }
            }
        }
        flush()
        return materials
    }

    /** JVM- and Android-API-24-compatible Base64 decoder for glTF data URIs. */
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
        require(encoded.length % 4 == 0 && (paddingCount == 0 || encoded.length >= 4)) {
            "glTF data URI has invalid Base64 length"
        }
        require((paddingCount == 0 && bitCount == 0) ||
            (paddingCount == 1 && bitCount == 2) ||
            (paddingCount == 2 && bitCount == 4)) {
            "glTF data URI has invalid Base64 padding"
        }
        return output.toByteArray()
    }

    /** Base64 encoder independent of java.util.Base64 (minSdk 24). */
    private fun encodeBase64(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val output = StringBuilder(((bytes.size + 2) / 3) * 4)
        var index = 0
        while (index < bytes.size) {
            val a = bytes[index++].toInt() and 0xFF
            val hasB = index < bytes.size
            val b = if (hasB) bytes[index++].toInt() and 0xFF else 0
            val hasC = index < bytes.size
            val c = if (hasC) bytes[index++].toInt() and 0xFF else 0
            output.append(alphabet[a ushr 2])
            output.append(alphabet[((a and 3) shl 4) or (b ushr 4)])
            output.append(if (hasB) alphabet[((b and 15) shl 2) or (c ushr 6)] else '=')
            output.append(if (hasC) alphabet[c and 63] else '=')
        }
        return output.toString()
    }

    private fun parseGlb(entries: Map<String, ByteArray>, path: String, bytes: ByteArray): List<ImportedMesh> {
        require(bytes.size >= 20)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(buffer.int == 0x46546C67 && buffer.int == 2) { "Invalid GLB header" }
        val declaredLength = buffer.int
        require(declaredLength in 20..bytes.size)
        var json: ByteArray? = null
        var binary: ByteArray? = null
        while (buffer.position() + 8 <= declaredLength) {
            val length = buffer.int
            val type = buffer.int
            require(length >= 0 && buffer.position().toLong() + length <= declaredLength)
            when (type) {
                0x4E4F534A -> {
                    val chunk = ByteArray(length)
                    buffer.get(chunk)
                    json = chunk
                }
                0x004E4942 -> {
                    val chunk = ByteArray(length)
                    buffer.get(chunk)
                    binary = chunk
                }
                else -> {
                    // Unknown GLB chunks are ignored by this importer; skip their
                    // payload without allocating and copying an unused array.
                    buffer.position(buffer.position() + length)
                }
            }
        }
        val jsonBytes = json ?: error("GLB has no JSON chunk")
        return parseGltf(entries, path, jsonBytes, binary)
    }

    private fun parseGltf(
        entries: Map<String, ByteArray>,
        path: String,
        jsonBytes: ByteArray,
        glbBinary: ByteArray? = null
    ): List<ImportedMesh> {
        val root = JSONObject(jsonBytes.toString(Charsets.UTF_8).trimEnd('\u0000', ' ', '\n', '\r', '\t'))
        val skins = root.optJSONArray("skins")
        val animations = root.optJSONArray("animations")
        val nodes = root.optJSONArray("nodes")
        val nodeParents = HashMap<Int, Int>()
        if (nodes != null) {
            for (parentIndex in 0 until nodes.length()) {
                val children = nodes.getJSONObject(parentIndex).optJSONArray("children") ?: continue
                for (childOffset in 0 until children.length()) {
                    val childIndex = children.getInt(childOffset)
                    require(childIndex in 0 until nodes.length()) { "glTF node has an invalid child reference" }
                    require(nodeParents.put(childIndex, parentIndex) == null) { "glTF node has more than one parent" }
                }
            }
        }
        // Node transforms are immutable during this import. Cache each world matrix
        // so meshes with multiple primitives do not repeatedly walk the same hierarchy.
        val nodeWorldMatrixCache = arrayOfNulls<FloatArray>(nodes?.length() ?: 0)
        fun cachedNodeWorldMatrix(nodeIndex: Int): FloatArray {
            require(nodeIndex in nodeWorldMatrixCache.indices) { "glTF node index is invalid" }
            return nodeWorldMatrixCache[nodeIndex] ?: nodeWorldMatrix(
                nodes ?: error("glTF node array is missing"), nodeParents, nodeIndex
            ).also { nodeWorldMatrixCache[nodeIndex] = it }
        }
        val hasSkinReferences = nodes?.let { array ->
            (0 until array.length()).any { array.getJSONObject(it).has("skin") }
        } == true
        val hasRigData = (skins?.length() ?: 0) > 0 || (animations?.length() ?: 0) > 0 || hasSkinReferences
        val rigAssetId = if (hasRigData) java.util.UUID.randomUUID().toString() else null
        if (hasSkinReferences) {
            require(skins != null && nodes != null) { "glTF node references a missing skin array" }
            for (nodeIndex in 0 until nodes.length()) {
                val node = nodes.getJSONObject(nodeIndex)
                if (node.has("skin")) {
                    val skinIndex = node.getInt("skin")
                    require(skinIndex in 0 until skins.length()) { "glTF node references an invalid skin" }
                }
            }
        }
        require((root.optJSONArray("extensionsRequired")?.length() ?: 0) == 0) {
            "This glTF requires an extension that the current importer does not support"
        }
        val buffersJson = root.optJSONArray("buffers")
        val buffers = mutableListOf<ByteArray>()
        if (buffersJson != null) for (i in 0 until buffersJson.length()) {
            val item = buffersJson.getJSONObject(i)
            val uri = item.optString("uri", "")
            val data = when {
                uri.startsWith("data:") -> {
                    val comma = uri.indexOf(',')
                    require(comma >= 0 && uri.substring(0, comma).contains(";base64"))
                    decodeBase64(uri.substring(comma + 1))
                }
                uri.isBlank() -> glbBinary ?: error("glTF buffer is missing")
                else -> {
                    val resolved = resolveArchiveUri(path, uri)
                    entries[resolved] ?: error("Missing glTF buffer: $uri")
                }
            }
            require(data.size >= item.optInt("byteLength", 0)) { "glTF buffer is incomplete" }
            buffers += data
        }
        // Embed source buffers so skin, node, joint, weight and animation accessors survive project save.
        val preservedRigData = if (hasRigData) {
            // The parsed root is local to this import. Buffers have already been
            // resolved into `buffers`, so embed them in place instead of
            // serializing and reparsing the entire JSON tree.
            val preservedRoot = root
            val preservedBuffers = preservedRoot.optJSONArray("buffers")
            if (preservedBuffers != null) {
                for (bufferIndex in 0 until preservedBuffers.length()) {
                    val bufferObject = preservedBuffers.getJSONObject(bufferIndex)
                    val bufferBytes = buffers.getOrNull(bufferIndex) ?: error("glTF rig data references a missing buffer")
                    bufferObject.put("uri", "data:application/octet-stream;base64," + encodeBase64(bufferBytes))
                }
            }
            JSONObject().put("format", "crafts3d-gltf-rig-v1").put("gltf", preservedRoot).toString()
                .also { require(it.length <= 96 * 1024 * 1024) { "Rigged glTF data is too large to store in the project" } }
        } else null

        val views = root.optJSONArray("bufferViews") ?: error("glTF has no bufferViews")
        val accessors = root.optJSONArray("accessors") ?: error("glTF has no accessors")
        val meshes = root.optJSONArray("meshes") ?: error("glTF has no meshes")
        // Resolve mesh instances once. Scanning every node for every primitive
        // multiplies import work for characters with many meshes and primitives.
        val referencingNodesByMesh = mutableMapOf<Int, MutableList<Int>>()
        if (nodes != null) {
            for (nodeIndex in 0 until nodes.length()) {
                val referencedMesh = nodes.getJSONObject(nodeIndex).optInt("mesh", -1)
                if (referencedMesh >= 0) {
                    referencingNodesByMesh.getOrPut(referencedMesh) { mutableListOf() }.add(nodeIndex)
                }
            }
        }
        val materials = root.optJSONArray("materials")
        val resolvedTextures = if (materials == null) emptyMap() else
            (0 until materials.length()).mapNotNull { materialIndex ->
                resolveGltfMaterialTexture(root, materialIndex, entries, path, buffers, views)
                    ?.let { materialIndex to it }
            }.toMap()
        validateSkinAttributeAccessors(nodes, skins, meshes, accessors)
        val output = mutableListOf<ImportedMesh>()
        for (meshIndex in 0 until meshes.length()) {
            val mesh = meshes.getJSONObject(meshIndex)
            val primitives = mesh.optJSONArray("primitives") ?: continue
            for (primitiveIndex in 0 until primitives.length()) {
                val primitive = primitives.getJSONObject(primitiveIndex)
                require(primitive.optInt("mode", 4) == 4) {
                    "Only glTF triangle-list primitives are supported"
                }
                val attributes = primitive.optJSONObject("attributes")
                    ?: error("glTF primitive has no vertex attributes")
                val positionAccessor = attributes.optInt("POSITION", -1)
                require(positionAccessor >= 0) { "glTF primitive has no POSITION attribute" }
                val positions = readAccessor(positionAccessor, accessors, views, buffers, 3, 5126)
                val texCoordAccessor = attributes.optInt("TEXCOORD_0", -1)
                val sourceTexCoords = if (texCoordAccessor >= 0) {
                    readTexCoords(texCoordAccessor, accessors, views, buffers)
                        .also { require(it.size == positions.size / 3 * 2) {
                            "glTF TEXCOORD_0 count does not match POSITION"
                        } }
                } else null
                val normalAccessor = attributes.optInt("NORMAL", -1)
                val sourceNormals = if (normalAccessor >= 0) {
                    readNormals(normalAccessor, accessors, views, buffers)
                        .also { require(it.size == positions.size) {
                            "glTF NORMAL count does not match POSITION"
                        } }
                } else null
                val indices = if (primitive.has("indices")) {
                    readIndices(primitive.getInt("indices"), accessors, views, buffers)
                } else IntArray(positions.size / 3) { it }
                require(indices.size % 3 == 0) { "glTF triangle index count is invalid" }
                // Reserve exact triangle-list capacity up front. Growing boxed Float
                // lists repeatedly creates avoidable copies and GC pressure on large rigs.
                // Use primitive arrays for expanded draw streams. Boxed Float lists
                // create large temporary object graphs during character import.
                val expanded = FloatArray(indices.size * 3)
                val expandedTexCoords = if (sourceTexCoords != null) FloatArray(indices.size * 2) else null
                val expandedNormals = if (sourceNormals != null) FloatArray(indices.size * 3) else null
                indices.forEachIndexed { vertexIndex, index ->
                    require(index in 0 until positions.size / 3) { "glTF index is out of range" }
                    val sourceOffset = index * 3
                    val outputOffset = vertexIndex * 3
                    expanded[outputOffset] = positions[sourceOffset]
                    expanded[outputOffset + 1] = positions[sourceOffset + 1]
                    expanded[outputOffset + 2] = positions[sourceOffset + 2]
                    sourceTexCoords?.let { uv ->
                        val uvOffset = vertexIndex * 2
                        expandedTexCoords!![uvOffset] = uv[index * 2]
                        expandedTexCoords[uvOffset + 1] = uv[index * 2 + 1]
                    }
                    sourceNormals?.let { normal ->
                        expandedNormals!![outputOffset] = normal[sourceOffset]
                        expandedNormals[outputOffset + 1] = normal[sourceOffset + 1]
                        expandedNormals[outputOffset + 2] = normal[sourceOffset + 2]
                    }
                }
                if (expanded.isNotEmpty()) {
                    val meshName = mesh.optString("name", "Mesh ${meshIndex + 1}")
                    val referencingNodes = referencingNodesByMesh[meshIndex].orEmpty()
                    val primitiveName = meshName + if (primitives.length() > 1) " ${primitiveIndex + 1}" else ""
                    val materialIndex = primitive.optInt("material", -1)
                    val materialColor = readGltfMaterialColor(materials, materialIndex)
                    val materialTexture = resolvedTextures[materialIndex]
                    val instances = referencingNodes.ifEmpty { listOf(-1) }
                    instances.forEach { nodeIndex ->
                        val node = if (nodeIndex >= 0) nodes!!.getJSONObject(nodeIndex) else null
                        val worldMatrix = if (nodeIndex >= 0) {
                            cachedNodeWorldMatrix(nodeIndex)
                        } else identityMatrix()
                        val worldPositions = if (nodeIndex >= 0) transformPositions(expanded, worldMatrix) else expanded
                        val instanceName = if (referencingNodes.size > 1 && node != null) {
                            primitiveName + " (" + node.optString("name", "Node ${nodeIndex + 1}") + ")"
                        } else primitiveName
                        output += ImportedMesh(
                            instanceName,
                            worldPositions.asList(),
                            if (output.isEmpty()) preservedRigData else null,
                            rigAssetId,
                            meshIndex,
                            primitiveIndex,
                            if (nodeIndex >= 0) listOf(nodeIndex) else emptyList(),
                            materialColor,
                            expandedTexCoords?.asList(),
                            materialTexture,
                            expandedNormals?.let { values ->
                                (if (nodeIndex >= 0) transformNormals(values, worldMatrix) else values).asList()
                            }
                        )
                    }
                }
            }
        }
        return output
    }



    /** Applies the inverse-transpose 3x3 normal matrix and renormalizes each vector. */
    private fun transformNormals(values: FloatArray, matrix: FloatArray): FloatArray {
        require(values.size % 3 == 0 && matrix.size >= 16)
        val a = matrix[0]; val b = matrix[4]; val c = matrix[8]
        val d = matrix[1]; val e = matrix[5]; val f = matrix[9]
        val g = matrix[2]; val h = matrix[6]; val i = matrix[10]
        val c00 = e * i - f * h; val c01 = f * g - d * i; val c02 = d * h - e * g
        val c10 = c * h - b * i; val c11 = a * i - c * g; val c12 = b * g - a * h
        val c20 = b * f - c * e; val c21 = c * d - a * f; val c22 = a * e - b * d
        val determinant = a * c00 + b * c01 + c * c02
        require(determinant.isFinite() && kotlin.math.abs(determinant) > 1e-10f) {
            "glTF node transform is singular; cannot transform vertex normals"
        }
        val inverseDeterminant = 1f / determinant
        val output = FloatArray(values.size)
        for (offset in values.indices step 3) {
            val x = values[offset]; val y = values[offset + 1]; val z = values[offset + 2]
            var nx = (c00 * x + c01 * y + c02 * z) * inverseDeterminant
            var ny = (c10 * x + c11 * y + c12 * z) * inverseDeterminant
            var nz = (c20 * x + c21 * y + c22 * z) * inverseDeterminant
            val length = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            if (length > 1e-8f && length.isFinite()) { nx /= length; ny /= length; nz /= length }
            else { nx = 0f; ny = 1f; nz = 0f }
            output[offset] = nx; output[offset + 1] = ny; output[offset + 2] = nz
        }
        return output
    }

    /** Resolve the glTF PBR baseColorTexture image from URI, data URI, or GLB bufferView. */
    private fun resolveGltfMaterialTexture(
        root: JSONObject,
        materialIndex: Int,
        entries: Map<String, ByteArray>,
        modelPath: String,
        buffers: List<ByteArray>,
        views: org.json.JSONArray
    ): String? {
        val materials = root.optJSONArray("materials") ?: return null
        if (materialIndex !in 0 until materials.length()) return null
        val pbr = materials.getJSONObject(materialIndex).optJSONObject("pbrMetallicRoughness") ?: return null
        val textureInfo = pbr.optJSONObject("baseColorTexture") ?: return null
        val textures = root.optJSONArray("textures") ?: error("glTF material references a missing textures array")
        val textureIndex = textureInfo.optInt("index", -1)
        require(textureIndex in 0 until textures.length()) { "glTF material references an invalid base-color texture" }
        val imageIndex = textures.getJSONObject(textureIndex).optInt("source", -1)
        val images = root.optJSONArray("images") ?: error("glTF texture references a missing images array")
        require(imageIndex in 0 until images.length()) { "glTF texture references an invalid image" }
        val image = images.getJSONObject(imageIndex)
        val bytes = when {
            image.has("uri") -> {
                val uri = image.getString("uri")
                if (uri.startsWith("data:")) {
                    val comma = uri.indexOf(',')
                    require(comma > 4 && uri.substring(0, comma).contains(";base64")) {
                        "glTF image data URI must use Base64 encoding"
                    }
                    decodeBase64(uri.substring(comma + 1))
                } else {
                    val resolved = resolveArchiveUri(modelPath, uri)
                    entries[resolved] ?: error("Missing glTF image: $uri")
                }
            }
            image.has("bufferView") -> {
                val viewIndex = image.getInt("bufferView")
                require(viewIndex in 0 until views.length()) { "glTF image references an invalid bufferView" }
                val view = views.getJSONObject(viewIndex)
                val bufferIndex = view.optInt("buffer", -1)
                require(bufferIndex in buffers.indices) { "glTF image references a missing buffer" }
                val source = buffers[bufferIndex]
                val offset = view.optLong("byteOffset", 0L)
                val length = view.optLong("byteLength", -1L)
                require(offset >= 0L && length > 0L && offset + length <= source.size.toLong() &&
                    length <= MAX_ENTRY_BYTES) { "glTF embedded image bufferView is invalid" }
                source.copyOfRange(offset.toInt(), (offset + length).toInt())
            }
            else -> error("glTF image has no URI or bufferView")
        }
        require(bytes.isNotEmpty() && bytes.size <= MAX_ENTRY_BYTES) { "glTF image is empty or too large" }
        return encodeBase64(bytes)
    }

    /** Read glTF TEXCOORD_0 VEC2 accessors (float or normalized unsigned byte/short). */
    private fun readTexCoords(
        index: Int, accessors: org.json.JSONArray, views: org.json.JSONArray,
        buffers: List<ByteArray>
    ): FloatArray {
        require(index in 0 until accessors.length()) { "glTF TEXCOORD_0 accessor is invalid" }
        val accessor = accessors.getJSONObject(index)
        require(accessor.optString("type") == "VEC2" && !accessor.has("sparse")) {
            "glTF TEXCOORD_0 must be a non-sparse VEC2 accessor"
        }
        val component = accessor.optInt("componentType")
        val componentBytes = when (component) { 5121 -> 1; 5123 -> 2; 5126 -> 4; else -> error("Unsupported glTF TEXCOORD_0 component type") }
        val normalized = accessor.optBoolean("normalized", false)
        require(component == 5126 || normalized) { "Integer glTF TEXCOORD_0 values must be normalized" }
        val viewIndex = accessor.optInt("bufferView", -1)
        require(viewIndex in 0 until views.length()) { "glTF TEXCOORD_0 has no valid bufferView" }
        val view = views.getJSONObject(viewIndex)
        val bufferIndex = view.optInt("buffer", -1)
        require(bufferIndex in buffers.indices) { "glTF TEXCOORD_0 references a missing buffer" }
        val source = buffers[bufferIndex]
        val start = view.optLong("byteOffset", 0L) + accessor.optLong("byteOffset", 0L)
        val stride = view.optInt("byteStride", componentBytes * 2)
        val count = accessor.optInt("count", -1)
        require(count in 1..2_000_000 && start >= 0L && stride >= componentBytes * 2 &&
            stride % componentBytes == 0) { "glTF TEXCOORD_0 layout is invalid" }
        val buffer = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count * 2).also { output ->
            for (vertex in 0 until count) for (channel in 0..1) {
                val offset = start + vertex.toLong() * stride + channel * componentBytes
                require(offset >= 0L && offset + componentBytes <= source.size.toLong()) {
                    "glTF TEXCOORD_0 exceeds its buffer"
                }
                val value = when (component) {
                    5121 -> (buffer.get(offset.toInt()).toInt() and 0xFF).toFloat() / if (normalized) 255f else 1f
                    5123 -> (buffer.getShort(offset.toInt()).toInt() and 0xFFFF).toFloat() / if (normalized) 65535f else 1f
                    else -> buffer.getFloat(offset.toInt())
                }
                require(value.isFinite()) { "glTF TEXCOORD_0 contains a non-finite value" }
                output[vertex * 2 + channel] = value
            }
        }
    }

    private fun readGltfMaterialColor(materials: org.json.JSONArray?, materialIndex: Int): Int? {
        if (materialIndex < 0) return null
        require(materials != null && materialIndex in 0 until materials.length()) {
            "glTF primitive references an invalid material"
        }
        val pbr = materials.getJSONObject(materialIndex).optJSONObject("pbrMetallicRoughness")
        val factor = pbr?.optJSONArray("baseColorFactor") ?: return 0xFFFFFFFF.toInt()
        require(factor.length() == 4) { "glTF material has an invalid baseColorFactor" }
        val channels = FloatArray(4) { index ->
            factor.getDouble(index).toFloat().also {
                require(it.isFinite() && it in 0f..1f) { "glTF material color is out of range" }
            }
        }
        val alpha = (channels[3] * 255f + 0.5f).toInt()
        val red = (channels[0] * 255f + 0.5f).toInt()
        val green = (channels[1] * 255f + 0.5f).toInt()
        val blue = (channels[2] * 255f + 0.5f).toInt()
        return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
    }

    private fun identityMatrix(): FloatArray = FloatArray(16).apply {
        this[0] = 1f; this[5] = 1f; this[10] = 1f; this[15] = 1f
    }

    /** Compose all ancestor TRS/matrix transforms for one glTF mesh node. */
    private fun nodeWorldMatrix(
        nodes: org.json.JSONArray,
        parentByNode: Map<Int, Int>,
        nodeIndex: Int
    ): FloatArray {
        val chain = mutableListOf<Int>()
        val visited = HashSet<Int>()
        var cursor: Int? = nodeIndex
        while (cursor != null) {
            require(visited.add(cursor)) { "glTF node hierarchy contains a cycle" }
            chain += cursor
            cursor = parentByNode[cursor]
        }
        var world = identityMatrix()
        chain.asReversed().forEach { index ->
            world = multiplyMatrices(world, nodeLocalMatrix(nodes.getJSONObject(index)))
        }
        return world
    }

    /** Returns a column-major local matrix from either glTF matrix or TRS fields. */
    private fun nodeLocalMatrix(node: JSONObject): FloatArray {
        if (node.has("matrix")) {
            require(!node.has("translation") && !node.has("rotation") && !node.has("scale")) {
                "glTF node cannot define both matrix and TRS transforms"
            }
            val values = node.getJSONArray("matrix")
            require(values.length() == 16) { "glTF node matrix must contain 16 values" }
            return FloatArray(16) { values.getDouble(it).toFloat() }.also { matrix ->
                require(matrix.all { value -> value.isFinite() } &&
                    kotlin.math.abs(matrix[3]) < 1e-5f && kotlin.math.abs(matrix[7]) < 1e-5f &&
                    kotlin.math.abs(matrix[11]) < 1e-5f && kotlin.math.abs(matrix[15] - 1f) < 1e-5f) {
                    "glTF node matrix is not a valid affine transform"
                }
            }
        }
        fun read(key: String, count: Int, defaults: FloatArray): FloatArray {
            val array = node.optJSONArray(key) ?: return defaults
            require(array.length() == count) { "glTF node has an invalid $key transform" }
            return FloatArray(count) { array.getDouble(it).toFloat() }.also { values ->
                require(values.all { value -> value.isFinite() }) { "glTF node has a non-finite $key transform" }
            }
        }
        val t = read("translation", 3, floatArrayOf(0f, 0f, 0f))
        val q = read("rotation", 4, floatArrayOf(0f, 0f, 0f, 1f))
        val scale = read("scale", 3, floatArrayOf(1f, 1f, 1f))
        val qLength = kotlin.math.sqrt(q.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        require(qLength.isFinite() && qLength > 1e-8f) { "glTF node has an invalid rotation quaternion" }
        for (i in q.indices) q[i] /= qLength
        val x = q[0]; val y = q[1]; val z = q[2]; val w = q[3]
        val xx = x*x; val yy = y*y; val zz = z*z
        val xy = x*y; val xz = x*z; val yz = y*z
        val wx = w*x; val wy = w*y; val wz = w*z
        return identityMatrix().apply {
            this[0] = (1f - 2f*(yy + zz)) * scale[0]
            this[1] = (2f*(xy + wz)) * scale[0]
            this[2] = (2f*(xz - wy)) * scale[0]
            this[4] = (2f*(xy - wz)) * scale[1]
            this[5] = (1f - 2f*(xx + zz)) * scale[1]
            this[6] = (2f*(yz + wx)) * scale[1]
            this[8] = (2f*(xz + wy)) * scale[2]
            this[9] = (2f*(yz - wx)) * scale[2]
            this[10] = (1f - 2f*(xx + yy)) * scale[2]
            this[12] = t[0]; this[13] = t[1]; this[14] = t[2]
        }
    }

    private fun multiplyMatrices(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (column in 0..3) for (row in 0..3) {
            var value = 0f
            for (k in 0..3) value += a[k * 4 + row] * b[column * 4 + k]
            out[column * 4 + row] = value
        }
        return out
    }

    private fun transformPositions(positions: FloatArray, matrix: FloatArray): FloatArray {
        require(positions.size % 3 == 0 && matrix.size == 16)
        val output = FloatArray(positions.size)
        for (offset in positions.indices step 3) {
            val x = positions[offset]; val y = positions[offset + 1]; val z = positions[offset + 2]
            val tx = matrix[0]*x + matrix[4]*y + matrix[8]*z + matrix[12]
            val ty = matrix[1]*x + matrix[5]*y + matrix[9]*z + matrix[13]
            val tz = matrix[2]*x + matrix[6]*y + matrix[10]*z + matrix[14]
            require(tx.isFinite() && ty.isFinite() && tz.isFinite()) { "glTF node transform produced invalid mesh positions" }
            output[offset] = tx; output[offset + 1] = ty; output[offset + 2] = tz
        }
        return output
    }

    /** Resolve a glTF relative URI inside its ZIP root, checking decoded path segments too. */
    private fun resolveArchiveUri(modelPath: String, uri: String): String {
        require(uri.isNotBlank() && !uri.startsWith("/") &&
            !uri.contains('\\') && !uri.contains('?') && !uri.contains('#') &&
            !Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(uri)
        ) { "glTF references an unsafe buffer path" }
        val decoded = uri.split('/').map { segment ->
            URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }
        require(decoded.all { segment ->
            segment.isNotBlank() && segment != "." && segment != ".." &&
                !segment.contains('/') && !segment.contains('\\') &&
                !segment.contains(':') && segment.none { it == 0.toChar() }
        }) { "glTF references an unsafe buffer path" }
        val parent = modelPath.substringBeforeLast('/', "")
        val parentParts = parent.split('/').filter { it.isNotEmpty() }
        return (parentParts + decoded).joinToString("/")
    }


    /** Validate glTF skin attribute layouts before a skinned character is accepted. */
    private fun validateSkinAttributeAccessors(
        nodes: org.json.JSONArray?,
        skins: org.json.JSONArray?,
        meshes: org.json.JSONArray,
        accessors: org.json.JSONArray
    ) {
        if (nodes == null) return
        for (nodeIndex in 0 until nodes.length()) {
            val node = nodes.getJSONObject(nodeIndex)
            if (!node.has("skin") || !node.has("mesh")) continue
            val meshIndex = node.getInt("mesh")
            val skinIndex = node.getInt("skin")
            require(meshIndex in 0 until meshes.length()) { "glTF skinned node references an invalid mesh" }
            require(skins != null && skinIndex in 0 until skins.length()) { "glTF skinned node references an invalid skin" }
            val skin = skins!!.getJSONObject(skinIndex)
            val jointCount = skin.getJSONArray("joints").length()
            val primitives = meshes.getJSONObject(meshIndex).optJSONArray("primitives")
                ?: error("glTF skinned mesh has no primitives")
            for (primitiveIndex in 0 until primitives.length()) {
                val attributes = primitives.getJSONObject(primitiveIndex).optJSONObject("attributes")
                    ?: error("glTF skinned primitive has no attributes")
                val positionIndex = attributes.optInt("POSITION", -1)
                val jointsIndex = attributes.optInt("JOINTS_0", -1)
                val weightsIndex = attributes.optInt("WEIGHTS_0", -1)
                require(positionIndex in 0 until accessors.length() &&
                    jointsIndex in 0 until accessors.length() &&
                    weightsIndex in 0 until accessors.length()) {
                    "glTF skinned primitive is missing POSITION, JOINTS_0, or WEIGHTS_0"
                }
                val positionCount = accessors.getJSONObject(positionIndex).optInt("count", -1)
                val joints = accessors.getJSONObject(jointsIndex)
                val weights = accessors.getJSONObject(weightsIndex)
                require(joints.optString("type") == "VEC4" &&
                    joints.optInt("componentType") in setOf(5121, 5123) &&
                    !joints.optBoolean("normalized")) {
                    "glTF JOINTS_0 must be an unsigned byte or short VEC4 accessor"
                }
                require(weights.optString("type") == "VEC4" &&
                    weights.optInt("componentType") in setOf(5121, 5123, 5126) &&
                    (weights.optInt("componentType") == 5126 || weights.optBoolean("normalized"))) {
                    "glTF WEIGHTS_0 must be float or normalized unsigned VEC4 data"
                }
                require(joints.optInt("count", -1) == positionCount &&
                    weights.optInt("count", -1) == positionCount) {
                    "glTF skin attribute counts do not match POSITION"
                }
                require(jointCount > 0) { "glTF skin contains no joints" }
            }
        }
        if (skins != null) for (skinIndex in 0 until skins.length()) {
            val skin = skins.getJSONObject(skinIndex)
            if (!skin.has("inverseBindMatrices")) continue
            val accessorIndex = skin.getInt("inverseBindMatrices")
            require(accessorIndex in 0 until accessors.length()) {
                "glTF skin references an invalid inverse-bind accessor"
            }
            val accessor = accessors.getJSONObject(accessorIndex)
            require(accessor.optString("type") == "MAT4" &&
                accessor.optInt("componentType") == 5126 &&
                !accessor.optBoolean("normalized") &&
                accessor.optInt("count", -1) == skin.getJSONArray("joints").length()) {
                "glTF inverse-bind matrices must be float MAT4 data matching the skin joints"
            }
        }
    }

    /** Reads dense or sparse glTF NORMAL VEC3 accessors. Sparse indices are strictly increasing per glTF 2.0. */
    private fun readNormals(
        index: Int, accessors: org.json.JSONArray, views: org.json.JSONArray,
        buffers: List<ByteArray>
    ): FloatArray {
        require(index in 0 until accessors.length()) { "glTF NORMAL accessor is invalid" }
        val accessor = accessors.getJSONObject(index)
        require(accessor.optString("type") == "VEC3") { "glTF NORMAL must be a VEC3 accessor" }
        val componentType = accessor.optInt("componentType")
        val componentBytes = when (componentType) {
            5126 -> 4
            5120 -> 1
            5122 -> 2
            else -> error("glTF NORMAL must use float, signed byte, or signed short components")
        }
        val normalized = accessor.optBoolean("normalized")
        require(if (componentType == 5126) !normalized else normalized) {
            "glTF NORMAL normalization flag is invalid"
        }
        val count = accessor.optInt("count", -1)
        require(count in 1..2_000_000) { "glTF NORMAL count is invalid" }
        val packed = componentBytes * 3
        val output = ByteArray(count * packed)
        if (accessor.has("bufferView")) {
            val viewIndex = accessor.getInt("bufferView")
            require(viewIndex in 0 until views.length()) { "glTF NORMAL accessor has an invalid bufferView" }
            val view = views.getJSONObject(viewIndex)
            val bufferIndex = view.optInt("buffer", -1)
            require(bufferIndex in buffers.indices) { "glTF NORMAL accessor references a missing buffer" }
            val source = buffers[bufferIndex]
            val start = view.optLong("byteOffset", 0L) + accessor.optLong("byteOffset", 0L)
            val stride = view.optInt("byteStride", packed)
            require(start >= 0L && stride >= packed && stride % componentBytes == 0) {
                "glTF NORMAL accessor layout is invalid"
            }
            val end = start + (count - 1L) * stride + packed
            require(end <= source.size.toLong()) { "glTF NORMAL accessor exceeds its buffer" }
            repeat(count) { vertex ->
                System.arraycopy(source, (start + vertex.toLong() * stride).toInt(), output, vertex * packed, packed)
            }
        } else {
            require(accessor.has("sparse")) { "glTF NORMAL accessor has no bufferView or sparse values" }
        }
        if (accessor.has("sparse")) {
            val sparse = accessor.getJSONObject("sparse")
            val sparseCount = sparse.optInt("count", -1)
            require(sparseCount in 1..count) { "glTF NORMAL sparse count is invalid" }
            val indices = sparse.getJSONObject("indices")
            val indexComponent = indices.optInt("componentType")
            val indexBytes = when (indexComponent) {
                5121 -> 1
                5123 -> 2
                5125 -> 4
                else -> error("glTF sparse indices must use unsigned byte, short, or int")
            }
            val indexViewIndex = indices.optInt("bufferView", -1)
            require(indexViewIndex in 0 until views.length()) { "glTF NORMAL sparse indices have no valid bufferView" }
            val indexView = views.getJSONObject(indexViewIndex)
            require(!indexView.has("byteStride")) { "glTF sparse index bufferView cannot be strided" }
            val indexBufferIndex = indexView.optInt("buffer", -1)
            require(indexBufferIndex in buffers.indices) { "glTF NORMAL sparse indices reference a missing buffer" }
            val indexStart = indexView.optLong("byteOffset", 0L) + indices.optLong("byteOffset", 0L)
            val indexEnd = indexStart + sparseCount.toLong() * indexBytes
            require(indexStart >= 0L && indexEnd <= buffers[indexBufferIndex].size.toLong()) {
                "glTF NORMAL sparse indices exceed their buffer"
            }
            val indexBuffer = ByteBuffer.wrap(buffers[indexBufferIndex]).order(ByteOrder.LITTLE_ENDIAN)
            val values = sparse.getJSONObject("values")
            val valueViewIndex = values.optInt("bufferView", -1)
            require(valueViewIndex in 0 until views.length()) { "glTF NORMAL sparse values have no valid bufferView" }
            val valueView = views.getJSONObject(valueViewIndex)
            require(!valueView.has("byteStride")) { "glTF sparse value bufferView cannot be strided" }
            val valueBufferIndex = valueView.optInt("buffer", -1)
            require(valueBufferIndex in buffers.indices) { "glTF NORMAL sparse values reference a missing buffer" }
            val valueStart = valueView.optLong("byteOffset", 0L) + values.optLong("byteOffset", 0L)
            val valueEnd = valueStart + sparseCount.toLong() * packed
            require(valueStart >= 0L && valueEnd <= buffers[valueBufferIndex].size.toLong()) {
                "glTF NORMAL sparse values exceed their buffer"
            }
            val valueBuffer = ByteBuffer.wrap(buffers[valueBufferIndex]).order(ByteOrder.LITTLE_ENDIAN)
            var previous = -1
            repeat(sparseCount) { sparseIndex ->
                val indexOffset = (indexStart + sparseIndex.toLong() * indexBytes).toInt()
                val vertex = when (indexComponent) {
                    5121 -> indexBuffer.get(indexOffset).toInt() and 0xFF
                    5123 -> indexBuffer.getShort(indexOffset).toInt() and 0xFFFF
                    else -> indexBuffer.getInt(indexOffset).toLong().also {
                        require(it in 0..Int.MAX_VALUE.toLong()) { "glTF NORMAL sparse index is out of range" }
                    }.toInt()
                }
                require(vertex in 0 until count && vertex > previous) {
                    "glTF NORMAL sparse indices must be unique, increasing, and in range"
                }
                previous = vertex
                System.arraycopy(buffers[valueBufferIndex], (valueStart + sparseIndex.toLong() * packed).toInt(),
                    output, vertex * packed, packed)
            }
        }
        val buffer = ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count * 3).also { values ->
            repeat(count) { vertex ->
                repeat(3) { component ->
                    val offset = vertex * packed + component * componentBytes
                    val value = when (componentType) {
                        5126 -> buffer.getFloat(offset)
                        5120 -> (buffer.get(offset).toInt() / 127f).coerceAtLeast(-1f)
                        else -> (buffer.getShort(offset).toInt() / 32767f).coerceAtLeast(-1f)
                    }
                    require(value.isFinite()) { "glTF NORMAL contains a non-finite value" }
                    values[vertex * 3 + component] = value
                }
            }
        }
    }

    private fun readAccessor(
        index: Int, accessors: org.json.JSONArray, views: org.json.JSONArray,
        buffers: List<ByteArray>, expectedComponents: Int, expectedType: Int
    ): FloatArray {
        val accessor = accessors.getJSONObject(index)
        require(accessor.optString("type") == "VEC3" && accessor.optInt("componentType") == expectedType)
        require(!accessor.optBoolean("normalized") && !accessor.has("sparse")) {
            "glTF uses an unsupported normalized or sparse vertex accessor"
        }
        val viewIndex = accessor.optInt("bufferView", -1)
        require(viewIndex in 0 until views.length()) { "glTF vertex accessor has no valid bufferView" }
        val view = views.getJSONObject(viewIndex)
        val bufferIndex = view.optInt("buffer", -1)
        require(bufferIndex in buffers.indices) { "glTF vertex accessor references a missing buffer" }
        val source = buffers[bufferIndex]
        val start = view.optLong("byteOffset", 0L) + accessor.optLong("byteOffset", 0L)
        val stride = view.optInt("byteStride", expectedComponents * 4)
        val count = accessor.getInt("count")
        require(count in 1..2_000_000 && stride >= expectedComponents * 4 && stride % 4 == 0)
        require(start >= 0L)
        val buffer = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN)
        val result = FloatArray(count * expectedComponents)
        for (i in 0 until count) for (component in 0 until expectedComponents) {
            val offset = start + i.toLong() * stride + component * 4L
            require(offset >= 0L && offset + 4L <= source.size.toLong()) {
                "glTF vertex accessor exceeds its buffer"
            }
            result[i * expectedComponents + component] = buffer.getFloat(offset.toInt())
        }
        return result
    }

    private fun readIndices(
        index: Int, accessors: org.json.JSONArray, views: org.json.JSONArray,
        buffers: List<ByteArray>
    ): IntArray {
        val accessor = accessors.getJSONObject(index)
        require(accessor.optString("type") == "SCALAR" && !accessor.optBoolean("normalized") &&
            !accessor.has("sparse")) { "glTF uses an unsupported index accessor" }
        val component = accessor.optInt("componentType")
        val size = when (component) { 5121 -> 1; 5123 -> 2; 5125 -> 4; else -> error("Unsupported glTF index type") }
        val viewIndex = accessor.optInt("bufferView", -1)
        require(viewIndex in 0 until views.length()) { "glTF index accessor has no valid bufferView" }
        val view = views.getJSONObject(viewIndex)
        val bufferIndex = view.optInt("buffer", -1)
        require(bufferIndex in buffers.indices) { "glTF index accessor references a missing buffer" }
        val source = buffers[bufferIndex]
        val start = view.optLong("byteOffset", 0L) + accessor.optLong("byteOffset", 0L)
        val stride = view.optInt("byteStride", size)
        val count = accessor.getInt("count")
        require(count in 1..6_000_000 && stride >= size && start >= 0L)
        val buffer = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN)
        return IntArray(count) { i ->
            val offset = start + i.toLong() * stride
            require(offset >= 0L && offset + size <= source.size.toLong()) {
                "glTF index accessor exceeds its buffer"
            }
            when (component) {
                5121 -> buffer.get(offset.toInt()).toInt() and 0xFF
                5123 -> buffer.getShort(offset.toInt()).toInt() and 0xFFFF
                else -> buffer.getInt(offset.toInt())
            }
        }
    }
}
