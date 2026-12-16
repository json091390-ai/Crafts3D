package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import org.json.JSONObject

/**
 * Read-only structural view of an embedded glTF rig.
 *
 * This deliberately keeps glTF node indices stable: skin joint arrays refer to node
 * indices, not to a compacted list of only deforming joints. The editor can use this
 * structure to construct editable controls without losing intermediary transform nodes.
 */
data class ImportedGltfNode(
    val index: Int,
    val name: String,
    val parentNodeIndex: Int?,
    val translation: Vector3,
    /** glTF quaternion in x, y, z, w order. */
    val rotation: List<Float>,
    val scale: Vector3,
    val meshIndex: Int?,
    val skinIndex: Int?,
    /** Exact glTF column-major local matrix when the source node was matrix-authored. */
    val localMatrix: List<Float> = emptyList()
)

data class ImportedGltfSkin(
    val index: Int,
    val name: String,
    val jointNodeIndices: List<Int>,
    val skeletonRootNodeIndex: Int?,
    val inverseBindMatricesAccessor: Int?
)

data class ImportedGltfRigStructure(
    val nodes: List<ImportedGltfNode>,
    val skins: List<ImportedGltfSkin>,
    val animationNames: List<String>
) {
    fun node(index: Int): ImportedGltfNode? = nodes.getOrNull(index)?.takeIf { it.index == index }

    fun skinForNode(nodeIndex: Int): ImportedGltfSkin? {
        val skinIndex = node(nodeIndex)?.skinIndex ?: return null
        return skins.getOrNull(skinIndex)?.takeIf { it.index == skinIndex }
    }
}

/**
 * Decodes the hierarchy and skin references from ZipModelImporter's embedded glTF
 * payload. It does not yet perform skin deformation or animation playback.
 */
object ImportedGltfRigDecoder {
    fun decode(source: String): ImportedGltfRigStructure {
        require(source.length <= 96 * 1024 * 1024) { "Imported glTF rig data is too large" }
        val wrapper = JSONObject(source)
        require(wrapper.optString("format") == "crafts3d-gltf-rig-v1") {
            "Unsupported imported rig data format"
        }
        val gltf = wrapper.optJSONObject("gltf") ?: error("Imported rig has no glTF document")
        require(gltf.optJSONObject("asset")?.optString("version") == "2.0") {
            "Imported rig is not glTF 2.0"
        }
        val nodesJson = gltf.optJSONArray("nodes") ?: error("Imported rig has no node hierarchy")
        val parentByNode = HashMap<Int, Int>()
        for (parentIndex in 0 until nodesJson.length()) {
            val parent = nodesJson.getJSONObject(parentIndex)
            val children = parent.optJSONArray("children") ?: continue
            for (childOffset in 0 until children.length()) {
                val childIndex = children.getInt(childOffset)
                require(childIndex in 0 until nodesJson.length()) { "glTF node has an invalid child reference" }
                require(parentByNode.put(childIndex, parentIndex) == null) {
                    "glTF node has more than one parent"
                }
            }
        }

        val skinsJson = gltf.optJSONArray("skins")
        val skins = if (skinsJson == null) emptyList() else (0 until skinsJson.length()).map { skinIndex ->
            val skin = skinsJson.getJSONObject(skinIndex)
            val jointsJson = skin.optJSONArray("joints") ?: error("glTF skin has no joints")
            require(jointsJson.length() > 0) { "glTF skin has no joints" }
            val joints = (0 until jointsJson.length()).map { offset ->
                jointsJson.getInt(offset).also { require(it in 0 until nodesJson.length()) { "glTF skin has an invalid joint node" } }
            }
            require(joints.distinct().size == joints.size) { "glTF skin contains duplicate joints" }
            val skeletonRoot = if (skin.has("skeleton")) skin.getInt("skeleton") else null
            require(skeletonRoot == null || skeletonRoot in 0 until nodesJson.length()) {
                "glTF skin has an invalid skeleton root"
            }
            val inverseBind = if (skin.has("inverseBindMatrices")) skin.getInt("inverseBindMatrices") else null
            require(inverseBind == null || inverseBind >= 0) { "glTF skin has an invalid inverse-bind accessor" }
            ImportedGltfSkin(
                index = skinIndex,
                name = skin.optString("name", "Skin ${skinIndex + 1}"),
                jointNodeIndices = joints,
                skeletonRootNodeIndex = skeletonRoot,
                inverseBindMatricesAccessor = inverseBind
            )
        }

        val nodes = (0 until nodesJson.length()).map { index ->
            val node = nodesJson.getJSONObject(index)
            val authoredMatrix = if (node.has("matrix")) {
                val values = node.optJSONArray("matrix") ?: error("glTF node matrix is invalid")
                require(values.length() == 16) { "glTF node matrix must contain 16 values" }
                List(16) { values.getDouble(it).toFloat().also { value -> require(value.isFinite()) { "glTF node matrix is invalid" } } }
            } else emptyList()
            val (translation, rotation, scale) = if (node.has("matrix")) {
                node.readMatrixTransform()
            } else {
                Triple(
                    node.optFloatArray("translation", 3, floatArrayOf(0f, 0f, 0f)),
                    node.optFloatArray("rotation", 4, floatArrayOf(0f, 0f, 0f, 1f)),
                    node.optFloatArray("scale", 3, floatArrayOf(1f, 1f, 1f))
                )
            }
            require((translation + rotation + scale).all { it.isFinite() }) {
                "glTF node contains a non-finite transform"
            }
            val meshIndex = if (node.has("mesh")) node.getInt("mesh") else null
            val skinIndex = if (node.has("skin")) node.getInt("skin") else null
            require(meshIndex == null || meshIndex >= 0) { "glTF node has an invalid mesh reference" }
            require(skinIndex == null || skinIndex in skins.indices) { "glTF node has an invalid skin reference" }
            ImportedGltfNode(
                index = index,
                name = node.optString("name", "Node ${index + 1}"),
                parentNodeIndex = parentByNode[index],
                translation = Vector3(translation[0], translation[1], translation[2]),
                rotation = rotation.toList(),
                scale = Vector3(scale[0], scale[1], scale[2]),
                meshIndex = meshIndex,
                skinIndex = skinIndex,
                localMatrix = authoredMatrix
            )
        }
        // A hierarchy cycle would make world-transform evaluation recurse forever.
        nodes.forEach { start ->
            val visited = HashSet<Int>()
            var cursor: ImportedGltfNode? = start
            while (cursor != null) {
                require(visited.add(cursor.index)) { "glTF node hierarchy contains a cycle" }
                cursor = cursor.parentNodeIndex?.let(nodes::get)
            }
        }
        val animations = gltf.optJSONArray("animations")
        val animationNames = if (animations == null) emptyList() else (0 until animations.length()).map { index ->
            animations.getJSONObject(index).optString("name", "Animation ${index + 1}")
        }
        return ImportedGltfRigStructure(nodes, skins, animationNames)
    }


