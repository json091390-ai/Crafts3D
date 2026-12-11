package com.crafts3d.ph.input

import android.view.MotionEvent
import com.crafts3d.ph.engine.Camera3D
import com.crafts3d.ph.engine.Renderer3D
import com.crafts3d.ph.engine.TransformMode
import com.crafts3d.ph.scene.LightManager
import com.crafts3d.ph.scene.LightType
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.LightTransformResolver
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Routes direct viewport gestures that begin on a light marker or its transform gizmo.
 * Light edits stay in LightManager and are therefore included in normal project saves.
 */
class LightInputController(
    private val camera: Camera3D,
    private val lightManager: LightManager,
    private val renderer: Renderer3D,
    private val scene: SceneManager
) {
    private var transformMode = TransformMode.SELECT
    private var globalAxis = true
    private var active = false
    private var gestureLocked = false
    private var moved = false
    private var lastX = 0f
    private var lastY = 0f
    private var selectedLightId: String? = null
    private var activeAxis: AxisHit? = null
    private var gestureMode = TransformMode.SELECT

    fun setTransformMode(mode: TransformMode) {
        transformMode = mode
    }

    fun setGlobalAxis(enabled: Boolean) {
        globalAxis = enabled
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hitId = renderer.pickLightAtScreen(event.x, event.y) ?: return false
                val light = lightManager.allLights().firstOrNull { it.id == hitId } ?: return false
                scene.beginUndoBatch()
                if (!lightManager.selectLight(hitId)) {
                    scene.endUndoBatch()
                    return false
                }
                scene.clearSelection()

                selectedLightId = hitId
                gestureLocked = light.locked
                lastX = event.x
                lastY = event.y
                moved = false
                active = true
                gestureMode = if (transformMode == TransformMode.SELECT) TransformMode.MOVE else transformMode
                activeAxis = if (gestureLocked) null else renderer.pickLightGizmoAxis(
                    event.x, event.y, hitId,
                    rotationMode = gestureMode == TransformMode.ROTATE,
                    scaleMode = gestureMode == TransformMode.SCALE,
                    globalAxis = globalAxis
                )
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!active) return false
                if (event.pointerCount > 1) {
                    moved = true
                    lastX = event.x
                    lastY = event.y
                    return true
                }
                val dx = event.x - lastX
                val dy = event.y - lastY
                if (abs(dx) > 2f || abs(dy) > 2f) moved = true
                if (moved && !gestureLocked) {
                    if (gestureMode == TransformMode.ROTATE) {
                        val previousHit = activeAxis
                        if (previousHit?.type == GizmoHandleType.ROTATION_RING && previousHit.axis != null) {
                            activeAxis = renderer.pickLightGizmoAxis(
                                event.x, event.y, selectedLightId ?: return true,
                                rotationMode = true, scaleMode = false,
                                globalAxis = globalAxis,
                                preferredRotationAxis = previousHit.axis
                            ) ?: previousHit
                        }
                    }
                    applyTransformDelta(dx, dy)
                }
                lastX = event.x
                lastY = event.y
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (active) {
                    // Hand the gesture to CameraInputController so a pinch that starts
                    // on a light marker/gizmo still zooms and pans the viewport.
                    // CameraInputController initializes its multi-touch baseline from
                    // this POINTER_DOWN event; it then owns the rest of this gesture.
                    scene.endUndoBatch()
                    resetGesture()
                    return false
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (active) {
                    moved = true
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!active) return false
                scene.endUndoBatch()
                resetGesture()
                return true
            }
        }
        return active
    }

    private fun applyTransformDelta(dx: Float, dy: Float) {
        val id = selectedLightId ?: return
        val light = lightManager.allLights().firstOrNull { it.id == id } ?: return
        val hit = activeAxis ?: return
        when (gestureMode) {
            TransformMode.SELECT -> Unit
            TransformMode.MOVE -> {
                val p = light.transform.position
                val next = if (hit.type == GizmoHandleType.AXIS && hit.axis != null) {
                    val amount = (dx * hit.screenUnitX + dy * hit.screenUnitY) * hit.worldUnitsPerPixel
                    val worldDelta = Vector3(
                        hit.worldAxisX * amount,
                        hit.worldAxisY * amount,
                        hit.worldAxisZ * amount
                    )
                    val localDelta = LightTransformResolver.worldVectorToParentSpace(light, worldDelta, scene.allObjects()) ?: return
                    Vector3(p.x + localDelta.x, p.y + localDelta.y, p.z + localDelta.z)
                } else if (hit.type == GizmoHandleType.CENTER) {
                    val state = camera.snapshot()
                    val amount = state.distance.coerceAtLeast(0.1f) * 0.002f
                    val yaw = Math.toRadians(state.yaw.toDouble())
                    val rightX = cos(yaw).toFloat()
                    val rightZ = -sin(yaw).toFloat()
                    val delta = if (globalAxis) {
                        Vector3(dx * amount, -dy * amount, 0f)
                    } else {
                        Vector3(dx * amount * rightX, -dy * amount, dx * amount * rightZ)
                    }
                    val localDelta = LightTransformResolver.worldVectorToParentSpace(light, delta, scene.allObjects()) ?: return
                    Vector3(p.x + localDelta.x, p.y + localDelta.y, p.z + localDelta.z)
                } else return
                lightManager.updateLight(light.copy(transform = light.transform.copy(position = next)))
            }

            TransformMode.ROTATE -> {
                if (hit.type != GizmoHandleType.ROTATION_RING || hit.axis == null) return
                val amount = rotationDragDegrees(dx, dy, hit.screenUnitX, hit.screenUnitY)
                val base = light.transform.rotation
                val next = when (hit.axis) {
                    GizmoAxis.X -> base.copy(x = base.x + amount)
                    GizmoAxis.Y -> base.copy(y = base.y + amount)
                    GizmoAxis.Z -> base.copy(z = base.z + amount)
                }
                lightManager.updateLight(light.copy(transform = light.transform.copy(rotation = next)))
            }

            TransformMode.SCALE -> {
                // Lights have no mesh dimensions: the Scale gizmo edits their useful
                // physical extent (range) instead of changing a meaningless object scale.
                if (light.type == LightType.DIRECTIONAL) return
                val axisDelta = if (hit.type == GizmoHandleType.AXIS)
                    dx * hit.screenUnitX + dy * hit.screenUnitY else dy
                val factor = exp(axisDelta * 0.006f).coerceIn(0.1f, 10f)
                val nextRange = (light.properties.range * factor).coerceIn(0.01f, 10000f)
                lightManager.updateLight(light.copy(properties = light.properties.copy(range = nextRange)))
            }
        }
    }

    private fun resetGesture() {
        active = false
        gestureLocked = false
        moved = false
        selectedLightId = null
        activeAxis = null
        gestureMode = transformMode
    }
}
