package com.crafts3d.ph.animation

/** Copies every object/channel keyframe authored at [frame] in one Animation State. */
fun AnimationState.copyKeyframesAtFrame(frame: Int): AnimationKeyframeClipboard {
    require(frame in startFrame..endFrame) { "Copy frame must be inside the State frame range" }
    val entries = tracks.mapNotNull { track ->
        track.keyframes.firstOrNull { it.frame == frame }?.let { key ->
            AnimationKeyframeClipboard.Entry(track.objectId, track.channel, key)
        }
    }
    return AnimationKeyframeClipboard(frame, entries)
}

/** Pastes a copied frame into this State; keys at the destination are replaced. */
fun AnimationState.pasteKeyframesAtFrame(
    clipboard: AnimationKeyframeClipboard,
    targetFrame: Int
): AnimationState {
    require(targetFrame in startFrame..endFrame) { "Paste frame must be inside the State frame range" }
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

/** Moves all keys at [sourceFrame] within this State, replacing destination collisions. */
fun AnimationState.moveKeyframesAtFrame(sourceFrame: Int, targetFrame: Int): AnimationState {
    require(sourceFrame in startFrame..endFrame) { "Move source frame must be inside the State frame range" }
    require(targetFrame in startFrame..endFrame) { "Move target frame must be inside the State frame range" }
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
