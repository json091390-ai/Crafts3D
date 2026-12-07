package com.crafts3d.ph.animation

/**
 * Bounded undo/redo history for immutable Animation State library snapshots.
 * Each snapshot includes State order and active selection as well as all State data.
 */
class AnimationStateUndoHistory(
    initialLibrary: AnimationStateLibrary = AnimationStateLibrary(),
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private val undoStack = ArrayList<AnimationStateLibrary>()
    private val redoStack = ArrayList<AnimationStateLibrary>()

    var currentLibrary: AnimationStateLibrary = initialLibrary
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    init {
        require(maxEntries >= 1) { "History must retain at least one entry" }
    }

    /** Records a committed State-library snapshot; identical snapshots are ignored. */
    fun record(nextLibrary: AnimationStateLibrary): Boolean {
        if (sameSnapshot(nextLibrary, currentLibrary)) return false
        undoStack.add(currentLibrary)
        if (undoStack.size > maxEntries) undoStack.removeAt(0)
        currentLibrary = nextLibrary
        redoStack.clear()
        return true
    }

    fun undo(): AnimationStateLibrary? {
        if (undoStack.isEmpty()) return null
        redoStack.add(currentLibrary)
        currentLibrary = undoStack.removeAt(undoStack.lastIndex)
        return currentLibrary
    }

    fun redo(): AnimationStateLibrary? {
        if (redoStack.isEmpty()) return null
        undoStack.add(currentLibrary)
        if (undoStack.size > maxEntries) undoStack.removeAt(0)
        currentLibrary = redoStack.removeAt(redoStack.lastIndex)
        return currentLibrary
    }

    fun reset(library: AnimationStateLibrary = AnimationStateLibrary()) {
        undoStack.clear()
        redoStack.clear()
        currentLibrary = library
    }

    private fun sameSnapshot(first: AnimationStateLibrary, second: AnimationStateLibrary): Boolean =
        first.activeStateId == second.activeStateId && first.states == second.states

    companion object {
        const val DEFAULT_MAX_ENTRIES = 100
    }
}
