package com.crafts3d.ph.animation

/**
 * Stable animation-track namespace for independent IK, Bone Handle and Pole controls.
 * Uses rig/control IDs rather than display names or a hardcoded skeleton layout.
 */
object RigControlAnimationTrackId {
    private const val PREFIX = "__crafts3d_rig_control__:"

    fun encode(rigId: String, kind: String, controlId: String): String? {
        if (rigId.isBlank() || controlId.isBlank() ||
            kind !in setOf("bone", "ik", "pole") ||
            rigId.contains(':') || controlId.contains(':')) return null
        return "$PREFIX$rigId:$kind:$controlId"
    }

    fun decode(trackId: String): Triple<String, String, String>? {
        if (!trackId.startsWith(PREFIX)) return null
        val parts = trackId.removePrefix(PREFIX).split(':')
        if (parts.size != 3 || parts.any { it.isBlank() } ||
            parts[1] !in setOf("bone", "ik", "pole")) return null
        return Triple(parts[0], parts[1], parts[2])
    }
}
