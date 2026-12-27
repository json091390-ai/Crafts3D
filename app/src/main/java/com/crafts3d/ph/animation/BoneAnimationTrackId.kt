package com.crafts3d.ph.animation

/**
 * Stable namespace for bone tracks stored alongside the existing animation tracks.
 * Using the rig and joint IDs keeps tracks independent of display names and works
 * for arbitrary imported skeleton topologies.
 */
object BoneAnimationTrackId {
    private const val PREFIX = "__crafts3d_bone__:"

    fun encode(rigId: String, jointId: String): String? {
        if (rigId.isBlank() || jointId.isBlank() ||
            rigId.contains(':') || jointId.contains(':')) return null
        return "$PREFIX$rigId:$jointId"
    }

    fun decode(trackId: String): Pair<String, String>? {
        if (!trackId.startsWith(PREFIX)) return null
        val parts = trackId.removePrefix(PREFIX).split(':')
        if (parts.size != 2 || parts.any { it.isBlank() }) return null
        return parts[0] to parts[1]
    }
}
