package com.crafts3d.ph.input

import android.view.MotionEvent
import android.opengl.Matrix
import com.crafts3d.ph.engine.MeshComponentSelectionState
import com.crafts3d.ph.engine.VertexSelectionRect
import com.crafts3d.ph.engine.ComponentAxis
import com.crafts3d.ph.engine.ComponentGeometryTransform
import com.crafts3d.ph.engine.MeshSelectionMode
import com.crafts3d.ph.engine.PrimitiveMeshFactory
import com.crafts3d.ph.engine.MeshTopologyFactory
import com.crafts3d.ph.engine.QuadFacePicker
import com.crafts3d.ph.engine.Camera3D
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.PrimitiveMesh
import com.crafts3d.ph.engine.TransformMode
import com.crafts3d.ph.scene.Vector3
import com.crafts3d.ph.scene.CameraCompositionMode
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal fun rotationDragDegrees(dx: Float, dy: Float, screenUnitX: Float, screenUnitY: Float): Float =
    -(dx * screenUnitX + dy * screenUnitY) * 0.22f

/** A one-finger drag orbits unless it began on an actual active Gizmo handle. */
internal fun shouldOrbitSingleFingerDrag(mode: TransformMode, gizmoHandleHit: Boolean): Boolean =
    mode == TransformMode.SELECT || !gizmoHandleHit

