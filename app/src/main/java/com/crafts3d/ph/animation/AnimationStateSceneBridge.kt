package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D

/**
 * Applies an ordered Animation State pose to the scene.
 *
 * The bridge deliberately does not own a clock. The editor supplies the selected State
 * and frame, while AnimationStateLibrary resolves Continue Pose / Independent inheritance.
 * Scene transforms are restored to their pre-preview baseline before each sample so seeking
 * or switching States never accumulates transform drift.
 */
class AnimationStateSceneBridge(
    private val readTransform: (String) -> Transform3D?,
    private val writeTransform: (String, Transform3D) -> Boolean
) {
    private val originalTransforms = LinkedHashMap<String, Transform3D>()

    /** Applies one State sample and returns the complete evaluated pose. */
    fun apply(
        library: AnimationStateLibrary,
        stateId: String,
        frame: Double
    ): Map<String, Transform3D> {
        restoreOriginalTransforms()

        val pose = library.evaluate(stateId, frame)
        pose.forEach { (objectId, _) ->
            if (objectId !in originalTransforms) {
                readTransform(objectId)?.let { originalTransforms[objectId] = it }
            }
        }
        pose.forEach { (objectId, transform) ->
            if (objectId in originalTransforms) writeTransform(objectId, transform)
        }
        return pose
    }

    /** Restores every touched object to its pre-State-preview transform. */
    fun restore() {
        restoreOriginalTransforms()
        originalTransforms.clear()
    }

    private fun restoreOriginalTransforms() {
        originalTransforms.forEach { (objectId, transform) ->
            writeTransform(objectId, transform)
        }
    }
}
