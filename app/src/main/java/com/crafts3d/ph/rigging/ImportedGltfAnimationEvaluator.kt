package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToInt

/** One evaluated imported glTF animation pose, ready for the viewport skinning path. */
data class ImportedGltfAnimationPose(
    val rig: ManualRig,
    val structure: ImportedGltfRigStructure
)

/**
 * Samples glTF animation channels and converts the resulting node hierarchy into
 * the editable rig's world-space joint transforms. STEP, LINEAR and CUBICSPLINE
 * channels are supported for translation, rotation and scale.
 */
object ImportedGltfAnimationEvaluator {
    private data class AccessorValues(val values: FloatArray, val count: Int, val components: Int)
    private data class ParsedChannel(
        val nodeIndex: Int,
        val path: String,
        val times: FloatArray,
        val output: FloatArray,
        val components: Int,
        val interpolation: String
    )
    private data class ParsedClip(val channels: List<ParsedChannel>)
    private val parsedClipCache = java.util.WeakHashMap<String, MutableMap<Int, ParsedClip>>()
    private data class Channel(val nodeIndex: Int, val path: String, val sampler: JSONObject)

    /** Returns imported source keyframe times on the editor's 30 fps frame ruler. */
    fun keyframeFrames(
        rigDataJson: String,
        animationIndex: Int = 0,
        framesPerSecond: Int = 30
    ): List<Int> {
        require(framesPerSecond > 0) { "Frame rate must be positive" }
        val clip = synchronized(parsedClipCache) {
            parsedClipCache.getOrPut(rigDataJson) { mutableMapOf() }
                .getOrPut(animationIndex) { compileClip(rigDataJson, animationIndex) }
        }
        return clip.channels
            .flatMap { channel -> channel.times.map { (it * framesPerSecond).roundToInt() } }
            .distinct()
            .sorted()
    }

