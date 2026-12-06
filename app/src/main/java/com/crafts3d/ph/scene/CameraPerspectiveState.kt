package com.crafts3d.ph.scene

/**
 * Persisted view state owned by a Camera Object.
 * Angles are degrees; distance is a positive world-space orbit distance.
 */
enum class CameraCompositionMode { FULL_LANDSCAPE, LANDSCAPE, PORTRAIT }

/** Independent framing adjustments for one output composition; offsets never transform scene objects. */
data class CameraCompositionProfile(
    val positionX: Float = 0f,
    val positionY: Float = 0f,
    val zoom: Float = 1f,
    val fieldOfView: Float = 45f
) {
    fun isValid(): Boolean =
        positionX.isFinite() && positionX in -100_000f..100_000f &&
            positionY.isFinite() && positionY in -100_000f..100_000f &&
            zoom.isFinite() && zoom in 0.01f..100f &&
            fieldOfView.isFinite() && fieldOfView in 10f..120f
}

data class CameraPerspectiveState(
    val yaw: Float = 35f,
    val pitch: Float = 24f,
    val distance: Float = 7f,
    val target: Vector3 = Vector3(),
    val fieldOfView: Float = 45f,
    val landscapeProfile: CameraCompositionProfile = CameraCompositionProfile(),
    val portraitProfile: CameraCompositionProfile = CameraCompositionProfile(),
    val selectedComposition: CameraCompositionMode = CameraCompositionMode.FULL_LANDSCAPE
) {
    fun isValid(): Boolean =
        yaw.isFinite() &&
            pitch.isFinite() && pitch in -89f..89f &&
            distance.isFinite() && distance in 0.0001f..1_000_000f &&
            target.x.isFinite() && target.y.isFinite() && target.z.isFinite() &&
            fieldOfView.isFinite() && fieldOfView in 10f..120f &&
            landscapeProfile.isValid() && portraitProfile.isValid()

    companion object {
        const val DEFAULT_CAMERA_ID = "crafts3d-default-camera"
        const val DEFAULT_CAMERA_NAME = "Default Camera"
    }
}
