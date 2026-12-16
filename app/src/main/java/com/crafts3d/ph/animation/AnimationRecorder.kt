package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D

/**
 * Records committed object transforms into the active animation State.
 * The editor controls the target State/frame and only calls record after a completed edit.
 */
class AnimationRecorder(private val engine: AnimationEngine) {
    var isRecording: Boolean = false
        private set

    fun setRecording(enabled: Boolean) {
        isRecording = enabled
    }

    fun record(stateId: String, frame: Int, objectId: String, transform: Transform3D): Boolean {
        if (!isRecording) return false
        return engine.putKeyframe(stateId, objectId, frame, transform)
    }
}
