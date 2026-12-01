package com.crafts3d.ph.input

import android.view.MotionEvent
import com.crafts3d.ph.engine.Camera3D
import kotlin.math.hypot

class CameraInputController(private val camera: Camera3D) {
    private var lastX = 0f
    private var lastY = 0f
    private var lastPinchDistance = 0f

    fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    lastPinchDistance = pointerDistance(event)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val distance = pointerDistance(event)
                    if (lastPinchDistance > 0f && distance > 0f) {
                        // Pinch changes camera distance only; keep the focal target fixed.
                        // Do not convert pinch-midpoint movement into pan.
                        camera.zoom((lastPinchDistance - distance) * ZOOM_SENSITIVITY)
                    }
                    lastPinchDistance = distance
                } else {
                    camera.orbit(event.x - lastX, event.y - lastY)
                    lastX = event.x
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                lastPinchDistance = 0f
                if (event.pointerCount > 1) {
                    val remaining = if (event.actionIndex == 0) 1 else 0
                    lastX = event.getX(remaining)
                    lastY = event.getY(remaining)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> lastPinchDistance = 0f
        }
        return true
    }

    private fun pointerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        return hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
    }

    private companion object {
        const val ZOOM_SENSITIVITY = 0.012f
    }
}
