package com.crafts3d.ph.animation

/**
 * Bounded undo/redo history for immutable animation clip snapshots.
 *
 * The editor records a new snapshot only after a user-authored animation edit
 * has been committed. Playback ticks and frame scrubbing must not be recorded.
 * A nullable snapshot is supported so clip creation/deletion can be undone too.
 */
class AnimationUndoHistory(
    initialClip: AnimationClip? = null,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private val undoStack = ArrayList<AnimationClip?>()
    private val redoStack = ArrayList<AnimationClip?>()

    var currentClip: AnimationClip? = initialClip
        private set

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val undoCount: Int
        get() = undoStack.size

    val redoCount: Int
        get() = redoStack.size

    init {
        require(maxEntries >= 1) { "History must retain at least one entry" }
    }

    /**
     * Records a committed clip snapshot. Identical snapshots are ignored.
     * A new edit after undo clears the redo branch.
     */
    fun record(nextClip: AnimationClip?): Boolean {
        if (nextClip == currentClip) return false

        undoStack.add(currentClip)
        if (undoStack.size > maxEntries) undoStack.removeAt(0)
        currentClip = nextClip
        redoStack.clear()
        return true
    }

    /** Restores the previous snapshot, or returns null when no undo is available. */
    fun undo(): AnimationClip? {
        if (undoStack.isEmpty()) return null
        redoStack.add(currentClip)
        currentClip = undoStack.removeAt(undoStack.lastIndex)
        return currentClip
    }

    /** Reapplies the next snapshot, or returns null when no redo is available. */
    fun redo(): AnimationClip? {
        if (redoStack.isEmpty()) return null
        undoStack.add(currentClip)
        if (undoStack.size > maxEntries) undoStack.removeAt(0)
        currentClip = redoStack.removeAt(redoStack.lastIndex)
        return currentClip
    }

    /** Starts a new editing session without carrying history across clips/projects. */
    fun reset(clip: AnimationClip? = null) {
        undoStack.clear()
        redoStack.clear()
        currentClip = clip
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 100
    }
}