    /**
     * Removes the imported source samples whose displayed 30-fps frame matches [frame].
     * The source glTF payload is rewritten with new embedded accessors; unrelated
     * channels, samples, materials, meshes and skin data remain byte-for-byte intact.
     * Returns null when this clip has no source key at the requested frame.
     */
    fun deleteKeyframesAtFrame(
        rigDataJson: String,
        animationIndex: Int,
        frame: Int,
        framesPerSecond: Int = 30
    ): String? {
        require(frame >= 0 && framesPerSecond > 0)
        val wrapper = JSONObject(rigDataJson)
        val gltf = wrapper.getJSONObject("gltf")
        val animations = gltf.optJSONArray("animations") ?: return null
        if (animationIndex !in 0 until animations.length()) return null
        val animation = animations.getJSONObject(animationIndex)
        val samplers = animation.optJSONArray("samplers") ?: return null
        val channels = animation.optJSONArray("channels") ?: return null
        val buffers = decodeBuffers(gltf.optJSONArray("buffers")).toMutableList()
        val samplersToRemove = linkedSetOf<Int>()
        val samplerUpdates = linkedMapOf<Int, Pair<Int, Int>>()
        var changed = false

        val referencedSamplers = (0 until channels.length()).mapNotNull { index ->
            val channel = channels.optJSONObject(index) ?: return@mapNotNull null
            val target = channel.optJSONObject("target") ?: return@mapNotNull null
            if (target.optString("path") !in setOf("translation", "rotation", "scale")) return@mapNotNull null
            channel.optInt("sampler", -1).takeIf { it in 0 until samplers.length() }
        }.distinct()

        for (samplerIndex in referencedSamplers) {
            val sampler = samplers.getJSONObject(samplerIndex)
            val inputIndex = sampler.optInt("input", -1)
            val outputIndex = sampler.optInt("output", -1)
            val input = readAccessor(gltf, buffers, inputIndex, "SCALAR")
            val interpolation = sampler.optString("interpolation", "LINEAR")
            val targetPath = (0 until channels.length()).asSequence()
                .map { channels.getJSONObject(it) }
                .firstOrNull { it.optInt("sampler", -1) == samplerIndex }
                ?.optJSONObject("target")?.optString("path")
                ?: continue
            val components = if (targetPath == "rotation") 4 else 3
            val output = readAccessor(gltf, buffers, outputIndex, if (components == 4) "VEC4" else "VEC3")
            val keysPerSample = if (interpolation == "CUBICSPLINE") 3 else 1
            require(output.count == input.count * keysPerSample) {
                "Imported animation output does not match its input samples"
            }
            val keep = input.values.indices.filter { index ->
                (input.values[index] * framesPerSecond).roundToInt() != frame
            }
            if (keep.size == input.count) continue
            changed = true
            if (keep.isEmpty()) {
                samplersToRemove += samplerIndex
                continue
            }
            val filteredTimes = FloatArray(keep.size) { input.values[keep[it]] }
            val outputStride = components * keysPerSample
            val filteredOutput = FloatArray(keep.size * outputStride)
            keep.forEachIndexed { destination, source ->
                for (component in 0 until outputStride) {
                    filteredOutput[destination * outputStride + component] =
                        output.values[source * outputStride + component]
                }
            }
            val newInput = appendFloatAccessor(
                gltf, buffers, filteredTimes, filteredTimes.size, "SCALAR"
            )
            val newOutput = appendFloatAccessor(
                gltf, buffers, filteredOutput, filteredOutput.size / components,
                if (components == 4) "VEC4" else "VEC3"
            )
            samplerUpdates[samplerIndex] = newInput to newOutput
        }
        if (!changed) return null

        samplerUpdates.forEach { (index, accessors) ->
            samplers.getJSONObject(index).put("input", accessors.first).put("output", accessors.second)
        }
        val retainedChannels = org.json.JSONArray()
        for (index in 0 until channels.length()) {
            val channel = channels.getJSONObject(index)
            if (channel.optInt("sampler", -1) !in samplersToRemove) retainedChannels.put(channel)
        }
        animation.put("channels", retainedChannels)
        if (retainedChannels.length() == 0) {
            val retainedAnimations = org.json.JSONArray()
            for (index in 0 until animations.length()) {
                if (index != animationIndex) retainedAnimations.put(animations.getJSONObject(index))
            }
            gltf.put("animations", retainedAnimations)
        }
        val bufferArray = gltf.getJSONArray("buffers")
        buffers.drop(bufferArray.length()).forEach { bytes ->
            bufferArray.put(JSONObject()
                .put("byteLength", bytes.size)
                .put("uri", "data:application/octet-stream;base64," +
                    encodeBase64(bytes)))
        }
        return wrapper.toString()
    }

