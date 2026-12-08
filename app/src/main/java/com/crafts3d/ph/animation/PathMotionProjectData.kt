package com.crafts3d.ph.animation

/**
 * Project-level Path Motion state. Attachments are keyed by camera ID so every
 * scene FPV camera retains independent path and playback settings.
 */
data class PathMotionProjectData(
    val paths: List<BezierMotionPath> = emptyList(),
    val attachments: List<PathMotionAttachment> = emptyList()
) {
    fun isValid(fpvCameraIds: Set<String>): Boolean {
        if (paths.size > MAX_PATHS || attachments.size > MAX_ATTACHMENTS) return false
        if (paths.any { !it.isValid() } || paths.map { it.id }.distinct().size != paths.size) return false
        val pathIds = paths.map { it.id }.toSet()
        if (attachments.any { !it.isValid() || it.cameraId !in fpvCameraIds || it.pathId !in pathIds }) return false
        if (attachments.map { it.cameraId }.distinct().size != attachments.size) return false
        return true
    }

    companion object {
        const val MAX_PATHS = 128
        const val MAX_ATTACHMENTS = 128
    }
}
