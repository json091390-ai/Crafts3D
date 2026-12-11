package com.crafts3d.ph.editor

import android.view.MotionEvent
import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.BezierPathPoint
import com.crafts3d.ph.animation.PathMotionProjectData
import com.crafts3d.ph.engine.Renderer3D
import com.crafts3d.ph.scene.Vector3
import com.crafts3d.ph.input.AxisHit
import java.util.UUID

/**
 * Routes viewport gestures to Path Motion while the floating Path Motion panel is in
 * viewport-edit mode. All anchors and handles are edited on the floor plane (Y=0).
 */
internal class PathMotionViewportEditor(
    private val renderer: Renderer3D,
    private val readProject: () -> PathMotionProjectData,
    private val writeProject: (PathMotionProjectData) -> Boolean,
    private val selectedOwnerId: () -> String? = { null },
    private val onPreviewStateChanged: (Boolean) -> Unit = {},
    private val onEditGestureStarted: () -> Unit = {},
    private val onEditGestureFinished: () -> Unit = {}
) {
    private enum class DragKind { ANCHOR, INCOMING_HANDLE, OUTGOING_HANDLE, CURVE, DRAW_ENDPOINT, GIZMO_AXIS, PREVIEW_TAP }
    private data class PreviewPlacement(
        val pathId: String,
        val segmentIndex: Int,
        val parameter: Float,
        var worldPosition: Vector3
    )

    private var enabled = false
    private var drawing = false
    private var captured = false
    private var historyBatchOpen = false
    private var dragKind: DragKind? = null
    private var activePathId: String? = null
    private var activePointIndex = -1
    private var curveSegmentIndex = -1
    private var curveParameter = 0.5f
    private var curveDragStartFloor: Vector3? = null
    private var curveBaseOutgoing: Vector3? = null
    private var curveBaseIncoming: Vector3? = null
    private var activeGizmoAxis: AxisHit? = null
    private var activeControl = Renderer3D.PathControlKind.ANCHOR
    private var previewPlacement: PreviewPlacement? = null
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    fun setEnabled(value: Boolean) {
        if (!value) finishEditGesture()
        enabled = value
        captured = false
        dragKind = null
        activeGizmoAxis = null
        if (!value) {
            cancelPreview()
            renderer.setPathGizmoTarget(null)
        }
    }

    fun isEnabled(): Boolean = enabled
    fun setActivePathId(id: String?) {
        if (activePathId != id) cancelPreview()
        activePathId = id
    }

    fun hasPreviewMarker(): Boolean = previewPlacement != null

    fun cancelPreview() {
        if (previewPlacement == null) return
        previewPlacement = null
        renderer.setPathPreviewMarker(null)
        renderer.setPathGizmoTarget(null)
        onPreviewStateChanged(false)
    }

    fun confirmPreview(): Boolean {
        val preview = previewPlacement ?: return false
        val data = readProject()
        val path = data.paths.firstOrNull { it.id == preview.pathId } ?: return false
        val index = preview.segmentIndex
        if (index !in 0 until path.points.lastIndex || path.points.size >= BezierMotionPath.MAX_PATH_POINTS) return false

        val a = path.points[index]
        val b = path.points[index + 1]
        val p0 = a.position
        val p1 = Vector3(p0.x + a.outgoingHandle.x, p0.y + a.outgoingHandle.y, p0.z + a.outgoingHandle.z)
        val p3 = b.position
        val p2 = Vector3(p3.x + b.incomingHandle.x, p3.y + b.incomingHandle.y, p3.z + b.incomingHandle.z)
        val t = preview.parameter.coerceIn(0.001f, 0.999f)
        fun mix(from: Vector3, to: Vector3): Vector3 = Vector3(
            from.x + (to.x - from.x) * t,
            from.y + (to.y - from.y) * t,
            from.z + (to.z - from.z) * t
        )
        val q0 = mix(p0, p1)
        val q1 = mix(p1, p2)
        val q2 = mix(p2, p3)
        val r0 = mix(q0, q1)
        val r1 = mix(q1, q2)
        val splitPoint = mix(r0, r1)
        val movedLocalPosition = renderer.worldPointToPathSpace(path, preview.worldPosition) ?: return false
        val inserted = BezierPathPoint(
            position = movedLocalPosition,
            incomingHandle = Vector3(r0.x - splitPoint.x, r0.y - splitPoint.y, r0.z - splitPoint.z),
            outgoingHandle = Vector3(r1.x - splitPoint.x, r1.y - splitPoint.y, r1.z - splitPoint.z)
        )
        val points = path.points.toMutableList()
        points[index] = a.copy(outgoingHandle = Vector3(q0.x - p0.x, q0.y - p0.y, q0.z - p0.z))
        points[index + 1] = b.copy(incomingHandle = Vector3(q2.x - p3.x, q2.y - p3.y, q2.z - p3.z))
        points.add(index + 1, inserted)
        if (!writeProject(data.copy(paths = data.paths.map { if (it.id == path.id) path.copy(points = points) else it }))) return false

        previewPlacement = null
        renderer.setPathPreviewMarker(null)
        activePathId = path.id
        activePointIndex = index + 1
        activeControl = Renderer3D.PathControlKind.ANCHOR
        renderer.setPathGizmoTarget(path.id, activePointIndex, activeControl)
        onPreviewStateChanged(false)
        return true
    }

    private fun beginEditGesture() {
        if (historyBatchOpen) return
        historyBatchOpen = true
        onEditGestureStarted()
    }

    private fun finishEditGesture() {
        if (!historyBatchOpen) return
        historyBatchOpen = false
        onEditGestureFinished()
    }

    fun onTouch(event: MotionEvent): Boolean {
        if (!enabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                val preview = previewPlacement
                if (preview != null) {
                    val previewAxis = renderer.pickPathGizmoAxisAtPosition(event.x, event.y, preview.worldPosition)
                    if (previewAxis != null) {
                        activeGizmoAxis = previewAxis
                        captured = true
                    beginEditGesture()
                        dragKind = DragKind.GIZMO_AXIS
                    } else {
                        captured = true
                    beginEditGesture()
                        dragKind = DragKind.PREVIEW_TAP
                    }
                    return true
                }
                val gizmoTarget = activePathId?.let { pathId ->
                    val path = readProject().paths.firstOrNull { it.id == pathId }
                    val index = activePointIndex
                    if (path != null && index in path.points.indices) {
                        renderer.pickPathGizmoAxis(event.x, event.y, pathId, index, activeControl)
                    } else null
                }
                if (gizmoTarget != null) {
                    activeGizmoAxis = gizmoTarget
                    captured = true
                    beginEditGesture()
                    dragKind = DragKind.GIZMO_AXIS
                    return true
                }
                if (drawing) {
                    // In Draw mode, tapping an existing anchor previews a Bezier split
                    // on the segment immediately before it. This keeps a formerly-yellow
                    // endpoint editable after a later Draw operation appends more points.
                    val anchorHit = renderer.pickPathAnchor(event.x, event.y)
                    val activePath = readProject().paths.firstOrNull { it.id == activePathId }
                    val anchorSegment = anchorHit
                        ?.takeIf { it.pathId == activePathId && activePath != null }
                        ?.let { hit ->
                            val segment = if (hit.pointIndex > 0) hit.pointIndex - 1 else 0
                            segment.takeIf { segment in 0 until activePath!!.points.lastIndex }
                        }
                    if (anchorHit != null && anchorSegment != null && activePath != null) {
                        val parameter = 0.5f
                        val position = renderer.pathPointAt(activePath, anchorSegment, parameter) ?: return false
                        previewPlacement = PreviewPlacement(activePath.id, anchorSegment, parameter, position)
                        renderer.setPathGizmoTarget(null)
                        renderer.setPathPreviewMarker(position)
                        onPreviewStateChanged(true)
                        captured = true
                    beginEditGesture()
                        dragKind = DragKind.PREVIEW_TAP
                        return true
                    }
                    val curveHit = renderer.pickPathCurve(event.x, event.y)
                    if (curveHit != null) {
                        val path = readProject().paths.firstOrNull { it.id == curveHit.pathId } ?: return false
                        val position = renderer.pathPointAt(path, curveHit.segmentIndex, curveHit.t) ?: return false
                        previewPlacement = PreviewPlacement(curveHit.pathId, curveHit.segmentIndex, curveHit.t, position)
                        renderer.setPathGizmoTarget(null)
                        renderer.setPathPreviewMarker(position)
                        onPreviewStateChanged(true)
                        captured = true
                    beginEditGesture()
                        dragKind = DragKind.PREVIEW_TAP
                        return true
                    }
                    renderer.setPathGizmoTarget(null)
                    val floor = renderer.screenToFloor(event.x, event.y) ?: return false
                    beginEditGesture()
                    if (beginDrawSegment(floor) == null) {
                        finishEditGesture()
                        return false
                    }
                    captured = true
                    beginEditGesture()
                    dragKind = DragKind.DRAW_ENDPOINT
                    return true
                }
                // Handles must win over anchors so nearby control points remain directly selectable.
                val handle = renderer.pickPathHandle(event.x, event.y)
                if (handle != null) {
                    activePathId = handle.pathId
                    activePointIndex = handle.pointIndex
                    activeControl = if (handle.incoming) Renderer3D.PathControlKind.INCOMING_HANDLE else Renderer3D.PathControlKind.OUTGOING_HANDLE
                    renderer.setPathGizmoTarget(handle.pathId, handle.pointIndex, activeControl)
                    dragKind = if (handle.incoming) DragKind.INCOMING_HANDLE else DragKind.OUTGOING_HANDLE
                    captured = true
                    beginEditGesture()
                    return true
                }
                val anchor = renderer.pickPathAnchor(event.x, event.y)
                if (anchor != null) {
                    activePathId = anchor.pathId
                    activePointIndex = anchor.pointIndex
                    activeControl = Renderer3D.PathControlKind.ANCHOR
                    renderer.setPathGizmoTarget(anchor.pathId, anchor.pointIndex, activeControl)
                    dragKind = DragKind.ANCHOR
                    captured = true
                    beginEditGesture()
                    return true
                }
                val curve = renderer.pickPathCurve(event.x, event.y) ?: return false
                val path = readProject().paths.firstOrNull { it.id == curve.pathId } ?: return false
                if (curve.segmentIndex !in 0 until path.points.lastIndex) return false
                val startFloor = renderer.screenToFloor(event.x, event.y) ?: return false
                activePathId = curve.pathId
                curveSegmentIndex = curve.segmentIndex
                curveParameter = curve.t
                curveDragStartFloor = startFloor
                curveBaseOutgoing = path.points[curve.segmentIndex].outgoingHandle
                curveBaseIncoming = path.points[curve.segmentIndex + 1].incomingHandle
                dragKind = DragKind.CURVE
                captured = true
                    beginEditGesture()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!captured) return false
                if (dragKind == DragKind.GIZMO_AXIS) {
                    val axis = activeGizmoAxis ?: return true
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    if (previewPlacement != null) updatePreviewGizmoDraggedPoint(axis, dx, dy)
                    else updateGizmoDraggedPoint(axis, dx, dy)
                    lastTouchX = event.x
                    lastTouchY = event.y
                    return true
                }
                if (dragKind == DragKind.PREVIEW_TAP) return true
                val floor = renderer.screenToFloor(event.x, event.y) ?: return true
                if (dragKind == DragKind.CURVE) updateDraggedCurve(floor) else updateDraggedPoint(floor)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!captured) return false
                finishEditGesture()
                captured = false
                dragKind = null
                activeGizmoAxis = null
                curveDragStartFloor = null
                curveBaseOutgoing = null
                curveBaseIncoming = null
                curveSegmentIndex = -1
                return true
            }
        }
        return captured
    }

    fun setDrawing(value: Boolean) {
        if (!value) cancelPreview()
        drawing = value
        captured = false
        dragKind = null
        activeGizmoAxis = null
        if (value) renderer.setPathGizmoTarget(null)
    }

    private fun updatePreviewGizmoDraggedPoint(axis: AxisHit, dx: Float, dy: Float) {
        val preview = previewPlacement ?: return
        val amount = (dx * axis.screenUnitX + dy * axis.screenUnitY) * axis.worldUnitsPerPixel
        val moved = Vector3(
            preview.worldPosition.x + axis.worldAxisX * amount,
            preview.worldPosition.y + axis.worldAxisY * amount,
            preview.worldPosition.z + axis.worldAxisZ * amount
        )
        if (!moved.x.isFinite() || !moved.y.isFinite() || !moved.z.isFinite()) return
        preview.worldPosition = moved
        renderer.setPathPreviewMarker(moved)
    }

    private fun updateGizmoDraggedPoint(axis: AxisHit, dx: Float, dy: Float) {
        val pathId = activePathId ?: return
        val data = readProject()
        val path = data.paths.firstOrNull { it.id == pathId } ?: return
        if (activePointIndex !in path.points.indices) return
        val worldPosition = renderer.pathControlPointToWorld(path, activePointIndex, activeControl) ?: return
        val amount = (dx * axis.screenUnitX + dy * axis.screenUnitY) * axis.worldUnitsPerPixel
        val movedWorld = Vector3(
            worldPosition.x + axis.worldAxisX * amount,
            worldPosition.y + axis.worldAxisY * amount,
            worldPosition.z + axis.worldAxisZ * amount
        )
        val localPosition = renderer.worldPointToPathSpace(path, movedWorld) ?: return
        val points = path.points.toMutableList()
        val selectedPoint = points[activePointIndex]
        points[activePointIndex] = when (activeControl) {
            Renderer3D.PathControlKind.ANCHOR -> selectedPoint.copy(position = localPosition)
            Renderer3D.PathControlKind.INCOMING_HANDLE -> selectedPoint.copy(incomingHandle = Vector3(
                localPosition.x - selectedPoint.position.x, localPosition.y - selectedPoint.position.y, localPosition.z - selectedPoint.position.z
            ))
            Renderer3D.PathControlKind.OUTGOING_HANDLE -> selectedPoint.copy(outgoingHandle = Vector3(
                localPosition.x - selectedPoint.position.x, localPosition.y - selectedPoint.position.y, localPosition.z - selectedPoint.position.z
            ))
        }
        writeProject(data.copy(paths = data.paths.map { if (it.id == pathId) path.copy(points = points) else it }))
    }

    private fun beginDrawSegment(start: Vector3): String? {
        val current = readProject()
        val path = current.paths.firstOrNull { it.id == activePathId }
        val parentId = path?.parentObjectId ?: selectedOwnerId()
        val template = path ?: BezierMotionPath(
            id = UUID.randomUUID().toString(),
            name = "Path " + (current.paths.size + 1).toString().padStart(2, '0'),
            points = listOf(BezierPathPoint(Vector3()), BezierPathPoint(Vector3())),
            parentObjectId = parentId
        )
        val localStart = renderer.worldPointToPathSpace(template, start) ?: return null
        val nextPath = if (path == null) {
            template.copy(points = listOf(BezierPathPoint(localStart), BezierPathPoint(localStart)))
        } else {
            path.copy(points = path.points + BezierPathPoint(localStart))
        }
        if (nextPath.points.size > BezierMotionPath.MAX_PATH_POINTS) return null
        val next = if (path == null) current.copy(paths = current.paths + nextPath)
            else current.copy(paths = current.paths.map { if (it.id == path.id) nextPath else it })
        if (!writeProject(next)) return null
        activePathId = nextPath.id
        activePointIndex = nextPath.points.lastIndex
        return nextPath.id
    }

    /** Dragging anywhere on the curve translates both control points while keeping anchors fixed. */
    private fun updateDraggedCurve(position: Vector3) {
        val pathId = activePathId ?: return
        val start = curveDragStartFloor ?: return
        val baseOutgoing = curveBaseOutgoing ?: return
        val baseIncoming = curveBaseIncoming ?: return
        val data = readProject()
        val path = data.paths.firstOrNull { it.id == pathId } ?: return
        val index = curveSegmentIndex
        if (index !in 0 until path.points.lastIndex) return
        val deltaX = position.x - start.x
        val deltaY = position.y - start.y
        val deltaZ = position.z - start.z
        // A cubic Bezier's two inner control points contribute 3*t*(1-t) to the
        // curve point at the selected parameter. Compensate so the curve follows
        // the user's finger instead of moving only a fraction of the drag.
        val influence = (3f * curveParameter * (1f - curveParameter)).coerceAtLeast(0.2f)
        val scale = (1f / influence).coerceAtMost(4f)
        val offset = renderer.worldVectorToPathSpace(path, Vector3(deltaX * scale, deltaY * scale, deltaZ * scale)) ?: return
        val points = path.points.toMutableList()
        points[index] = points[index].copy(
            outgoingHandle = Vector3(baseOutgoing.x + offset.x, baseOutgoing.y + offset.y, baseOutgoing.z + offset.z)
        )
        points[index + 1] = points[index + 1].copy(
            incomingHandle = Vector3(baseIncoming.x + offset.x, baseIncoming.y + offset.y, baseIncoming.z + offset.z)
        )
        writeProject(data.copy(paths = data.paths.map { if (it.id == pathId) path.copy(points = points) else it }))
    }

    private fun updateDraggedPoint(position: Vector3) {
        val pathId = activePathId ?: return
        val data = readProject()
        val path = data.paths.firstOrNull { it.id == pathId } ?: return
        if (activePointIndex !in path.points.indices) return
        val localPosition = renderer.worldPointToPathSpace(path, position) ?: return
        val points = path.points.toMutableList()
        val old = points[activePointIndex]
        points[activePointIndex] = when (dragKind) {
            DragKind.ANCHOR, DragKind.DRAW_ENDPOINT -> old.copy(position = localPosition)
            DragKind.INCOMING_HANDLE -> old.copy(incomingHandle = Vector3(
                localPosition.x - old.position.x, localPosition.y - old.position.y, localPosition.z - old.position.z
            ))
            DragKind.OUTGOING_HANDLE -> old.copy(outgoingHandle = Vector3(
                localPosition.x - old.position.x, localPosition.y - old.position.y, localPosition.z - old.position.z
            ))
            DragKind.CURVE, DragKind.GIZMO_AXIS, DragKind.PREVIEW_TAP -> old
            null -> return
        }
        // Draw creates straight segments only. Bezier handles are introduced exclusively
        // by the explicit Add Bezier confirmation flow.
        val updated = path.copy(points = points)
        writeProject(data.copy(paths = data.paths.map { if (it.id == pathId) updated else it }))
    }

}