    private fun appendFloatAccessor(
        gltf: JSONObject,
        buffers: MutableList<ByteArray>,
        values: FloatArray,
        count: Int,
        type: String
    ): Int {
        require(values.isNotEmpty() && values.all { it.isFinite() })
        val bytes = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            values.forEach { putFloat(it) }
        }.array()
        val bufferIndex = buffers.size
        buffers += bytes
        val bufferArray = gltf.getJSONArray("buffers")
        bufferArray.put(JSONObject()
            .put("byteLength", bytes.size)
            .put("uri", "data:application/octet-stream;base64," +
                encodeBase64(bytes)))
        val views = gltf.getJSONArray("bufferViews")
        val viewIndex = views.length()
        views.put(JSONObject().put("buffer", bufferIndex).put("byteOffset", 0).put("byteLength", bytes.size))
        val accessors = gltf.getJSONArray("accessors")
        val accessorIndex = accessors.length()
        accessors.put(JSONObject()
            .put("bufferView", viewIndex).put("byteOffset", 0)
            .put("componentType", 5126).put("count", count).put("type", type))
        return accessorIndex
    }

    fun evaluate(
        rigDataJson: String,
        structure: ImportedGltfRigStructure,
        animationIndex: Int,
        timeSeconds: Float,
        baseRig: ManualRig,
        assetId: String
    ): ImportedGltfAnimationPose {
        require(assetId.isNotBlank()) { "Imported animation asset ID is missing" }
        val pose = evaluateStructure(rigDataJson, structure, animationIndex, timeSeconds)
        val skinIndices = pose.nodes.filter { it.meshIndex != null && it.skinIndex != null }
            .mapNotNull { it.skinIndex }.distinct()
        require(skinIndices.isNotEmpty()) { "Imported animation has no skinned mesh" }
        val animatedRig = ImportedGltfManualRigAdapter.toCombinedManualRig(
            pose, skinIndices, assetId, baseRig.sceneObjectParentId
        )
        // Bone Handle wireframes are independent controls, but a handle created in
        // "follows source" mode must be evaluated against this frame's animated joint,
        // not the bind-pose joint retained by the editing session.
        val animatedJointsById = animatedRig.joints.associateBy { it.id }
        val animatedHandles = baseRig.boneHandles.map { handle ->
            val source = animatedJointsById[handle.sourceJointId]
            if (source != null) {
                // During imported-clip evaluation, keep the visual control wireframe
                // registered to its source joint in the evaluated pose. The stored
                // offset is preserved; only the displayed animated position changes.
                handle.copy(
                    position = Vector3(
                        source.position.x + handle.sourceOffset.x,
                        source.position.y + handle.sourceOffset.y,
                        source.position.z + handle.sourceOffset.z
                    )
                )
            } else handle
        }
        return ImportedGltfAnimationPose(
            baseRig.copy(joints = animatedRig.joints, boneHandles = animatedHandles),
            pose
        )
    }

    private fun evaluateStructure(
        rigDataJson: String,
        structure: ImportedGltfRigStructure,
        animationIndex: Int,
        timeSeconds: Float
    ): ImportedGltfRigStructure {
        require(timeSeconds.isFinite() && timeSeconds >= 0f) { "Animation time is invalid" }
        val clip = synchronized(parsedClipCache) {
            parsedClipCache.getOrPut(rigDataJson) { mutableMapOf() }
                .getOrPut(animationIndex) { compileClip(rigDataJson, animationIndex) }
        }
        val overrides = HashMap<Int, ImportedGltfNode>()
        for (channel in clip.channels) {
            val original = structure.node(channel.nodeIndex)
                ?: error("Animation channel references a missing node")
            val sampled = sample(
                channel.times,
                channel.output,
                channel.components,
                channel.interpolation,
                timeSeconds
            )
            val current = overrides[channel.nodeIndex] ?: original
            overrides[channel.nodeIndex] = when (channel.path) {
                "translation" -> current.copy(translation = Vector3(sampled[0], sampled[1], sampled[2]))
                "scale" -> current.copy(scale = Vector3(sampled[0], sampled[1], sampled[2]))
                else -> current.copy(rotation = normalizeQuaternion(sampled).toList())
            }
        }
        return structure.copy(nodes = structure.nodes.map { overrides[it.index] ?: it })
    }

    /** Parse and decode one animation clip once; playback frames only sample cached arrays. */
    private fun compileClip(rigDataJson: String, animationIndex: Int): ParsedClip {
        val wrapper = JSONObject(rigDataJson)
        require(wrapper.optString("format") == "crafts3d-gltf-rig-v1") {
            "Unsupported imported glTF rig data"
        }
        val gltf = wrapper.getJSONObject("gltf")
        val animations = gltf.optJSONArray("animations") ?: error("Imported model has no skeletal animations")
        require(animationIndex in 0 until animations.length()) { "Imported animation does not exist" }
        val buffers = decodeBuffers(gltf.optJSONArray("buffers"))
        val animation = animations.getJSONObject(animationIndex)
        val samplers = animation.getJSONArray("samplers")
        val channels = animation.getJSONArray("channels")
        val parsed = ArrayList<ParsedChannel>(channels.length())
        for (channelIndex in 0 until channels.length()) {
            val channel = channels.getJSONObject(channelIndex)
            val target = channel.optJSONObject("target") ?: continue
            val path = target.optString("path")
            if (path !in setOf("translation", "rotation", "scale")) continue
            val nodeIndex = target.optInt("node", -1)
            val samplerIndex = channel.optInt("sampler", -1)
            require(nodeIndex >= 0 && samplerIndex in 0 until samplers.length()) {
                "Animation channel references an invalid node or sampler"
            }
            val sampler = samplers.getJSONObject(samplerIndex)
            val times = readAccessor(gltf, buffers, sampler.optInt("input", -1), "SCALAR")
            val components = if (path == "rotation") 4 else 3
            val output = readAccessor(
                gltf, buffers, sampler.optInt("output", -1),
                if (components == 4) "VEC4" else "VEC3"
            )
            require(times.count > 0 && times.values.all { it.isFinite() } &&
                (1 until times.values.size).all { index -> times.values[index] > times.values[index - 1] }) {
                "Animation input times must be finite and strictly increasing"
            }
            val interpolation = sampler.optString("interpolation", "LINEAR")
            require(interpolation in setOf("STEP", "LINEAR", "CUBICSPLINE")) {
                "Unsupported glTF animation interpolation"
            }
            val expectedOutputCount = times.count * if (interpolation == "CUBICSPLINE") 3 else 1
            require(output.count == expectedOutputCount && output.components == components) {
                "Animation output accessor does not match its input sampler"
            }
            parsed += ParsedChannel(nodeIndex, path, times.values, output.values, components, interpolation)
        }
        require(parsed.isNotEmpty()) { "Imported glTF animation has no supported joint transform channels" }
        return ParsedClip(parsed)
    }

    private fun readAccessor(gltf: JSONObject, buffers: List<ByteArray>, index: Int, expectedType: String): AccessorValues {
        val accessors = gltf.getJSONArray("accessors")
        val views = gltf.getJSONArray("bufferViews")
        require(index in 0 until accessors.length()) { "Animation references an invalid accessor" }
        val accessor = accessors.getJSONObject(index)
        require(accessor.optString("type") == expectedType &&
            accessor.optInt("componentType") == 5126 &&
            !accessor.optBoolean("normalized") && !accessor.has("sparse")) {
            "Animation accessors must use non-sparse float data"
        }
        val components = when (expectedType) { "SCALAR" -> 1; "VEC3" -> 3; "VEC4" -> 4; else -> error("Unsupported animation accessor type") }
        val viewIndex = accessor.optInt("bufferView", -1)
        require(viewIndex in 0 until views.length()) { "Animation accessor has no bufferView" }
        val view = views.getJSONObject(viewIndex)
        val bufferIndex = view.optInt("buffer", -1)
        require(bufferIndex in buffers.indices) { "Animation accessor references a missing buffer" }
        val source = buffers[bufferIndex]
        val count = accessor.optInt("count", -1)
        val start = view.optLong("byteOffset", 0L) + accessor.optLong("byteOffset", 0L)
        val packed = components * 4
        val stride = view.optInt("byteStride", packed)
        require(count in 1..2_000_000 && start >= 0L && stride >= packed && stride % 4 == 0)
        require(start + (count - 1L) * stride + packed <= source.size.toLong()) {
            "Animation accessor exceeds its buffer"
        }
        val buffer = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN)
        val values = FloatArray(count * components) { flat ->
            val vertex = flat / components
            val component = flat % components
            buffer.getFloat((start + vertex.toLong() * stride + component * 4L).toInt())
        }
        require(values.all { it.isFinite() }) { "Animation accessor contains non-finite values" }
        return AccessorValues(values, count, components)
    }

    private fun decodeBuffers(array: org.json.JSONArray?): List<ByteArray> {
        require(array != null && array.length() > 0) { "Imported glTF has no embedded animation buffers" }
        return (0 until array.length()).map { index ->
            val uri = array.getJSONObject(index).optString("uri")
            val comma = uri.indexOf(',')
            require(uri.startsWith("data:") && comma >= 0 && uri.substring(0, comma).contains(";base64")) {
                "Imported animation buffer is not embedded"
            }
            decodeBase64(uri.substring(comma + 1))
        }
    }

    private fun encodeBase64(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val output = StringBuilder((bytes.size + 2) / 3 * 4)
        var index = 0
        while (index < bytes.size) {
            val first = bytes[index].toInt() and 0xFF
            val hasSecond = index + 1 < bytes.size
            val hasThird = index + 2 < bytes.size
            val second = if (hasSecond) bytes[index + 1].toInt() and 0xFF else 0
            val third = if (hasThird) bytes[index + 2].toInt() and 0xFF else 0
            output.append(alphabet[first ushr 2])
            output.append(alphabet[((first and 0x03) shl 4) or (second ushr 4)])
            output.append(if (hasSecond) alphabet[((second and 0x0F) shl 2) or (third ushr 6)] else '=')
            output.append(if (hasThird) alphabet[third and 0x3F] else '=')
            index += 3
        }
        return output.toString()
    }

    private fun decodeBase64(encoded: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val output = java.io.ByteArrayOutputStream(encoded.length * 3 / 4)
        var accumulator = 0
        var bits = 0
        var padding = false
        encoded.forEach { character ->
            if (character == '=') {
                padding = true
            } else {
                require(!padding) { "Animation buffer contains invalid Base64" }
                val value = alphabet.indexOf(character)
                require(value >= 0) { "Animation buffer contains invalid Base64" }
                accumulator = (accumulator shl 6) or value
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    output.write((accumulator shr bits) and 0xFF)
                }
            }
        }
        return output.toByteArray()
    }

    private fun sample(times: FloatArray, output: FloatArray, components: Int, interpolation: String, time: Float): FloatArray {
        val last = times.lastIndex
        if (time <= times[0]) return keyValue(output, 0, components, interpolation)
        if (time >= times[last]) return keyValue(output, last, components, interpolation)
        var upper = 1
        while (upper < times.size && times[upper] < time) upper++
        val lower = upper - 1
        if (interpolation == "STEP") return keyValue(output, lower, components, interpolation)
        val duration = times[upper] - times[lower]
        val t = ((time - times[lower]) / duration).coerceIn(0f, 1f)
        if (interpolation == "CUBICSPLINE") {
            val p0 = keyValue(output, lower, components, interpolation)
            val m0 = tangentValue(output, lower, components, 2)
            val p1 = keyValue(output, upper, components, interpolation)
            val m1 = tangentValue(output, upper, components, 0)
            val t2 = t * t
            val t3 = t2 * t
            val h00 = 2f * t3 - 3f * t2 + 1f
            val h10 = t3 - 2f * t2 + t
            val h01 = -2f * t3 + 3f * t2
            val h11 = t3 - t2
            return FloatArray(components) { index ->
                h00 * p0[index] + h10 * duration * m0[index] +
                    h01 * p1[index] + h11 * duration * m1[index]
            }.let { if (components == 4) normalizeQuaternion(it) else it }
        }
        val a = keyValue(output, lower, components, interpolation)
        val b = keyValue(output, upper, components, interpolation)
        return if (components == 4) slerp(a, b, t) else FloatArray(components) { a[it] + (b[it] - a[it]) * t }
    }

    private fun keyValue(values: FloatArray, key: Int, components: Int, interpolation: String): FloatArray {
        val stride = if (interpolation == "CUBICSPLINE") components * 3 else components
        val offset = key * stride + if (interpolation == "CUBICSPLINE") components else 0
        return FloatArray(components) { values[offset + it] }
    }

    private fun tangentValue(values: FloatArray, key: Int, components: Int, part: Int): FloatArray {
        val offset = key * components * 3 + part * components
        return FloatArray(components) { values[offset + it] }
    }

    private fun slerp(a: FloatArray, b: FloatArray, amount: Float): FloatArray {
        val qa = normalizeQuaternion(a)
        var qb = normalizeQuaternion(b)
        var dot = qa.indices.sumOf { (qa[it] * qb[it]).toDouble() }.toFloat()
        if (dot < 0f) {
            qb = FloatArray(4) { -qb[it] }
            dot = -dot
        }
        if (dot > 0.9995f) return normalizeQuaternion(FloatArray(4) { qa[it] + (qb[it] - qa[it]) * amount })
        val theta = acos(dot.coerceIn(-1f, 1f))
        val denominator = sin(theta)
        val left = sin((1f - amount) * theta) / denominator
        val right = sin(amount * theta) / denominator
        return normalizeQuaternion(FloatArray(4) { qa[it] * left + qb[it] * right })
    }

    private fun normalizeQuaternion(value: FloatArray): FloatArray {
        require(value.size == 4 && value.all { it.isFinite() }) { "Animation quaternion is invalid" }
        val length = sqrt(value.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        require(length.isFinite() && length > 1e-8f) { "Animation quaternion has zero length" }
        return FloatArray(4) { value[it] / length }
    }
}
