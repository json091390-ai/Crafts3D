package com.crafts3d.ph.animation

/**
 * Owns the project-level Path Motion payload independently from the renderer.
 * A complete payload is validated before replacing the current state, so a
 * failed project load cannot leave half-restored camera/path assignments.
 */
class PathMotionProjectStore(initial: PathMotionProjectData = PathMotionProjectData()) {
    private var current = copyOf(initial)
    @Volatile private var beforeMutationListener: (() -> Unit)? = null

    fun setBeforeMutationListener(listener: (() -> Unit)?) {
        beforeMutationListener = listener
    }

    @Synchronized
    fun snapshot(): PathMotionProjectData = copyOf(current)

    @Synchronized
    fun canRestore(data: PathMotionProjectData, fpvCameraIds: Set<String>): Boolean =
        data.isValid(fpvCameraIds)

    @Synchronized
    fun restore(
        data: PathMotionProjectData,
        fpvCameraIds: Set<String>,
        recordHistory: Boolean = true
    ): Boolean {
        if (!data.isValid(fpvCameraIds)) return false
        if (current == data) return true
        if (recordHistory) beforeMutationListener?.invoke()
        current = copyOf(data)
        return true
    }

    /** Restores a previously captured history snapshot without recording a new edit. */
    @Synchronized
    fun restoreSnapshot(data: PathMotionProjectData) {
        current = copyOf(data)
    }

    private fun copyOf(data: PathMotionProjectData): PathMotionProjectData =
        PathMotionProjectData(
            paths = data.paths.map { path -> path.copy(points = path.points.toList()) },
            attachments = data.attachments.toList()
        )
}
