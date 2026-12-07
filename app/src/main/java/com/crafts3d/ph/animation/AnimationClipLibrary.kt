package com.crafts3d.ph.animation

/**
 * Immutable editor-side collection of animation clips.
 *
 * The playback controller remains responsible for one active clip; this library
 * owns the complete authored collection and the stable selection between edits.
 */
class AnimationClipLibrary(
    clips: List<AnimationClip> = emptyList(),
    activeClipId: String? = clips.firstOrNull()?.id
) {
    val clips: List<AnimationClip> = clips.toList()
    val activeClipId: String? = activeClipId
    val activeClip: AnimationClip?
        get() = clips.firstOrNull { it.id == activeClipId }

    init {
        require(this.clips.map { it.id }.distinct().size == this.clips.size) {
            "Animation clip IDs must be unique"
        }
        require(
            if (this.clips.isEmpty()) activeClipId == null
            else this.clips.any { it.id == activeClipId }
        ) {
            "Active animation clip ID must reference a clip in the library"
        }
    }

    fun select(clipId: String): AnimationClipLibrary {
        require(clips.any { it.id == clipId }) { "Animation clip does not exist: $clipId" }
        return AnimationClipLibrary(clips, clipId)
    }

    fun add(clip: AnimationClip, select: Boolean = true): AnimationClipLibrary {
        require(clips.none { it.id == clip.id }) {
            "Animation clip ID already exists: ${clip.id}"
        }
        return AnimationClipLibrary(
            clips = clips + clip,
            activeClipId = if (select || activeClipId == null) clip.id else activeClipId
        )
    }

    fun rename(clipId: String, newName: String): AnimationClipLibrary =
        update(clipId) { it.copy(name = newName) }

    /** Replaces one clip while preserving its position and every other clip. */
    fun update(clipId: String, transform: (AnimationClip) -> AnimationClip): AnimationClipLibrary {
        val index = clips.indexOfFirst { it.id == clipId }
        require(index >= 0) { "Animation clip does not exist: $clipId" }
        val updated = transform(clips[index])
        require(updated.id == clipId) { "Updating a clip cannot change its ID" }
        return AnimationClipLibrary(clips.toMutableList().also { it[index] = updated }, activeClipId)
    }

    /**
     * Deletes a clip and selects the clip now occupying its index, or the previous
     * final clip. Deleting the final clip leaves an empty library with no selection.
     */
    fun delete(clipId: String): AnimationClipLibrary {
        val index = clips.indexOfFirst { it.id == clipId }
        require(index >= 0) { "Animation clip does not exist: $clipId" }
        val remaining = clips.toMutableList().also { it.removeAt(index) }
        val nextActiveId = when {
            remaining.isEmpty() -> null
            activeClipId != clipId -> activeClipId
            else -> remaining[index.coerceAtMost(remaining.lastIndex)].id
        }
        return AnimationClipLibrary(remaining, nextActiveId)
    }

    companion object {
        fun from(
            clips: List<AnimationClip>,
            activeClipId: String? = clips.firstOrNull()?.id
        ): AnimationClipLibrary = AnimationClipLibrary(clips, activeClipId)
    }
}
