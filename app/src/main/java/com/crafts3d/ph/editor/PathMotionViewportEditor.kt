package com.crafts3d.ph.editor

import android.view.MotionEvent
import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.BezierPathPoint
import com.crafts3d.ph.animation.PathMotionProjectData
import com.crafts3d.ph.engine.Renderer3D
import com.crafts3d.ph.scene.Vector3
import java.util.UUID
import kotlin.math.sqrt

/**
 * Routes viewport gestures to Path Motion while the floating Path Motion panel is in
 * viewport-edit mode. All anchors and handles are edited on the floor plane (Y=0).
 */
internal class PathMotionViewportEditor(
    private val renderer: Renderer3D,
    private val readProject: () -> PathMotionProjectData,
    private val writeProject: (PathMotionProjectData) -> Boolean
) {
    private enum class DragKind { ANCHOR, INCOMING_HANDLE, OUTGOING_HANDLE, DRAW_ENDPOINT }

    private var enabled = false
    private var drawing = false
    private var captured = false
    private var dragKind: DragKind? = null
    private var activePathId: String? = null
    private var activePointIndex = -1

    fun setEnabled(value: Boolean) {
        enabled = value
        captured = false
        dragKind = null
    }

    fun isEnabled(): Boolean = enabled
    fun setActivePathId(id: String?) {
        activePathId = id
    }

    fun onTouch(event: MotionEvent): Boolean {
        if (!enabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (drawing) {
                    val floor = renderer.screenToFloor(event.x, event.y) ?: return false
                    beginDrawSegment(floor) ?: return false
                    captured = true
                    dragKind = DragKind.DRAW_ENDPOINT
                    return true
                }
                val anchor = renderer.pickPathAnchor(event.x, event.y)
                if (anchor != null) {
                    activePathId = anchor.pathId
                    activePointIndex = anchor.pointIndex
                    dragKind = DragKind.ANCHOR
                    captured = true
                    return true
                }
                val handle = renderer.pickPathHandle(event.x, event.y)
                if (handle != null) {
                    activePathId = handle.pathId
                    activePointIndex = handle.pointIndex
                    dragKind = if (handle.incoming) DragKind.INCOMING_HANDLE else DragKind.OUTGOING_HANDLE
                    captured = true
                    return true
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!captured) return false
                val floor = renderer.screenToFloor(event.x, event.y) ?: return true
                updateDraggedPoint(floor)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!captured) return false
                captured = false
                dragKind = null
                return true
            }
        }
        return captured
    }

    fun setDrawing(value: Boolean) {
        drawing = value
        captured = false
        dragKind = null
    }

    private fun beginDrawSegment(start: Vector3): String? {
        val current = readProject()
        val path = current.paths.firstOrNull { it.id == activePathId }
        val nextPath = if (path == null) {
            BezierMotionPath(
                id = UUID.randomUUID().toString(),
                name = "Path " + (current.paths.size + 1).toString().padStart(2, '0'),
                points = listOf(BezierPathPoint(start), BezierPathPoint(start))
            )
        } else {
            path.copy(points = path.points + BezierPathPoint(start))
        }
        if (nextPath.points.size > BezierMotionPath.MAX_PATH_POINTS) return null
        val next = if (path == null) current.copy(paths = current.paths + nextPath)
            else current.copy(paths = current.paths.map { if (it.id == path.id) nextPath else it })
        if (!writeProject(next)) return null
        activePathId = nextPath.id
        activePointIndex = nextPath.points.lastIndex
        return nextPath.id
    }

    private fun updateDraggedPoint(position: Vector3) {
        val pathId = activePathId ?: return
        val data = readProject()
        val path = data.paths.firstOrNull { it.id == pathId } ?: return
        if (activePointIndex !in path.points.indices) return
        val points = path.points.toMutableList()
        val old = points[activePointIndex]
        points[activePointIndex] = when (dragKind) {
            DragKind.ANCHOR, DragKind.DRAW_ENDPOINT -> old.copy(position = position)
            DragKind.INCOMING_HANDLE -> old.copy(incomingHandle = Vector3(
                position.x - old.position.x, position.y - old.position.y, position.z - old.position.z
            ))
            DragKind.OUTGOING_HANDLE -> old.copy(outgoingHandle = Vector3(
                position.x - old.position.x, position.y - old.position.y, position.z - old.position.z
            ))
            null -> return
        }
        val finalPoints = if (dragKind == DragKind.DRAW_ENDPOINT) smoothHandles(points) else points
        val updated = path.copy(points = finalPoints)
        writeProject(data.copy(paths = data.paths.map { if (it.id == pathId) updated else it }))
    }

    /** Give newly drawn floor paths smooth one-third-length Bezier handles. */
    private fun smoothHandles(points: List<BezierPathPoint>): List<BezierPathPoint> =
        points.mapIndexed { index, point ->
            val previous = points.getOrNull(index - 1)?.position
            val next = points.getOrNull(index + 1)?.position
            if (previous == null && next == null) return@mapIndexed point
            val fromPrevious = previous?.let { Vector3(point.position.x - it.x, 0f, point.position.z - it.z) }
            val toNext = next?.let { Vector3(it.x - point.position.x, 0f, it.z - point.position.z) }
            val tangentSource = if (fromPrevious != null && toNext != null) {
                Vector3(toNext.x + fromPrevious.x, 0f, toNext.z + fromPrevious.z)
            } else fromPrevious ?: toNext!!
            val magnitude = sqrt(tangentSource.x * tangentSource.x + tangentSource.z * tangentSource.z)
            if (magnitude < 0.0001f) return@mapIndexed point
            val tangentX = tangentSource.x / magnitude
            val tangentZ = tangentSource.z / magnitude
            val previousLength = fromPrevious?.let { sqrt(it.x * it.x + it.z * it.z) }
            val nextLength = toNext?.let { sqrt(it.x * it.x + it.z * it.z) }
            val handleLength = when {
                previousLength != null && nextLength != null -> minOf(previousLength, nextLength) / 3f
                previousLength != null -> previousLength / 3f
                else -> (nextLength ?: 0f) / 3f
            }
            point.copy(
                incomingHandle = if (previous != null) Vector3(-tangentX * handleLength, 0f, -tangentZ * handleLength) else Vector3(),
                outgoingHandle = if (next != null) Vector3(tangentX * handleLength, 0f, tangentZ * handleLength) else Vector3()
            )
        }
    }
}
