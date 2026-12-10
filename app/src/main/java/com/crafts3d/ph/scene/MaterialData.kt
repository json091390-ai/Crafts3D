package com.crafts3d.ph.scene

import java.util.UUID

/** Texture channels supported by the MTS material asset model. */
enum class MaterialTextureChannel {
    BASE_COLOR,
    METALLIC_ROUGHNESS,
    NORMAL,
    AMBIENT_OCCLUSION,
    HEIGHT,
    EMISSION,
    OPACITY
}

enum class MaterialAlphaMode { OPAQUE, MASK, BLEND }
enum class MaterialMappingMode { UV, GENERATED, TRIPLANAR }

/**
 * Project-owned PBR material. Texture values are project-relative asset paths or
 * persisted content URIs; the renderer resolves them through the project asset store.
 */
data class PbrMaterial(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseColor: Int = 0xFFB8B8B8.toInt(),
    val metallic: Float = 0f,
    val roughness: Float = 0.7f,
    val normalStrength: Float = 1f,
    val ambientOcclusionStrength: Float = 1f,
    val heightScale: Float = 0.05f,
    val emissionColor: Int = 0xFF000000.toInt(),
    val emissionStrength: Float = 0f,
    val opacity: Float = 1f,
    val alphaMode: MaterialAlphaMode = MaterialAlphaMode.OPAQUE,
    val mappingMode: MaterialMappingMode = MaterialMappingMode.UV,
    val uvScaleU: Float = 1f,
    val uvScaleV: Float = 1f,
    val uvOffsetU: Float = 0f,
    val uvOffsetV: Float = 0f,
    val uvRotationDegrees: Float = 0f,
    val textures: Map<MaterialTextureChannel, String> = emptyMap()
) {
    fun isValid(): Boolean =
        id.isNotBlank() && id.length <= 128 &&
            name.isNotBlank() && name.length <= 128 &&
            metallic.isFinite() && metallic in 0f..1f &&
            roughness.isFinite() && roughness in 0.04f..1f &&
            normalStrength.isFinite() && normalStrength in 0f..4f &&
            ambientOcclusionStrength.isFinite() && ambientOcclusionStrength in 0f..1f &&
            heightScale.isFinite() && heightScale in -1f..1f &&
            emissionStrength.isFinite() && emissionStrength in 0f..100f &&
            opacity.isFinite() && opacity in 0f..1f &&
            uvScaleU.isFinite() && uvScaleU in 0.0001f..10000f &&
            uvScaleV.isFinite() && uvScaleV in 0.0001f..10000f &&
            uvOffsetU.isFinite() && uvOffsetU in -10000f..10000f &&
            uvOffsetV.isFinite() && uvOffsetV in -10000f..10000f &&
            uvRotationDegrees.isFinite() && uvRotationDegrees in -36000f..36000f &&
            textures.size <= MaterialTextureChannel.values().size &&
            textures.all { (_, path) -> path.isNotBlank() && path.length <= 4096 }
}
