package com.crafts3d.ph.animation

/**
 * Immutable snapshot of keyframes copied from one frame.
 * Object IDs and channels are retained so paste targets the same animated objects.
 */
data class AnimationKeyframeClipboard(
    val sourceFrame: Int,
    val entries: List<Entry>
) {
    data class Entry(
        val objectId: String,
        val channel: AnimationChannel,
        val keyframe: AnimationKeyframe
    )

    init {
        require(sourceFrame >= 1) { "Clipboard source frame must be at least 1" }
        require(entries.all { it.objectId.isNotBlank() && it.keyframe.frame == sourceFrame }) {
            "Clipboard entries must belong to the source frame"
        }
    }

    val isEmpty: Boolean get() = entries.isEmpty()
}

/** Copies every object/channel keyframe authored at [frame]. */
fun AnimationClip.copyKeyframesAtFrame(frame: Int): AnimationKeyframeClipboard {
    require(frame in startFrame..endFrame) { "Copy frame must be inside the clip frame range" }
    val entries = tracks.mapNotNull { track ->
        track.keyframes.firstOrNull { it.frame == frame }?.let { key ->
            AnimationKeyframeClipboard.Entry(track.objectId, track.channel, key)
        }
    }
    return AnimationKeyframeClipboard(frame, entries)
}

/**
 * Pastes a copied frame at [targetFrame]. Existing keys at the destination are replaced.
 * Returns the original clip when the clipboard is empty.
 */
fun AnimationClip.pasteKeyframesAtFrame(
    clipboard: AnimationKeyframeClipboard,
    targetFrame: Int
): AnimationClip {
    require(targetFrame in startFrame..endFrame) { "Paste frame must be inside the clip frame range" }
    if (clipboard.isEmpty) return this
    var updated = this
    clipboard.entries.forEach { entry ->
        updated = updated.withKeyframe(
            entry.objectId,
            entry.channel,
            entry.keyframe.copy(frame = targetFrame)
        )
    }
    return updated
}

/**
 * Moves all keyframes at [sourceFrame] to [targetFrame] across every object and channel.
 * Destination collisions are replaced atomically in the returned immutable clip.
 */
fun AnimationClip.moveKeyframesAtFrame(sourceFrame: Int, targetFrame: Int): AnimationClip {
    require(sourceFrame in startFrame..endFrame) { "Move source frame must be inside the clip frame range" }
    require(targetFrame in startFrame..endFrame) { "Move target frame must be inside the clip frame range" }
    if (sourceFrame == targetFrame) return this
    val clipboard = copyKeyframesAtFrame(sourceFrame)
    if (clipboard.isEmpty) return this
    var updated = this
    clipboard.entries.forEach { entry ->
        updated = updated.withoutKeyframe(entry.objectId, entry.channel, sourceFrame)
    }
    clipboard.entries.forEach { entry ->
        updated = updated.withKeyframe(
            entry.objectId,
            entry.channel,
            entry.keyframe.copy(frame = targetFrame)
        )
    }
    return updated
}
