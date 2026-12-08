package com.crafts3d.ph.animation

/**
 * Owns the project-level Path Motion payload independently from the renderer.
 * A complete payload is validated before replacing the current state, so a
 * failed project load cannot leave half-restored camera/path assignments.
 */
class PathMotionProjectStore(initial: PathMotionProjectData = PathMotionProjectData()) {
    private var current = copyOf(initial)

    @Synchronized
    fun snapshot(): PathMotionProjectData = copyOf(current)

    @Synchronized
    fun canRestore(data: PathMotionProjectData, fpvCameraIds: Set<String>): Boolean =
        data.isValid(fpvCameraIds)

    @Synchronized
    fun restore(data: PathMotionProjectData, fpvCameraIds: Set<String>): Boolean {
        if (!data.isValid(fpvCameraIds)) return false
        current = copyOf(data)
        return true
    }

    private fun copyOf(data: PathMotionProjectData): PathMotionProjectData =
        PathMotionProjectData(
            paths = data.paths.map { path -> path.copy(points = path.points.toList()) },
            attachments = data.attachments.toList()
        )
}