class CameraInputController(
    private val camera: Camera3D,
    private val scene: SceneManager,
    private val meshSelection: MeshComponentSelectionState,
    private val onPairedScaleDrag: ((Float) -> Unit)? = null,
    private val onObjectTransformCommitted: ((String, Transform3D) -> Unit)? = null,
    private val onVertexBoxSelection: ((String, VertexSelectionRect) -> FloatArray)? = null,
    private val onVertexBoxPreviewChanged: ((VertexSelectionRect?) -> Unit)? = null,
    private val onFaceBoxSelection: ((String, VertexSelectionRect) -> List<FloatArray>)? = null,
    /** Called during each live object-transform frame so dependent rig controls follow immediately. */
    private val onObjectTransformChanged: ((String, Transform3D) -> Unit)? = null
) {
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downEventTime = 0L
    private var vertexBoxActive = false
    private var faceBoxActive = false
    private var lastPinchDistance = 0f
    private var lastMidX = 0f
    private var lastMidY = 0f
    private var hasLastMidpoint = false
    private var pendingPanX = 0f
    private var pendingPanY = 0f
    private var panAxis: PanAxis? = null
    private var moved = false
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var compositionMode = CameraCompositionMode.FULL_LANDSCAPE
    private var frameLeft = 0f
    private var frameTop = 0f
    private var frameWidth = 1f
    private var frameHeight = 1f
    private var transformMode = TransformMode.SELECT
    private var globalAxis = true
    private var activeAxis: AxisHit? = null
    private var objectTransformed = false
    private var gestureObjectId: String? = null
    private var gestureStartTransform: Transform3D? = null
    // Once a multi-touch gesture starts, never reinterpret the remaining finger as orbit.
    private var multiTouchGesture = false
    private var pairedScaleDragAccumulation = 0f
    private var pairedScaleInwardEnabled = false
    private var componentSelectionEnabled = false
    private var panHandEnabled = false
    private var vertexBoxStart: Pair<Float, Float>? = null
    private var vertexBoxObjectId: String? = null
    private var faceBoxStart: Pair<Float, Float>? = null
    private var faceBoxObjectId: String? = null

    fun setTransformMode(mode: TransformMode) { transformMode = mode }

    fun setGlobalAxis(enabled: Boolean) { globalAxis = enabled }

    fun setPairedScaleInwardEnabled(enabled: Boolean) {
        pairedScaleInwardEnabled = enabled
    }

    fun setComponentSelectionEnabled(enabled: Boolean) {
        componentSelectionEnabled = enabled
        if (!enabled) {
            // Closing Edit Mode is an explicit unlock boundary for component selections.
            vertexBoxStart = null
            vertexBoxObjectId = null
            vertexBoxActive = false
            faceBoxStart = null
            faceBoxObjectId = null
            faceBoxActive = false
            meshSelection.clear()
            onVertexBoxPreviewChanged?.invoke(null)
        }
    }

    fun setPanHandEnabled(enabled: Boolean) {
        panHandEnabled = enabled
    }

    fun setViewportSize(width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        updateCompositionFrame()
    }

    fun setCompositionMode(mode: CameraCompositionMode) {
        compositionMode = mode
        updateCompositionFrame()
    }

    private fun updateCompositionFrame() {
        val screenAspect = viewportWidth.toFloat() / viewportHeight.toFloat()
        val aspect = when (compositionMode) {
            CameraCompositionMode.FULL_LANDSCAPE -> screenAspect
            CameraCompositionMode.LANDSCAPE -> 16f / 9f
            CameraCompositionMode.PORTRAIT -> 9f / 16f
        }
        if (screenAspect > aspect) {
            frameHeight = viewportHeight.toFloat()
            frameWidth = (frameHeight * aspect).coerceAtMost(viewportWidth.toFloat())
        } else {
            frameWidth = viewportWidth.toFloat()
            frameHeight = (frameWidth / aspect).coerceAtMost(viewportHeight.toFloat())
        }
        frameLeft = (viewportWidth - frameWidth) * 0.5f
        frameTop = (viewportHeight - frameHeight) * 0.5f
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                downX = event.x
                downY = event.y
                downEventTime = event.eventTime
                vertexBoxActive = false
                faceBoxActive = false
                moved = false
                multiTouchGesture = false
                objectTransformed = false
                pairedScaleDragAccumulation = 0f
                hasLastMidpoint = false
                pendingPanX = 0f
                pendingPanY = 0f
                panAxis = null
                val selectedAtDown = scene.selectedObject()
                gestureObjectId = selectedAtDown?.id
                gestureStartTransform = selectedAtDown?.transform
                val selectedWorld = selectedAtDown?.let { scene.worldTransform(it.id) }
                val selectedComponent = selectedAtDown?.let { item ->
                    // The hit-test pivot must match the visible component Gizmo even in Select mode.
                    meshSelection.snapshot()?.takeIf { it.objectId == item.id }
                }
                val gizmoPositions = if (selectedAtDown != null && selectedComponent != null)
                    componentTransformPositions(selectedAtDown.id, selectedComponent.positions)
                else null
                val pair = meshSelection.facePairSnapshot()
                val pairedFacesLocked = selectedAtDown != null &&
                    pair.stage == com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED &&
                    pair.objectId == selectedAtDown.id
                val cameraGizmoCenter = if (selectedAtDown?.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) {
                    scene.worldMatrix(selectedAtDown.id)?.let { worldMatrix ->
                        val offset = FloatArray(4)
                        Matrix.multiplyMV(offset, 0, worldMatrix, 0, floatArrayOf(0f, 0.52f, 0.66f, 1f), 0)
                        if (abs(offset[3]) > 0.000001f) Vector3(
                            offset[0] / offset[3], offset[1] / offset[3], offset[2] / offset[3]
                        ) else null
                    }
                } else null
                val gizmoCenter = if (pairedFacesLocked && selectedAtDown != null)
                    selectedObjectBoundsWorldCenter(selectedAtDown.id) ?: selectedWorld?.position
                else if (selectedAtDown != null && gizmoPositions != null)
                    componentWorldCenter(selectedAtDown.id, gizmoPositions)
                else cameraGizmoCenter ?: selectedWorld?.position
                activeAxis = if (selectedAtDown != null && selectedWorld != null && gizmoCenter != null &&
                    event.x >= frameLeft && event.x <= frameLeft + frameWidth &&
                    event.y >= frameTop && event.y <= frameTop + frameHeight
                )
                    GizmoAxisPicker.hitTest(
                        camera,
                        gizmoCenter.x,
                        gizmoCenter.y,
                        gizmoCenter.z,
                        event.x - frameLeft, event.y - frameTop, frameWidth.toInt().coerceAtLeast(1), frameHeight.toInt().coerceAtLeast(1),
                        rotationMode = transformMode == TransformMode.ROTATE,
                        scaleMode = transformMode == TransformMode.SCALE,
                        gizmoScaleOverride = maxOf(abs(selectedWorld.scale.x), abs(selectedWorld.scale.y), abs(selectedWorld.scale.z)).coerceAtLeast(0.05f) * 0.62f,
                        objectRotation = selectedWorld.rotation,
                        globalAxis = globalAxis
                    )
                else null
                // A Gizmo drag is one atomic Scene history entry, not one entry per frame.
                if (activeAxis != null && selectedAtDown != null) {
                    scene.beginHistoryTransaction()
                }
                // In Select mode the visible default gizmo is Move. Grabbing one of
                // its axes promotes the interaction to Move without opening Gizmo Control.
                if (activeAxis != null && transformMode == TransformMode.SELECT) {
                    transformMode = TransformMode.MOVE
                }
                // In Vertex Mode, a drag that does not begin on a Gizmo handle
                // belongs to box selection, never to camera orbit.
                vertexBoxStart = if (componentSelectionEnabled &&
                    meshSelection.mode() == MeshSelectionMode.VERTEX && activeAxis == null &&
                    selectedAtDown != null && event.x >= frameLeft && event.x <= frameLeft + frameWidth &&
                    event.y >= frameTop && event.y <= frameTop + frameHeight
                ) event.x to event.y else null
                vertexBoxObjectId = if (vertexBoxStart != null) selectedAtDown?.id else null
                faceBoxStart = if (componentSelectionEnabled &&
                    meshSelection.mode() == MeshSelectionMode.FACE && activeAxis == null &&
                    selectedAtDown != null && event.x >= frameLeft && event.x <= frameLeft + frameWidth &&
                    event.y >= frameTop && event.y <= frameTop + frameHeight
                ) event.x to event.y else null
                faceBoxObjectId = if (faceBoxStart != null) selectedAtDown?.id else null
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                scene.endHistoryTransaction()
                moved = true
                multiTouchGesture = true
                vertexBoxStart = null
                vertexBoxObjectId = null
                faceBoxStart = null
                faceBoxObjectId = null
                faceBoxActive = false
                onVertexBoxPreviewChanged?.invoke(null)
                if (event.pointerCount >= 2) {
                    lastPinchDistance = pointerDistance(event)
                    val midpoint = pointerMidpoint(event)
                    lastMidX = midpoint.first
                    lastMidY = midpoint.second
                    hasLastMidpoint = true
                    pendingPanX = 0f
                    pendingPanY = 0f
                    panAxis = null
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val distance = pointerDistance(event)
                    val midpoint = pointerMidpoint(event)
                    if (lastPinchDistance > 0f && distance > 0f) {
                        camera.zoom((lastPinchDistance - distance) * ZOOM_SENSITIVITY)
                    }
                    if (hasLastMidpoint) {
                        // Two-finger midpoint translation pans horizontally and vertically without orbit.
                        // Pinch zoom remains independent and is calculated from pointer distance above.
                        val panX = midpoint.first - lastMidX
                        val panY = midpoint.second - lastMidY
                        if (abs(panX) > 0.01f) camera.pan(panX, 0f)
                        if (abs(panY) > 0.01f) camera.moveVertical(panY)
                    }
                    lastPinchDistance = distance
                    lastMidX = midpoint.first
                    lastMidY = midpoint.second
                } else if (!multiTouchGesture) {
                    var boxStart = vertexBoxStart
                    val beyondSlop = abs(event.x - downX) > TAP_SLOP || abs(event.y - downY) > TAP_SLOP
                    if (boxStart != null && vertexBoxActive) {
                        if (beyondSlop) {
                            moved = true
                            val rect = VertexSelectionRect.fromDrag(boxStart.first, boxStart.second, event.x, event.y)
                            onVertexBoxPreviewChanged?.invoke(rect)
                        }
                    } else {
                        if (boxStart != null && beyondSlop) {
                            if (event.eventTime - downEventTime >= VERTEX_BOX_LONG_PRESS_MS) {
                                vertexBoxActive = true
                                moved = true
                                val rect = VertexSelectionRect.fromDrag(boxStart.first, boxStart.second, event.x, event.y)
                                onVertexBoxPreviewChanged?.invoke(rect)
                            } else {
                                // A normal one-finger drag remains camera orbit. Hold first to box-select.
                                vertexBoxStart = null
                                vertexBoxObjectId = null
                                boxStart = null
                            }
                        }
                    }
                    var faceStart = faceBoxStart
                    if (faceStart != null && faceBoxActive) {
                        if (beyondSlop) {
                            moved = true
                            onVertexBoxPreviewChanged?.invoke(VertexSelectionRect.fromDrag(faceStart.first, faceStart.second, event.x, event.y))
                        }
                    } else if (faceStart != null && beyondSlop) {
                        if (event.eventTime - downEventTime >= VERTEX_BOX_LONG_PRESS_MS) {
                            faceBoxActive = true
                            moved = true
                            onVertexBoxPreviewChanged?.invoke(VertexSelectionRect.fromDrag(faceStart.first, faceStart.second, event.x, event.y))
                        } else {
                            faceBoxStart = null
                            faceBoxObjectId = null
                            faceStart = null
                        }
                    }
                    if (!vertexBoxActive && !faceBoxActive) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (abs(event.x - downX) > TAP_SLOP || abs(event.y - downY) > TAP_SLOP) moved = true
                    if (moved) {
                        val selected = scene.selectedObject()
                        if (panHandEnabled) {
                            camera.pan(dx, dy)
                        } else if (transformMode == TransformMode.SELECT && activeAxis == null) {
                            // Select mode free-drag always orbits the Internal Perspective
                            // Camera around its current focal point; it never slides the view.
                            camera.orbit(dx, dy)
                        } else if (selected != null && !shouldOrbitSingleFingerDrag(transformMode, activeAxis != null)) {
                            val t = selected.transform
                            val world = scene.worldTransform(selected.id) ?: t
                            val axisHit = activeAxis
                            when (transformMode) {
                                TransformMode.MOVE -> {
                                    val component = meshSelection.snapshot()?.takeIf { it.objectId == selected.id }
                                    if (component != null) {
                                        // Component editing owns the drag; never fall through to object translation.
                                        if (axisHit?.type == GizmoHandleType.AXIS && axisHit.axis != null) {
                                            val amount = (dx * axisHit.screenUnitX + dy * axisHit.screenUnitY) * axisHit.worldUnitsPerPixel
                                            moveSelectedComponent(selected.id, floatArrayOf(
                                                axisHit.worldAxisX * amount,
                                                axisHit.worldAxisY * amount,
                                                axisHit.worldAxisZ * amount
                                            ))
                                            objectTransformed = true
                                        }
                                    } else if (axisHit?.type == GizmoHandleType.AXIS && axisHit.axis != null) {
                                        val amount = (dx * axisHit.screenUnitX + dy * axisHit.screenUnitY) * axisHit.worldUnitsPerPixel
                                        val position = Vector3(
                                            world.position.x + axisHit.worldAxisX * amount,
                                            world.position.y + axisHit.worldAxisY * amount,
                                            world.position.z + axisHit.worldAxisZ * amount
                                        )
                                        scene.updateWorldPosition(selected.id, position)
                                        objectTransformed = true
                                    } else if (axisHit?.type == GizmoHandleType.CENTER) {
                                        val state = camera.snapshot()
                                        val amount = state.distance * 0.002f
                                        val yaw = Math.toRadians(state.yaw.toDouble())
                                        val rightX = kotlin.math.cos(yaw).toFloat()
                                        val rightZ = -kotlin.math.sin(yaw).toFloat()
                                        val delta = if (globalAxis) Vector3(dx * amount, -dy * amount, 0f)
                                            else Vector3(dx * amount * rightX, -dy * amount, dx * amount * rightZ)
                                        scene.updateWorldPosition(selected.id, Vector3(
                                            world.position.x + delta.x, world.position.y + delta.y, world.position.z + delta.z
                                        ))
                                        objectTransformed = true
                                    }
                                }
                                TransformMode.ROTATE -> {
                                    // Rotation is axis-handle-only: a miss or center touch must never
                                    // fall back to free screen-space rotation.
                                    if (axisHit?.type == GizmoHandleType.ROTATION_RING && axisHit.axis != null) {
                                        val component = meshSelection.snapshot()?.takeIf { it.objectId == selected.id }
                                        val amount = rotationDragDegrees(dx, dy, axisHit.screenUnitX, axisHit.screenUnitY)
                                        if (component != null) {
                                            rotateSelectedComponent(selected.id, component.mode, axisHit.axis, amount)
                                        } else {
                                            val rotationBase = if (globalAxis) world.rotation else t.rotation
                                            val rotation = when (axisHit.axis) {
                                                GizmoAxis.X -> rotationBase.copy(x = rotationBase.x + amount)
                                                GizmoAxis.Y -> rotationBase.copy(y = rotationBase.y + amount)
                                                GizmoAxis.Z -> rotationBase.copy(z = rotationBase.z + amount)
                                            }
                                            if (globalAxis) scene.updateWorldRotation(selected.id, rotation)
                                            else scene.updateTransform(selected.id, t.copy(rotation = rotation))
                                        }
                                        objectTransformed = true
                                    }
                                }
                                TransformMode.SCALE -> {
                                    val scaleBase = if (globalAxis) world.scale else t.scale
                                    // Axis handles affect exactly one component. Uniform scaling is
                                    // reserved for an explicit CENTER hit; a missed hit must do nothing.
                                    val axisDrag = if (axisHit?.type == GizmoHandleType.AXIS)
                                        dx * axisHit.screenUnitX + dy * axisHit.screenUnitY
                                    else dy
                                    val pair = meshSelection.facePairSnapshot()
                                    val componentSelection = meshSelection.snapshot()?.takeIf { it.objectId == selected.id }
                                    val usePairedInwardScale = pairedScaleInwardEnabled &&
                                        pair.stage == com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED &&
                                        pair.objectId == selected.id && componentSelection != null &&
                                        axisHit?.type == GizmoHandleType.AXIS
                                    if (usePairedInwardScale) {
                                        val incrementalAxisDrag = dx * (axisHit?.screenUnitX ?: 0f) +
                                            dy * (axisHit?.screenUnitY ?: 0f)
                                        onPairedScaleDrag?.invoke(incrementalAxisDrag)
                                        objectTransformed = true
                                    } else {
                                        val factor = kotlin.math.exp(axisDrag * 0.006f).coerceIn(0.1f, 10f)
                                        val scale = when (axisHit?.type) {
                                            GizmoHandleType.AXIS -> when (axisHit.axis) {
                                                GizmoAxis.X -> scaleBase.copy(x = (scaleBase.x * factor).coerceIn(0.01f, 20f))
                                                GizmoAxis.Y -> {
                                                    val requested = (scaleBase.y * factor).coerceIn(0.01f, 20f)
                                                    if (selected.primitive == com.crafts3d.ph.scene.PrimitiveMesh.SPHERE) {
                                                        val minThickness = maxOf(abs(scaleBase.x), abs(scaleBase.z), 0.01f) * 0.18f
                                                        scaleBase.copy(y = maxOf(requested, minThickness))
                                                    } else scaleBase.copy(y = requested)
                                                }
                                                GizmoAxis.Z -> scaleBase.copy(z = (scaleBase.z * factor).coerceIn(0.01f, 20f))
                                                null -> null
                                            }
                                            GizmoHandleType.CENTER -> Vector3(
                                                (scaleBase.x * factor).coerceIn(0.01f, 20f),
                                                (scaleBase.y * factor).coerceIn(0.01f, 20f),
                                                (scaleBase.z * factor).coerceIn(0.01f, 20f)
                                            )
                                            else -> null
                                        }
                                        if (scale != null) {
                                            val component = meshSelection.snapshot()?.takeIf { it.objectId == selected.id }
                                            if (component != null) {
                                                // Scale always remains a true component transform, including
                                                // a locked opposing-face pair. The pair is supplied as one
                                                // combined selection by componentTransformPositions(), so
                                                // X/Y/Z scale both faces together without invoking inward travel.
                                                val factorX = if (axisHit?.type == GizmoHandleType.AXIS && axisHit.axis == GizmoAxis.X) factor else if (axisHit?.type == GizmoHandleType.CENTER) factor else 1f
                                                val factorY = if (axisHit?.type == GizmoHandleType.AXIS && axisHit.axis == GizmoAxis.Y) factor else if (axisHit?.type == GizmoHandleType.CENTER) factor else 1f
                                                val factorZ = if (axisHit?.type == GizmoHandleType.AXIS && axisHit.axis == GizmoAxis.Z) factor else if (axisHit?.type == GizmoHandleType.CENTER) factor else 1f
                                                scaleSelectedComponent(selected.id, component.mode, factorX, factorY, factorZ)
                                                objectTransformed = true
                                            } else {
                                                if (globalAxis) scene.updateWorldScale(selected.id, scale)
                                                else scene.updateTransform(selected.id, t.copy(scale = scale))
                                                objectTransformed = true
                                            }
                                        }
                                    }
                                }
                                TransformMode.SELECT -> camera.orbit(dx, dy)
                            }
                        } else {
                            camera.orbit(dx, dy)
                        }
                    }
                    if (objectTransformed) {
                        val transformedId = gestureObjectId
                        val liveTransform = transformedId?.let { scene.getObject(it)?.transform }
                        if (transformedId != null && liveTransform != null) {
                            onObjectTransformChanged?.invoke(transformedId, liveTransform)
                        }
                    }
                    lastX = event.x
                    lastY = event.y
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                lastPinchDistance = 0f
                lastMidX = 0f
                lastMidY = 0f
                hasLastMidpoint = false
                pendingPanX = 0f
                pendingPanY = 0f
                panAxis = null
                if (event.pointerCount > 1) {
                    val remaining = if (event.actionIndex == 0) 1 else 0
                    lastX = event.getX(remaining)
                    lastY = event.getY(remaining)
                    downX = lastX
                    downY = lastY
                }
            }
            MotionEvent.ACTION_UP -> {
                val transformedId = gestureObjectId
                val startTransform = gestureStartTransform
                if (objectTransformed && transformedId != null && startTransform != null) {
                    val finalTransform = scene.getObject(transformedId)?.transform
                    if (finalTransform != null && finalTransform != startTransform) {
                        onObjectTransformCommitted?.invoke(transformedId, finalTransform)
                    }
                }
                val faceStart = faceBoxStart
                val faceObjectId = faceBoxObjectId
                val boxStart = vertexBoxStart
                val boxObjectId = vertexBoxObjectId
                if (faceStart != null && faceBoxActive && moved && faceObjectId != null) {
                    val rect = VertexSelectionRect.fromDrag(faceStart.first, faceStart.second, event.x, event.y)
                    if (rect != null) {
                        val selectedFaces = onFaceBoxSelection?.invoke(faceObjectId, rect).orEmpty()
                        if (selectedFaces.isNotEmpty()) meshSelection.selectFaces(faceObjectId, selectedFaces)
                    }
                    onVertexBoxPreviewChanged?.invoke(null)
                } else if (boxStart != null && vertexBoxActive && moved && boxObjectId != null) {
                    val rect = VertexSelectionRect.fromDrag(boxStart.first, boxStart.second, event.x, event.y)
                    if (rect != null) {
                        val selectedVertices = onVertexBoxSelection?.invoke(boxObjectId, rect) ?: FloatArray(0)
                        // An empty box result must not erase an existing sticky Vertex selection.
                        if (selectedVertices.size >= 3 && selectedVertices.size % 3 == 0) {
                            meshSelection.select(boxObjectId, selectedVertices)
                        }
                    }
                    onVertexBoxPreviewChanged?.invoke(null)
                } else if (!moved) {
                    selectAt(event.x, event.y)
                    // Selection may focus the orbit target once; object transforms never re-anchor it.
                    syncOrbitTargetToSelection()
                }
                scene.endHistoryTransaction()
                resetGesture()
            }
            MotionEvent.ACTION_CANCEL -> {
                onVertexBoxPreviewChanged?.invoke(null)
                scene.endHistoryTransaction()
                resetGesture()
            }
        }
        return true
    }

    private fun selectAt(screenX: Float, screenY: Float) {
        if (screenX < frameLeft || screenX > frameLeft + frameWidth ||
            screenY < frameTop || screenY > frameTop + frameHeight
        ) return
        val localX = screenX - frameLeft
        val localY = screenY - frameTop
        val state = camera.snapshot()
        val yaw = Math.toRadians(state.yaw.toDouble())
        val pitch = Math.toRadians(state.pitch.toDouble())
        val horizontal = state.distance * cos(pitch).toFloat()
        val eye = floatArrayOf(
            state.targetX + horizontal * sin(yaw).toFloat(),
            state.targetY + state.distance * sin(pitch).toFloat(),
            state.targetZ + horizontal * cos(yaw).toFloat()
        )
        val forward = normalize(floatArrayOf(state.targetX - eye[0], state.targetY - eye[1], state.targetZ - eye[2]))
        val right = normalize(cross(forward, floatArrayOf(0f, 1f, 0f)))
        val up = normalize(cross(right, forward))
        val aspect = frameWidth / frameHeight
        val tangent = kotlin.math.tan(Math.toRadians(state.fieldOfView * 0.5)).toFloat()
        val nx = (2f * localX / frameWidth - 1f) * aspect * tangent
        val ny = (1f - 2f * localY / frameHeight) * tangent
        val direction = normalize(floatArrayOf(
            forward[0] + right[0] * nx + up[0] * ny,
            forward[1] + right[1] * nx + up[1] * ny,
            forward[2] + right[2] * nx + up[2] * ny
        ))

        var hitId: String? = null
        var nearest = Float.POSITIVE_INFINITY
        scene.allObjects().filter {
            scene.isEffectivelyVisible(it.id) &&
                it.selectable && !it.locked &&
                // The internal Default Camera is intentionally hidden from Scene List
                // and rendering; it must never be a viewport hit-test candidate.
                it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID &&
                // Groups are hierarchy containers, not rendered/selectable geometry.
                it.type != com.crafts3d.ph.scene.SceneObjectType.GROUP
        }.forEach { item ->
            val world = scene.worldTransform(item.id) ?: return@forEach
            val p = world.position
            val s = world.scale
            val localBounds = item.meshPositions?.let { positions ->
                floatArrayOf(
                    positions.indices.filter { it % 3 == 0 }.maxOfOrNull { abs(positions[it]) } ?: 1f,
                    positions.indices.filter { it % 3 == 1 }.maxOfOrNull { abs(positions[it]) } ?: 1f,
                    positions.indices.filter { it % 3 == 2 }.maxOfOrNull { abs(positions[it]) } ?: 1f
                )
            } ?: floatArrayOf(1f, 1f, 1f)
            val distance = intersectAabb(
                eye, direction,
                floatArrayOf(p.x, p.y, p.z),
                floatArrayOf(
                    (abs(s.x) * localBounds[0]).coerceAtLeast(0.05f),
                    (abs(s.y) * localBounds[1]).coerceAtLeast(0.05f),
                    (abs(s.z) * localBounds[2]).coerceAtLeast(0.05f)
                )
            )
            if (distance != null && distance < nearest) {
                nearest = distance
                hitId = item.id
            }
        }
        val selectedHitId = hitId
        val lockedVertexSelection = meshSelection.snapshot()?.takeIf {
            meshSelection.mode() == MeshSelectionMode.VERTEX && it.mode == MeshSelectionMode.VERTEX
        }
        // Vertex selection is sticky: empty taps and taps on another object cannot silently unlock it.
        if (lockedVertexSelection != null && selectedHitId != lockedVertexSelection.objectId) return
        if (selectedHitId == null && meshSelection.mode() == MeshSelectionMode.VERTEX) return
        scene.selectObject(selectedHitId)
        if (selectedHitId == null || !componentSelectionEnabled) {
            // Object Mode selects the whole object; component picking is Face/Vertex/Edge Mode only.
            meshSelection.clear()
        } else {
            selectMeshComponent(selectedHitId, eye, direction)
        }
    }

    /** Ray-pick the actual generated triangle mesh, then resolve the active component mode. */
    private fun selectMeshComponent(objectId: String, worldOrigin: FloatArray, worldDirection: FloatArray) {
        val item = scene.getObject(objectId) ?: run { meshSelection.clear(); return }
        val world = scene.worldMatrix(objectId) ?: run { meshSelection.clear(); return }
        val inverse = FloatArray(16)
        if (!Matrix.invertM(inverse, 0, world, 0)) { meshSelection.clear(); return }
        val localOrigin4 = FloatArray(4)
        val localDirection4 = FloatArray(4)
        Matrix.multiplyMV(localOrigin4, 0, inverse, 0, floatArrayOf(worldOrigin[0], worldOrigin[1], worldOrigin[2], 1f), 0)
        Matrix.multiplyMV(localDirection4, 0, inverse, 0, floatArrayOf(worldDirection[0], worldDirection[1], worldDirection[2], 0f), 0)
        val origin = floatArrayOf(localOrigin4[0], localOrigin4[1], localOrigin4[2])
        val direction = normalize(floatArrayOf(localDirection4[0], localDirection4[1], localDirection4[2]))
        val mesh = item.meshPositions?.let { PrimitiveMeshFactory.createFromPositions(item.primitive, it) }
            ?: PrimitiveMeshFactory.create(item.primitive)
        val vertices = FloatArray(mesh.positions.limit())
        mesh.positions.position(0)
        mesh.positions.get(vertices)
        val triangles = if (item.meshPositions == null && item.primitive == PrimitiveMesh.PLANE) {
            listOf(intArrayOf(0, 1, 2), intArrayOf(2, 1, 3))
        } else {
            (vertices.indices step 9).mapNotNull { start ->
                if (start + 8 < vertices.size) intArrayOf(start / 3, start / 3 + 1, start / 3 + 2) else null
            }
        }
        var nearestDistance = Float.POSITIVE_INFINITY
        var nearestTriangle: FloatArray? = null
        var nearestTriangleOrdinal = -1
        var nearestHit: FloatArray? = null
        triangles.forEachIndexed { triangleOrdinal, triangle ->
            val a = vertex(vertices, triangle[0])
            val b = vertex(vertices, triangle[1])
            val c = vertex(vertices, triangle[2])
            val distance = intersectTriangle(origin, direction, a, b, c) ?: return@forEachIndexed
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearestTriangleOrdinal = triangleOrdinal
                nearestTriangle = floatArrayOf(
                    a[0],a[1],a[2], b[0],b[1],b[2], c[0],c[1],c[2]
                )
                nearestHit = floatArrayOf(
                    origin[0] + direction[0] * distance,
                    origin[1] + direction[1] * distance,
                    origin[2] + direction[2] * distance
                )
            }
        }
        val tri = nearestTriangle
        val hit = nearestHit
        if (tri == null || hit == null) {
            if (meshSelection.mode() != MeshSelectionMode.VERTEX) meshSelection.clear()
            return
        }
        val a = tri.copyOfRange(0, 3)
        val b = tri.copyOfRange(3, 6)
        val c = tri.copyOfRange(6, 9)
        val chosen = when (meshSelection.mode()) {
            MeshSelectionMode.VERTEX -> listOf(a, b, c).minByOrNull { distanceSquared(it, hit) }!!
            MeshSelectionMode.EDGE -> {
                val topology = item.meshTopology ?: if (item.meshPositions == null)
                    MeshTopologyFactory.create(item.primitive) else null
                val edges = topology?.edges?.map { edge ->
                    val start = topology.vertices[edge.a]
                    val end = topology.vertices[edge.b]
                    floatArrayOf(start.x,start.y,start.z) to floatArrayOf(end.x,end.y,end.z)
                } ?: if (item.primitive == PrimitiveMesh.CUBE && item.meshPositions == null) {
                    // Legacy unedited cube fallback; never infer face pairs for edited triangle lists.
                    val faceStart = (nearestTriangleOrdinal / 2) * 6
                    val q0 = vertex(vertices, faceStart)
                    val q1 = vertex(vertices, faceStart + 1)
                    val q2 = vertex(vertices, faceStart + 2)
                    val q3 = vertex(vertices, faceStart + 5)
                    listOf(q0 to q1, q1 to q2, q2 to q3, q3 to q0)
                } else listOf(a to b, b to c, c to a)
                val edge = edges.minByOrNull { distanceToSegmentSquared(hit, it.first, it.second) }!!
                floatArrayOf(*edge.first, *edge.second)
            }
            MeshSelectionMode.FACE -> {
                // Resolve the actual ray hit against the authoritative quad faces.
                // Do not fall back to the render triangle: doing so exposes the
                // internal triangulation diagonal as a false editable face.
                val topology = item.meshTopology ?: if (item.meshPositions == null)
                    MeshTopologyFactory.create(item.primitive) else null
                if (topology == null) {
                    tri
                } else {
                    val polygon = QuadFacePicker.resolve(
                        topology,
                        Vector3(hit[0], hit[1], hit[2])
                    )
                    if (polygon == null) {
                        meshSelection.clear()
                        return
                    }
                    FloatArray(polygon.vertices.size * 3).also { output ->
                        polygon.vertices.forEachIndexed { index, vertexIndex ->
                            val p = topology.vertices[vertexIndex]
                            output[index * 3] = p.x
                            output[index * 3 + 1] = p.y
                            output[index * 3 + 2] = p.z
                        }
                    }
                }
            }
        }
        if (meshSelection.mode() == MeshSelectionMode.VERTEX) {
            meshSelection.toggleVertex(objectId, chosen)
        } else {
            meshSelection.select(objectId, chosen)
        }
        if (meshSelection.mode() == MeshSelectionMode.FACE) {
            meshSelection.recordFaceTap(objectId, chosen)
        }
    }

    /** Use the full selected mesh bounds as the paired-face Gizmo pivot. */
    private fun selectedObjectBoundsWorldCenter(objectId: String): Vector3? {
        val item = scene.getObject(objectId) ?: return null
        val positions = item.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(generated.remaining()).also { generated.get(it) }
        }
        if (positions.size < 3) return null
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (index in positions.indices step 3) {
            if (index + 2 >= positions.size) break
            val x = positions[index]; val y = positions[index + 1]; val z = positions[index + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            minX = minOf(minX, x); minY = minOf(minY, y); minZ = minOf(minZ, z)
            maxX = maxOf(maxX, x); maxY = maxOf(maxY, y); maxZ = maxOf(maxZ, z)
        }
        if (!minX.isFinite() || !minY.isFinite() || !minZ.isFinite() ||
            !maxX.isFinite() || !maxY.isFinite() || !maxZ.isFinite()) return null
        val world = scene.worldMatrix(objectId) ?: return null
        val transformed = FloatArray(4)
        Matrix.multiplyMV(transformed, 0, world, 0, floatArrayOf(
            (minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f, 1f
        ), 0)
        if (abs(transformed[3]) < 0.000001f || transformed.any { !it.isFinite() }) return null
        return Vector3(transformed[0] / transformed[3], transformed[1] / transformed[3], transformed[2] / transformed[3])
    }

    private fun componentWorldCenter(objectId: String, positions: FloatArray): Vector3? {
        if (positions.size < 3) return null
        val count = positions.size / 3
        val local = FloatArray(3)
        for (index in positions.indices step 3) {
            local[0] += positions[index] / count
            local[1] += positions[index + 1] / count
            local[2] += positions[index + 2] / count
        }
        val world = scene.worldMatrix(objectId) ?: return null
        val transformed = FloatArray(4)
        Matrix.multiplyMV(transformed, 0, world, 0, floatArrayOf(local[0], local[1], local[2], 1f), 0)
        if (kotlin.math.abs(transformed[3]) < 0.000001f) return null
        return Vector3(transformed[0] / transformed[3], transformed[1] / transformed[3], transformed[2] / transformed[3])
    }

    /** Move every duplicated triangle-list vertex that belongs to the selected component. */
    private fun moveSelectedComponent(objectId: String, worldDelta: FloatArray) {
        val selection = meshSelection.snapshot()?.takeIf { it.objectId == objectId } ?: return
        val world = scene.worldMatrix(objectId) ?: return
        val inverse = FloatArray(16)
        if (!Matrix.invertM(inverse, 0, world, 0)) return
        val localDelta4 = FloatArray(4)
        Matrix.multiplyMV(localDelta4, 0, inverse, 0, floatArrayOf(worldDelta[0], worldDelta[1], worldDelta[2], 0f), 0)
        val delta = floatArrayOf(localDelta4[0], localDelta4[1], localDelta4[2])
        if (delta.any { !it.isFinite() }) return

        val item = scene.getObject(objectId) ?: return
        val values = item.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(item.primitive)
            val raw = FloatArray(generated.positions.limit())
            generated.positions.position(0)
            generated.positions.get(raw)
            if (item.primitive == PrimitiveMesh.PLANE) {
                val order = intArrayOf(0, 1, 2, 2, 1, 3)
                FloatArray(order.size * 3) { index -> raw[order[index / 3] * 3 + index % 3] }
            } else raw
        }
        val topology = item.meshTopology ?: if (item.meshPositions == null) MeshTopologyFactory.create(item.primitive) else null
        val selectedPositions = componentTransformPositions(objectId, selection.positions)
        val result = ComponentGeometryTransform.translate(values, selectedPositions, delta, topology) ?: return
        commitComponentTransform(objectId, result)
    }

    /** Return both locked quad faces as one transform selection; ordinary selections stay unchanged. */
    private fun componentTransformPositions(objectId: String, fallback: FloatArray): FloatArray {
        val pair = meshSelection.facePairSnapshot()
        if (pair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED ||
            pair.objectId != objectId || pair.firstFace == null || pair.secondFace == null ||
            meshSelection.mode() != MeshSelectionMode.FACE
        ) return fallback
        return pair.firstFace + pair.secondFace
    }

    /** Commit a component transform and refresh both locked face identities atomically. */
    private fun commitComponentTransform(objectId: String, result: com.crafts3d.ph.engine.ComponentGeometryResult) {
        val updated = if (result.meshTopology != null) {
            scene.updateMeshGeometry(objectId, result.meshPositions.toList(), result.meshTopology)
        } else {
            scene.updateMeshPositions(objectId, result.meshPositions.toList())
        }
        if (!updated) return
        val pair = meshSelection.facePairSnapshot()
        if (pair.stage == com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED &&
            pair.objectId == objectId && result.selectionPositions.size == 24
        ) {
            val first = result.selectionPositions.copyOfRange(0, 12)
            val second = result.selectionPositions.copyOfRange(12, 24)
            if (meshSelection.updateLockedFaceGeometry(first, second)) {
                meshSelection.select(objectId, first)
                return
            }
        }
        if (pair.stage == com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED &&
            pair.objectId == objectId && result.selectionPositions.size == 12
        ) {
            if (meshSelection.updateSingleLockedFaceGeometry(result.selectionPositions)) {
                meshSelection.select(objectId, result.selectionPositions)
                return
            }
        }
        meshSelection.select(objectId, result.selectionPositions)
    }

    private fun componentMeshValues(item: com.crafts3d.ph.scene.SceneObject): FloatArray {
        item.meshPositions?.let { return it.toFloatArray() }
        val generated = PrimitiveMeshFactory.create(item.primitive)
        val raw = FloatArray(generated.positions.limit())
        generated.positions.position(0)
        generated.positions.get(raw)
        if (item.primitive == PrimitiveMesh.PLANE) {
            val order = intArrayOf(0, 1, 2, 2, 1, 3)
            return FloatArray(order.size * 3) { index -> raw[order[index / 3] * 3 + index % 3] }
        }
        return raw
    }

    private fun rotateSelectedComponent(objectId: String, mode: MeshSelectionMode, axis: GizmoAxis, degrees: Float) {
        val selection = meshSelection.snapshot()?.takeIf { it.objectId == objectId } ?: return
        val item = scene.getObject(objectId) ?: return
        val componentAxis = when (axis) {
            GizmoAxis.X -> ComponentAxis.X
            GizmoAxis.Y -> ComponentAxis.Y
            GizmoAxis.Z -> ComponentAxis.Z
        }
        val topology = item.meshTopology ?: if (item.meshPositions == null) MeshTopologyFactory.create(item.primitive) else null
        val selectedPositions = componentTransformPositions(objectId, selection.positions)
        val result = ComponentGeometryTransform.rotate(
            componentMeshValues(item), selectedPositions, componentAxis, degrees, topology
        ) ?: return
        commitComponentTransform(objectId, result)
    }

    private fun scaleSelectedComponent(objectId: String, mode: MeshSelectionMode, sx: Float, sy: Float, sz: Float) {
        val selection = meshSelection.snapshot()?.takeIf { it.objectId == objectId } ?: return
        val item = scene.getObject(objectId) ?: return
        val topology = item.meshTopology ?: if (item.meshPositions == null) MeshTopologyFactory.create(item.primitive) else null
        val selectedPositions = componentTransformPositions(objectId, selection.positions)
        val result = ComponentGeometryTransform.scale(
            componentMeshValues(item), selectedPositions, sx, sy, sz, topology
        ) ?: return
        commitComponentTransform(objectId, result)
    }

    private fun vertex(values: FloatArray, index: Int) =
        floatArrayOf(values[index * 3], values[index * 3 + 1], values[index * 3 + 2])

    private fun intersectTriangle(origin: FloatArray, direction: FloatArray, a: FloatArray, b: FloatArray, c: FloatArray): Float? {
        val edge1 = subtract(b, a)
        val edge2 = subtract(c, a)
        val p = cross(direction, edge2)
        val determinant = dot(edge1, p)
        if (abs(determinant) < 0.000001f) return null
        val inverse = 1f / determinant
        val t = subtract(origin, a)
        val u = dot(t, p) * inverse
        if (u < 0f || u > 1f) return null
        val q = cross(t, edge1)
        val v = dot(direction, q) * inverse
        if (v < 0f || u + v > 1f) return null
        val distance = dot(edge2, q) * inverse
        return distance.takeIf { it >= 0f && it.isFinite() }
    }

    private fun subtract(a: FloatArray, b: FloatArray) = floatArrayOf(a[0]-b[0], a[1]-b[1], a[2]-b[2])
    private fun dot(a: FloatArray, b: FloatArray) = a[0]*b[0] + a[1]*b[1] + a[2]*b[2]
    private fun distanceSquared(a: FloatArray, b: FloatArray) = dot(subtract(a,b), subtract(a,b))

    private fun distanceToSegmentSquared(point: FloatArray, start: FloatArray, end: FloatArray): Float {
        val segment = subtract(end, start)
        val lengthSquared = dot(segment, segment).coerceAtLeast(0.000001f)
        val amount = (dot(subtract(point, start), segment) / lengthSquared).coerceIn(0f, 1f)
        val closest = floatArrayOf(start[0]+segment[0]*amount, start[1]+segment[1]*amount, start[2]+segment[2]*amount)
        return distanceSquared(point, closest)
    }

    private fun syncOrbitTargetToSelection() {
        val selected = scene.selectedObject() ?: run {
            // With no selected Shape/Object, the stable orbit center is MainViewport's
            // world origin, not the previous object's stale focal point.
            camera.setOrbitTarget(0f, 0f, 0f)
            return
        }
        // Selecting an added Camera opens its independent FPV; never re-anchor MainViewport.
        if (selected.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) return

        // Use the selected mesh's local bounds center, transformed into world space.
        // This keeps orbit/zoom focused on the visible shape even after asymmetric edits.
        val positions = selected.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(selected.primitive).positions.duplicate()
            FloatArray(generated.remaining()).also { generated.get(it) }
        }
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (index in positions.indices step 3) {
            if (index + 2 >= positions.size) break
            val x = positions[index]
            val y = positions[index + 1]
            val z = positions[index + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            minX = minOf(minX, x)
            minY = minOf(minY, y)
            minZ = minOf(minZ, z)
            maxX = maxOf(maxX, x)
            maxY = maxOf(maxY, y)
            maxZ = maxOf(maxZ, z)
        }

        val localCenter = if (minX.isFinite() && minY.isFinite() && minZ.isFinite() &&
            maxX.isFinite() && maxY.isFinite() && maxZ.isFinite()
        ) floatArrayOf(
            (minX + maxX) * 0.5f,
            (minY + maxY) * 0.5f,
            (minZ + maxZ) * 0.5f,
            1f
        ) else null

        val world = scene.worldMatrix(selected.id)
        val transformed = if (localCenter != null && world != null) {
            FloatArray(4).also { Matrix.multiplyMV(it, 0, world, 0, localCenter, 0) }
        } else null
        val center = if (transformed != null && abs(transformed[3]) > 0.000001f &&
            transformed.all { it.isFinite() }
        ) {
            Vector3(
                transformed[0] / transformed[3],
                transformed[1] / transformed[3],
                transformed[2] / transformed[3]
            )
        } else {
            scene.worldTransform(selected.id)?.position ?: selected.transform.position
        }
        camera.setOrbitTarget(center.x, center.y, center.z)
    }

    private fun intersectAabb(origin: FloatArray, ray: FloatArray, center: FloatArray, half: FloatArray): Float? {
        var near = Float.NEGATIVE_INFINITY
        var far = Float.POSITIVE_INFINITY
        for (axis in 0..2) {
            val min = center[axis] - half[axis]
            val max = center[axis] + half[axis]
            if (abs(ray[axis]) < 0.00001f) {
                if (origin[axis] < min || origin[axis] > max) return null
            } else {
                var t1 = (min - origin[axis]) / ray[axis]
                var t2 = (max - origin[axis]) / ray[axis]
                if (t1 > t2) { val swap = t1; t1 = t2; t2 = swap }
                near = maxOf(near, t1)
                far = minOf(far, t2)
                if (near > far) return null
            }
        }
        val result = if (near >= 0f) near else far
        return result.takeIf { it >= 0f && it.isFinite() }
    }

    private fun normalize(v: FloatArray): FloatArray {
        val length = sqrt(v.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(0.00001f)
        return floatArrayOf(v[0] / length, v[1] / length, v[2] / length)
    }

    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0]
    )

    private fun pointerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        return hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
    }

    private fun pointerMidpoint(event: MotionEvent): Pair<Float, Float> {
        if (event.pointerCount < 2) return 0f to 0f
        return (event.getX(0) + event.getX(1)) * 0.5f to
            (event.getY(0) + event.getY(1)) * 0.5f
    }

    private fun resetGesture() {
        lastPinchDistance = 0f
        lastMidX = 0f
        lastMidY = 0f
        hasLastMidpoint = false
        pendingPanX = 0f
        pendingPanY = 0f
        panAxis = null
        moved = false
        multiTouchGesture = false
        activeAxis = null
        objectTransformed = false
        gestureObjectId = null
        gestureStartTransform = null
        pairedScaleDragAccumulation = 0f
        vertexBoxStart = null
        vertexBoxObjectId = null
        faceBoxStart = null
        faceBoxObjectId = null
        faceBoxActive = false
    }

    private enum class PanAxis { HORIZONTAL, VERTICAL }

    private companion object {
        const val ZOOM_SENSITIVITY = 0.0055f
        const val PAN_AXIS_LOCK_THRESHOLD_PX = 9f
        const val TAP_SLOP = 12f
        const val VERTEX_BOX_LONG_PRESS_MS = 400L
    }
}