    /**
     * Extracts approximate TRS editor values while the exact source matrix is
     * retained separately on ImportedGltfNode. Consumers must use localMatrix
     * for affine composition; the extracted values are not a shear-preserving substitute.
     */
    private fun JSONObject.readMatrixTransform(): Triple<FloatArray, FloatArray, FloatArray> {
        require(!has("translation") && !has("rotation") && !has("scale")) {
            "glTF node cannot define both matrix and TRS transforms"
        }
        val matrix = getJSONArray("matrix")
        require(matrix.length() == 16) { "glTF node matrix must contain 16 values" }
        val m = FloatArray(16) { matrix.getDouble(it).toFloat() }
        require(m.all { it.isFinite() } && kotlin.math.abs(m[3]) < 1e-5f &&
            kotlin.math.abs(m[7]) < 1e-5f && kotlin.math.abs(m[11]) < 1e-5f &&
            kotlin.math.abs(m[15] - 1f) < 1e-5f) {
            "glTF node matrix is invalid"
        }
        fun length(x: Float, y: Float, z: Float) = kotlin.math.sqrt(x*x + y*y + z*z)
        var sx = length(m[0], m[1], m[2])
        val sy = length(m[4], m[5], m[6])
        val sz = length(m[8], m[9], m[10])
        require(sx > 1e-6f && sy > 1e-6f && sz > 1e-6f) {
            "glTF node matrix has a zero scale"
        }
        val determinant =
            m[0] * (m[5] * m[10] - m[9] * m[6]) -
            m[4] * (m[1] * m[10] - m[9] * m[2]) +
            m[8] * (m[1] * m[6] - m[5] * m[2])
        if (determinant < 0f) sx = -sx
        val r00 = m[0] / sx; val r10 = m[1] / sx; val r20 = m[2] / sx
        val r01 = m[4] / sy; val r11 = m[5] / sy; val r21 = m[6] / sy
        val r02 = m[8] / sz; val r12 = m[9] / sz; val r22 = m[10] / sz
        val trace = r00 + r11 + r22
        val q = FloatArray(4)
        if (trace > 0f) {
            val factor = kotlin.math.sqrt(trace + 1f) * 2f
            q[3] = 0.25f * factor
            q[0] = (r21 - r12) / factor
            q[1] = (r02 - r20) / factor
            q[2] = (r10 - r01) / factor
        } else if (r00 > r11 && r00 > r22) {
            val factor = kotlin.math.sqrt(1f + r00 - r11 - r22) * 2f
            q[3] = (r21 - r12) / factor
            q[0] = 0.25f * factor
            q[1] = (r01 + r10) / factor
            q[2] = (r02 + r20) / factor
        } else if (r11 > r22) {
            val factor = kotlin.math.sqrt(1f + r11 - r00 - r22) * 2f
            q[3] = (r02 - r20) / factor
            q[0] = (r01 + r10) / factor
            q[1] = 0.25f * factor
            q[2] = (r12 + r21) / factor
        } else {
            val factor = kotlin.math.sqrt(1f + r22 - r00 - r11) * 2f
            q[3] = (r10 - r01) / factor
            q[0] = (r02 + r20) / factor
            q[1] = (r12 + r21) / factor
            q[2] = 0.25f * factor
        }
        // Matrix-to-quaternion extraction must return a unit quaternion. The
        // trace branches above produce an unnormalized quaternion for many
        // rotations (for example, a 90-degree Z rotation), which otherwise
        // changes the recovered angle when the adapter normalizes it later.
        val quaternionLength = kotlin.math.sqrt(q.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        require(quaternionLength.isFinite() && quaternionLength > 1e-8f) {
            "glTF node matrix has an invalid rotation"
        }
        for (index in q.indices) q[index] /= quaternionLength
        return Triple(floatArrayOf(m[12], m[13], m[14]), q, floatArrayOf(sx, sy, sz))
    }

    private fun JSONObject.optFloatArray(key: String, expectedSize: Int, default: FloatArray): FloatArray {
        val array = optJSONArray(key) ?: return default
        require(array.length() == expectedSize) { "glTF node has an invalid $key transform" }
        return FloatArray(expectedSize) { index -> array.getDouble(index).toFloat() }
    }
}
