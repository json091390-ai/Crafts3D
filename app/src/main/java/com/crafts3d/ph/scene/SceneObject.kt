package com.crafts3d.ph.scene

import java.util.UUID

/**
 * A transformable item in the 3D scene.
 * Shapes, imported objects, characters, and cameras share this common scene representation.
 */
enum class SceneObjectType {
    SHAPE,
    OBJECT,
    CHARACTER,
    CAMERA,
    GROUP
}

enum class PrimitiveMesh {
    CUBE,
    SPHERE,
    CYLINDER,
    PLANE,
    CONE
}

data class Vector3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f
)

data class Transform3D(
    val position: Vector3 = Vector3(),
    val rotation: Vector3 = Vector3(),
    val scale: Vector3 = Vector3(1f, 1f, 1f)
)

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
    /** Optional per-object material color; null preserves legacy primitive palette. */
    val materialColor: Int? = null,
    /** True after Smooth: render averaged vertex normals and suppress internal topology edges. */
    val smoothSurface: Boolean = false,
    /** Present only for CAMERA scene objects; stores their independent view/perspective. */
    val cameraPerspective: CameraPerspectiveState? = null,
    /** Optional Scene Tree-only parent override; transform parenting remains parentId. */
    val sceneTreeParentOverride: Boolean = false,
    /** Scene Tree parent ID; may refer to a RigJoint when override is true. */
    val sceneTreeParentId: String? = null,
    /** True when this object follows a Bone as a rigid part without axial mesh stretching. */
    val rigidBoneAttachment: Boolean = false,
    /** Lossless embedded glTF skin, node hierarchy, joint/weight accessors and animation source. */
    val importedRigDataJson: String? = null,
    /** Shared identifier connecting imported meshes to one embedded glTF rig asset. */
    val importedRigAssetId: String? = null,
    /** Original glTF mesh index used to reconnect this object to its source node hierarchy. */
    val importedGltfMeshIndex: Int? = null,
    /** Original glTF primitive index within the source mesh. */
    val importedGltfPrimitiveIndex: Int? = null,
    /** All source glTF nodes that instance this mesh; one mesh may be reused by multiple nodes. */
    val importedGltfNodeIndices: List<Int> = emptyList(),
    /** Expanded per-vertex UV coordinates for imported textured meshes. */
    val meshTexCoords: List<Float>? = null,
    /** Base64-encoded image for the material's glTF base-color texture. */
    val materialTextureBase64: String? = null,
    /** Optional expanded imported vertex normals, three floats per mesh vertex. */
    val meshNormals: List<Float>? = null
)
