package com.crafts3d.ph.animation

/**
 * Immutable ordered collection of native Animation States.
 *
 * State order is significant: CONTINUE_POSE uses the completed pose of the
 * preceding State. Selection is kept separately from order and survives edits.
 */
class AnimationStateLibrary(
    states: List<AnimationState> = emptyList(),
    activeStateId: String? = states.firstOrNull()?.id
) {
    val states: List<AnimationState> = states.toList()
    val activeStateId: String? = activeStateId
    val activeState: AnimationState?
        get() = states.firstOrNull { it.id == activeStateId }

    init {
        require(this.states.map { it.id }.distinct().size == this.states.size) {
            "Animation State IDs must be unique"
        }
        require(activeStateId == null || this.states.any { it.id == activeStateId }) {
            "Active Animation State ID must reference a State in the library"
        }
    }

    fun select(stateId: String): AnimationStateLibrary {
        require(states.any { it.id == stateId }) { "Animation State does not exist: $stateId" }
        return AnimationStateLibrary(states, stateId)
    }

    /** Clears State selection so the shared transport controls operate on the active Clip. */
    fun clearSelection(): AnimationStateLibrary =
        if (activeStateId == null) this else AnimationStateLibrary(states, null)

    fun add(state: AnimationState, select: Boolean = true): AnimationStateLibrary {
        require(states.none { it.id == state.id }) { "Animation State ID already exists: ${state.id}" }
        return AnimationStateLibrary(
            states + state,
            if (select || activeStateId == null) state.id else activeStateId
        )
    }

    fun update(stateId: String, transform: (AnimationState) -> AnimationState): AnimationStateLibrary {
        val index = states.indexOfFirst { it.id == stateId }
        require(index >= 0) { "Animation State does not exist: $stateId" }
        val updated = transform(states[index])
        require(updated.id == stateId) { "Updating a State cannot change its ID" }
        return AnimationStateLibrary(states.toMutableList().also { it[index] = updated }, activeStateId)
    }

    /** Removes a State and selects the next State at that position, or the previous final State. */
    fun delete(stateId: String): AnimationStateLibrary {
        val index = states.indexOfFirst { it.id == stateId }
        require(index >= 0) { "Animation State does not exist: $stateId" }
        val remaining = states.toMutableList().also { it.removeAt(index) }
        val nextActiveId = when {
            remaining.isEmpty() -> null
            activeStateId != stateId -> activeStateId
            else -> remaining[index.coerceAtMost(remaining.lastIndex)].id
        }
        return AnimationStateLibrary(remaining, nextActiveId)
    }

    /** Moves a State to a new zero-based position without changing its identity or selection. */
    fun move(stateId: String, destinationIndex: Int): AnimationStateLibrary {
        val sourceIndex = states.indexOfFirst { it.id == stateId }
        require(sourceIndex >= 0) { "Animation State does not exist: $stateId" }
        require(destinationIndex in states.indices) { "Destination State index is out of range" }
        if (sourceIndex == destinationIndex) return this
        val reordered = states.toMutableList()
        val moved = reordered.removeAt(sourceIndex)
        reordered.add(destinationIndex, moved)
        return AnimationStateLibrary(reordered, activeStateId)
    }

    /** Evaluate States in order, carrying each completed pose into the next State. */
    fun evaluate(stateId: String, frame: Double): Map<String, com.crafts3d.ph.scene.Transform3D> {
        val targetIndex = states.indexOfFirst { it.id == stateId }
        require(targetIndex >= 0) { "Animation State does not exist: $stateId" }
        var precedingPose: Map<String, com.crafts3d.ph.scene.Transform3D>? = null
        for (index in 0..targetIndex) {
            val state = states[index]
            val sampleFrame = if (index == targetIndex) frame else state.endFrame.toDouble()
            val pose = AnimationStateEvaluator.evaluate(state, sampleFrame, precedingPose)
            if (index == targetIndex) return pose
            precedingPose = pose
        }
        return emptyMap()
    }

    companion object {
        fun from(states: List<AnimationState>, activeStateId: String? = states.firstOrNull()?.id) =
            AnimationStateLibrary(states, activeStateId)
    }
}
