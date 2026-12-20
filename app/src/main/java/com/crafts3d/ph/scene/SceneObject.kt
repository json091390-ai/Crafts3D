package com.crafts3d.ph.scene

import java.util.UUID

/**
 * A transformable item in the 3D scene.
 * Shapes, imported objects, characters, and cameras share this common scene representation.
 */
enum class SceneObjectType { SHAPE, OBJECT, CHARACTER, CAMERA, GROUP }
enum class PrimitiveMesh { CUBE, SPHERE, CYLINDER, PLANE, CONE }

data class Vector3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f)

data class Transform3D(
    val position: Vector3 = Vector3(),
    val rotation: Vector3 = Vector3(),
    val scale: Vector3 = Vector3(1f, 1f, 1f)
)

data class VertexSkinWeights(val joints: List<Int>, val weights: List<Float>)

data class SkinningData(
    /** Joint matrices map normalized mesh-local bind positions into normalized mesh-local pose space. */
    val jointMatrices: List<List<Float>>,
    /** One influence record for each expanded triangle-list vertex. */
    val vertexInfluences: List<VertexSkinWeights>,
    /** glTF node index for each joint matrix, used to resolve editable hierarchy poses. */
    val jointNodeIndices: List<Int> = emptyList()
) {
    fun isValid(vertexCount: Int): Boolean {
        if (vertexCount <= 0 || vertexInfluences.size != vertexCount || jointMatrices.isEmpty()) return false
        if (jointMatrices.any { it.size != 16 || it.any { value -> !value.isFinite() } }) return false
        if (jointNodeIndices.isNotEmpty() &&
            (jointNodeIndices.size != jointMatrices.size || jointNodeIndices.any { it < 0 })
        ) return false
        return vertexInfluences.all { influence ->
            influence.joints.size == 4 && influence.weights.size == 4 &&
                influence.joints.all { it in jointMatrices.indices } &&
                influence.weights.all { it.isFinite() && it >= 0f } &&
                influence.weights.sum().let { it.isFinite() && it > 0.000001f }
        }
    }
}

data class SkeletonBoneState(
    val name: String,
    val nodeIndex: Int,
    val parentNodeIndex: Int?,
    val jointIndex: Int?,
    val bindLocalMatrix: List<Float>,
    val poseLocalMatrix: List<Float>,
    val locked: Boolean = false
) {
    fun isValid(): Boolean =
        name.isNotBlank() && nodeIndex >= 0 &&
            (parentNodeIndex == null || parentNodeIndex >= 0 && parentNodeIndex != nodeIndex) &&
            (jointIndex == null || jointIndex >= 0) &&
            bindLocalMatrix.size == 16 && poseLocalMatrix.size == 16 &&
            bindLocalMatrix.all { it.isFinite() } && poseLocalMatrix.all { it.isFinite() }
}

data class SceneObject(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: SceneObjectType,
    val primitive: PrimitiveMesh = PrimitiveMesh.CUBE,
    val transform: Transform3D = Transform3D(),
    val selectable: Boolean = true,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val parentId: String? = null,
    /** Project membership reference; SceneManager fills this for every registered object. */
    val projectId: String? = null,
    /** Optional triangle-list vertex positions in object-local space; null uses the primitive generator. */
    val meshPositions: List<Float>? = null,
    /** Explicit polygon connectivity; null for legacy triangle-only meshes. */
    val meshTopology: MeshTopology? = null,
    /** Optional expanded triangle-list TEXCOORD_0 values (two floats per vertex). */
    val meshUvs: List<Float>? = null,
    /** Optional expanded triangle-list vertex normals (three floats per vertex). */
    val meshNormals: List<Float>? = null,
    /** Optional per-object material color; null preserves legacy primitive palette. */
    val materialColor: Int? = null,
    /** True after Smooth: render averaged vertex normals and suppress internal topology edges. */
    val smoothSurface: Boolean = false,
    /** Present only for CAMERA scene objects; stores their independent view/perspective. */
    val cameraPerspective: CameraPerspectiveState? = null,
    /** Optional imported four-influence skin binding; null for ordinary meshes. */
    val skinningData: SkinningData? = null,
    /** Full imported node hierarchy is stored on the character's rig group. */
    val skeletonBones: List<SkeletonBoneState> = emptyList(),
    /** Import-space normalization matrix shared by the rig and its skinned mesh parts. */
    val skeletonNormalizationMatrix: List<Float>? = null,
    /** Original glTF material name for this imported mesh part. */
    val importedMaterialName: String? = null,
    /** MIME type and Base64 bytes for the imported glTF base-color texture. */
    val baseColorTextureMimeType: String? = null,
    val baseColorTextureBase64: String? = null
)
