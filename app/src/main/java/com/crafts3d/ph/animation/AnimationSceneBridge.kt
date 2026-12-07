package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D

/**
 * Applies sampled animation transforms to a scene through narrow read/write callbacks.
 *
 * The bridge stores each target's pre-playback transform and always composes samples
 * against that baseline, so channels absent from a clip do not drift between frames.
 * It does not own a clock or Android lifecycle; the editor supplies elapsed seconds.
 */
class AnimationSceneBridge(
    private val controller: AnimationController,
    private val readTransform: (String) -> Transform3D?,
    private val writeTransform: (String, Transform3D) -> Boolean
) {
    private val originalTransforms = LinkedHashMap<String, Transform3D>()

    val isPlaying: Boolean
        get() = controller.isPlaying

    val currentFrame: Int
        get() = controller.currentFrame

    /** Updates active clip metadata while retaining frame, playback, and captured scene baseline. */
    fun replaceClipPreservingPlayback(clip: AnimationClip?) {
        controller.replaceClipPreservingPlayback(clip)
    }

    /** Replaces the active clip, restoring any scene state owned by the previous clip first. */
    fun setClip(clip: AnimationClip?) {
        restoreOriginalTransforms()
        originalTransforms.clear()
        controller.setClip(clip)
    }

    /**
     * Replaces clip data while preserving the scene's current authored pose.
     * This is used after a user edits a transform and records a keyframe; restoring
     * the previous playback baseline here would erase that edit.
     */
    fun replaceClipPreservingScene(clip: AnimationClip?, frame: Int = controller.currentFrame) {
        originalTransforms.clear()
        controller.setClip(clip)
        if (clip != null) controller.seek(frame)
    }

    /** Captures target transforms once, then starts deterministic playback. */
    fun play(): Boolean {
        val clip = controller.clip ?: return false
        captureTargets(clip)
        return controller.play()
    }

    fun pause() {
        controller.pause()
    }

    /** Advances playback and applies the resulting frame to the scene. */
    fun advance(deltaSeconds: Double): Int {
        val frame = controller.advance(deltaSeconds)
        applyCurrentFrame()
        return frame
    }

    /** Moves to a frame and immediately applies it, even while playback is paused. */
    fun seek(frame: Int): Int {
        val result = controller.seek(frame)
        if (controller.clip != null) {
            captureTargets(controller.clip!!)
            applyCurrentFrame()
        }
        return result
    }

    /** Stops playback and restores every target to its pre-session transform. */
    fun stop() {
        controller.stop()
        restoreOriginalTransforms()
        originalTransforms.clear()
    }

    /** Applies the controller's current sample without advancing its clock. */
    fun applyCurrentFrame() {
        val clip = controller.clip ?: return
        captureTargets(clip)
        val samples = controller.sample()
        samples.forEach { (objectId, animated) ->
            val original = originalTransforms[objectId] ?: return@forEach
            val composed = original.copy(
                position = animated.position ?: original.position,
                rotation = animated.rotation ?: original.rotation,
                scale = animated.scale ?: original.scale
            )
            writeTransform(objectId, composed)
        }
    }

    private fun captureTargets(clip: AnimationClip) {
        clip.tracks.asSequence()
            .map { it.objectId }
            .distinct()
            .forEach { id ->
                if (id !in originalTransforms) {
                    readTransform(id)?.let { originalTransforms[id] = it }
                }
            }
    }

    private fun restoreOriginalTransforms() {
        originalTransforms.forEach { (id, transform) ->
            writeTransform(id, transform)
        }
    }
}
