package com.crafts3d.ph.scene

/**
 * Persisted view state owned by a Camera Object.
 * Angles are degrees; distance is a positive world-space orbit distance.
 */
data class CameraPerspectiveState(
    val yaw: Float = 35f,
    val pitch: Float = 24f,
    val distance: Float = 7f,
    val target: Vector3 = Vector3(),
    val fieldOfView: Float = 45f
) {
    fun isValid(): Boolean =
        yaw.isFinite() &&
            pitch.isFinite() && pitch in -89f..89f &&
            distance.isFinite() && distance in 0.0001f..1_000_000f &&
            target.x.isFinite() && target.y.isFinite() && target.z.isFinite() &&
            fieldOfView.isFinite() && fieldOfView in 10f..120f

    companion object {
        const val DEFAULT_CAMERA_ID = "crafts3d-default-camera"
        const val DEFAULT_CAMERA_NAME = "Default Camera"
    }
}
