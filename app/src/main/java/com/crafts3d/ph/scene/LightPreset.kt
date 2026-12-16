package com.crafts3d.ph.scene

/**
 * Ready-to-apply starting points for common editor lighting setups.
 * Applying a preset changes light properties only; identity, transform and
 * enabled state remain under the user's control.
 */
enum class LightPreset(
    val displayName: String,
    val lightType: LightType,
    val properties: LightProperties
) {
    STUDIO_KEY(
        "Studio Key",
        LightType.DIRECTIONAL,
        LightProperties(color = 0xFFFFE2B8.toInt(), intensity = 1.4f)
    ),
    SUNLIGHT(
        "Sunlight",
        LightType.DIRECTIONAL,
        LightProperties(color = 0xFFFFF4D6.toInt(), intensity = 2.8f)
    ),
    SOFT_FILL(
        "Soft Fill",
        LightType.POINT,
        LightProperties(color = 0xFFD8E8FF.toInt(), intensity = 0.8f, range = 18f)
    ),
    WARM_SPOT(
        "Warm Spot",
        LightType.SPOT,
        LightProperties(
            color = 0xFFFFC477.toInt(),
            intensity = 2f,
            range = 16f,
            innerConeDegrees = 18f,
            outerConeDegrees = 32f
        )
    );

    /** Returns null when this preset is incompatible with the selected light type. */
    fun applyTo(light: SceneLight): SceneLight? =
        if (light.type != lightType) null else light.copy(properties = properties)
}
