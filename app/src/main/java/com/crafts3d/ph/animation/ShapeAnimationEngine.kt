package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import java.util.LinkedHashMap
import kotlin.math.pow

/**
 * Shape-scoped animation engine.
 *
 * Each scene object owns a separate legacy AnimationEngine instance. This preserves
 * the mature interpolation/undo implementation while allowing Cube/State A and
 * Sphere/State A to coexist without sharing state IDs or transform tracks.
 * Timeline time is represented as integer milliseconds internally.
 */
class ShapeAnimationEngine {
    private data class OwnedState(
        val displayName: String,
        var frames: List<AnimationFrameSegment>
    )

    private val enginesByShape = linkedMapOf<String, AnimationEngine>()
    private val statesByShape = linkedMapOf<String, LinkedHashMap<String, OwnedState>>()
    private val pathTracksByShapeState = linkedMapOf<Pair<String, String>, ShapeStatePathMotionTrack>()

    @Synchronized
    fun ensureState(
        shapeId: String,
        stateId: String,
        displayName: String,
        frames: List<AnimationFrameSegment>
    ): Boolean {
        if (shapeId.isBlank() || stateId.isBlank() || displayName.isBlank()) return false
        val candidate = ShapeAnimationStateSnapshot(shapeId, stateId, displayName, frames)
        if (!candidate.isValid()) return false
        val shapeStates = statesByShape.getOrPut(shapeId) { linkedMapOf() }
        val existing = shapeStates[stateId]
        if (existing != null) return existing.frames == frames && existing.displayName == displayName

        val duration = candidate.durationMs
        if (duration > Int.MAX_VALUE) return false
        val engine = enginesByShape.getOrPut(shapeId) { AnimationEngine() }
        if (!engine.ensureState(stateId, AnimationFrameRange(0, duration.toInt()))) return false
        shapeStates[stateId] = OwnedState(displayName, frames.toList())
        return true
    }

    @Synchronized
    fun updateFrameSettings(
        shapeId: String,
        stateId: String,
        frameNumber: Int,
        fps: FrameFpsSettings,
        smoothness: Float
    ): Boolean {
        val owned = statesByShape[shapeId]?.get(stateId) ?: return false
        if (!fps.isValid() || !smoothness.isFinite() || smoothness !in 0f..2f) return false
        val index = owned.frames.indexOfFirst { it.frameNumber == frameNumber }
        if (index < 0) return false
        owned.frames = owned.frames.toMutableList().also { frames ->
            frames[index] = frames[index].copy(fps = fps, smoothness = smoothness)
        }
        return true
    }

    /** Attach or replace Path Motion for exactly one existing Shape State. */
    @Synchronized
    fun setPathMotionTrack(track: ShapeStatePathMotionTrack): Boolean {
        if (!track.isValid() || statesByShape[track.shapeId]?.containsKey(track.stateId) != true) return false
        pathTracksByShapeState[track.shapeId to track.stateId] = track
        return true
    }

    @Synchronized
    fun pathMotionTrack(shapeId: String, stateId: String): ShapeStatePathMotionTrack? =
        pathTracksByShapeState[shapeId to stateId]

    @Synchronized
    fun removePathMotionTrack(shapeId: String, stateId: String): Boolean =
        pathTracksByShapeState.remove(shapeId to stateId) != null

    @Synchronized
    fun removeState(shapeId: String, stateId: String): Boolean {
        val states = statesByShape[shapeId] ?: return false
        if (states.remove(stateId) == null) return false
        pathTracksByShapeState.remove(shapeId to stateId)
        enginesByShape[shapeId]?.removeState(stateId)
        if (states.isEmpty()) {
            statesByShape.remove(shapeId)
            enginesByShape.remove(shapeId)
        }
        return true
    }

    @Synchronized
    fun removeShape(shapeId: String): Boolean {
        val removedStates = statesByShape.remove(shapeId) != null
        val removedEngine = enginesByShape.remove(shapeId) != null
        pathTracksByShapeState.keys.removeAll { it.first == shapeId }
        return removedStates || removedEngine
    }

    @Synchronized
    fun addKeyframe(
        shapeId: String,
        stateId: String,
        timeMs: Long,
        transform: Transform3D
    ): Boolean {
        val owned = statesByShape[shapeId]?.get(stateId) ?: return false
        if (timeMs !in 0L..owned.frames.last().endTimeMs || timeMs > Int.MAX_VALUE) return false
        return enginesByShape[shapeId]?.addKeyframe(stateId, shapeId, timeMs.toInt(), transform) == true
    }

    @Synchronized
    fun putKeyframe(
        shapeId: String,
        stateId: String,
        timeMs: Long,
        transform: Transform3D
    ): Boolean {
        val owned = statesByShape[shapeId]?.get(stateId) ?: return false
        if (timeMs !in 0L..owned.frames.last().endTimeMs || timeMs > Int.MAX_VALUE) return false
        return enginesByShape[shapeId]?.putKeyframe(stateId, shapeId, timeMs.toInt(), transform) == true
    }

    @Synchronized
    fun deleteKeyframe(shapeId: String, stateId: String, timeMs: Long): Transform3D? {
        if (timeMs !in 0L..Int.MAX_VALUE.toLong()) return null
        return enginesByShape[shapeId]?.deleteKeyframe(stateId, shapeId, timeMs.toInt())
    }

    /** Evaluate a Shape's transform at an arbitrary millisecond on its own State timeline. */
    @Synchronized
    fun evaluate(shapeId: String, stateId: String, timeMs: Long): Transform3D? {
        val owned = statesByShape[shapeId]?.get(stateId) ?: return null
        val clamped = timeMs.coerceIn(0L, owned.frames.last().endTimeMs)
        val frame = owned.frames.firstOrNull { clamped < it.endTimeMs } ?: owned.frames.last()
        // Smoothness biases the time curve inside this Frame; 1.0 is neutral.
        // It reshapes interpolation timing without changing Frame or State duration.
        val progress = ((clamped - frame.startTimeMs).toDouble() / frame.durationMs.toDouble())
            .coerceIn(0.0, 1.0)
        val exponent = 2.0.pow((frame.smoothness - 1f).toDouble())
        val shapedProgress = progress.pow(exponent)
        val shapedTime = frame.startTimeMs + (shapedProgress * frame.durationMs).toLong()
        return enginesByShape[shapeId]?.evaluate(stateId, shapeId, shapedTime.toInt())
    }

    @Synchronized
    fun setInterpolation(
        shapeId: String,
        stateId: String,
        timeMs: Long,
        settings: InterpolationSettings
    ): Boolean {
        if (!settings.curve.isValid()) return false
        val state = statesByShape[shapeId]?.get(stateId) ?: return false
        if (timeMs !in 0L..state.frames.last().endTimeMs) return false
        return enginesByShape[shapeId]?.setInterpolation(stateId, shapeId, timeMs.toInt(), settings) == true
    }

    @Synchronized
    fun interpolationSettings(shapeId: String, stateId: String, timeMs: Long): InterpolationSettings? {
        val state = statesByShape[shapeId]?.get(stateId) ?: return null
        if (timeMs !in 0L..state.frames.last().endTimeMs || timeMs > Int.MAX_VALUE) return null
        return enginesByShape[shapeId]?.interpolationSettings(stateId, shapeId, timeMs.toInt())
    }

    @Synchronized
    fun hasExplicitInterpolation(shapeId: String, stateId: String, timeMs: Long): Boolean {
        val state = statesByShape[shapeId]?.get(stateId) ?: return false
        if (timeMs !in 0L..state.frames.last().endTimeMs || timeMs > Int.MAX_VALUE) return false
        return enginesByShape[shapeId]?.hasExplicitInterpolation(stateId, shapeId, timeMs.toInt()) == true
    }

    @Synchronized
    fun stateSnapshot(shapeId: String, stateId: String): ShapeAnimationStateSnapshot? {
        val owned = statesByShape[shapeId]?.get(stateId) ?: return null
        val legacy = enginesByShape[shapeId]?.snapshot(stateId)
        val timed = legacy?.tracks?.firstOrNull { it.objectId == shapeId }?.keyframes.orEmpty()
            .map { TimedTransformKeyframe(it.frame.toLong(), it.transform, it.interpolation) }
        return ShapeAnimationStateSnapshot(shapeId, stateId, owned.displayName, owned.frames.toList(), timed)
    }

    @Synchronized
    fun statesForShape(shapeId: String): List<ShapeAnimationStateSnapshot> =
        statesByShape[shapeId]?.keys?.mapNotNull { stateSnapshot(shapeId, it) }.orEmpty()

    /**
     * Evaluates every Shape's selected State against one shared scene clock.
     * Each Shape keeps its own State ID and duration; shorter tracks hold their
     * final pose while longer tracks continue.
     */
    @Synchronized
    fun evaluateScene(
        clock: GlobalAnimationClockSnapshot,
        activeStateByShape: Map<String, String>
    ): Map<String, Transform3D> {
        val evaluated = linkedMapOf<String, Transform3D>()
        activeStateByShape.forEach { (shapeId, stateId) ->
            val state = stateSnapshot(shapeId, stateId) ?: return@forEach
            val baseTransform = evaluate(shapeId, stateId, clock.timeFor(state))
                ?: return@forEach
            val pathTrack = pathTracksByShapeState[shapeId to stateId]
            val pathSample = pathTrack?.evaluate(state, clock)
            evaluated[shapeId] = if (pathTrack != null && pathSample != null) {
                pathTrack.blendTransform(baseTransform, pathSample)
            } else baseTransform
        }
        return evaluated
    }

    @Synchronized
    fun snapshots(): List<ShapeAnimationStateSnapshot> =
        statesByShape.keys.flatMap(::statesForShape)

    @Synchronized
    fun projectData(
        activeStateByShape: Map<String, String> = emptyMap(),
        globalFps: Int? = 60
    ): ShapeAnimationProjectData {
        val result = ShapeAnimationProjectData(
            snapshots(), activeStateByShape, globalFps,
            pathTracksByShapeState.values.toList()
        )
        require(result.isValid())
        return result
    }

    @Synchronized
    fun canRestore(data: ShapeAnimationProjectData): Boolean = data.isValid()

    /** Restores a complete Shape-owned payload atomically; invalid data leaves live data untouched. */
    @Synchronized
    fun restore(data: ShapeAnimationProjectData): Boolean {
        if (!data.isValid()) return false
        val newEngines = linkedMapOf<String, AnimationEngine>()
        val newStates = linkedMapOf<String, LinkedHashMap<String, OwnedState>>()
        val newPathTracks = linkedMapOf<Pair<String, String>, ShapeStatePathMotionTrack>()
        for (snapshot in data.states) {
            val engine = newEngines.getOrPut(snapshot.shapeId) { AnimationEngine() }
            val stateMap = newStates.getOrPut(snapshot.shapeId) { linkedMapOf() }
            if (!engine.ensureState(
                    snapshot.stateId,
                    AnimationFrameRange(0, snapshot.durationMs.toInt())
                )
            ) return false
            snapshot.keyframes.forEach { keyframe ->
                if (!engine.addKeyframe(snapshot.stateId, snapshot.shapeId, keyframe.timeMs.toInt(), keyframe.transform)) {
                    return false
                }
                if (keyframe.interpolation != InterpolationSettings() &&
                    !engine.setInterpolation(snapshot.stateId, snapshot.shapeId, keyframe.timeMs.toInt(), keyframe.interpolation)
                ) return false
            }
            stateMap[snapshot.stateId] = OwnedState(snapshot.displayName, snapshot.frames.toList())
        }
        data.pathMotionTracks.forEach { track ->
            newPathTracks[track.shapeId to track.stateId] = track
        }
        enginesByShape.clear()
        enginesByShape.putAll(newEngines)
        statesByShape.clear()
        statesByShape.putAll(newStates)
        pathTracksByShapeState.clear()
        pathTracksByShapeState.putAll(newPathTracks)
        return true
    }
}


/**
 * Editor-facing session state for Shape-owned animation.
 *
 * Shape selection changes only the editing context. It never mutates SceneManager,
 * removes scene objects, or clears another Shape's active State. Every Shape keeps
 * its own active State while one shared clock evaluates all active tracks.
 */
class ShapeAnimationSession(
    private val engine: ShapeAnimationEngine = ShapeAnimationEngine()
) {
    private var selectedShapeId: String? = null
    private val activeStateByShape = linkedMapOf<String, String>()

    @Synchronized
    fun selectShape(shapeId: String?): Boolean {
        if (shapeId != null && shapeId.isBlank()) return false
        selectedShapeId = shapeId
        return true
    }

    @Synchronized
    fun selectedShape(): String? = selectedShapeId

    /**
     * Creates the next State for the currently selected Shape.
     * State names are scoped per Shape, so Cube and Sphere may both start at A.
     * Frame segments divide the requested total duration evenly and remain contiguous.
     */
    @Synchronized
    fun createNextState(frameCount: Int, durationMs: Long): ShapeAnimationStateSnapshot? {
        val shapeId = selectedShapeId ?: return null
        if (frameCount !in 1..ShapeAnimationStateSnapshot.MAX_FRAMES_PER_STATE ||
            durationMs < frameCount.toLong() ||
            durationMs > AnimationDuration.MAX_DURATION_MILLIS
        ) return null

        val existingIds = engine.statesForShape(shapeId).map { it.stateId }.toSet()
        var index = 0
        var stateId = stateLabel(index)
        while (stateId in existingIds) {
            index += 1
            stateId = stateLabel(index)
        }

        val segments = (0 until frameCount).map { segmentIndex ->
            val start = durationMs * segmentIndex / frameCount
            val end = durationMs * (segmentIndex + 1) / frameCount
            AnimationFrameSegment(segmentIndex + 1, start, end)
        }
        val displayName = "State $stateId"
        if (!createState(shapeId, stateId, displayName, segments)) return null
        return engine.stateSnapshot(shapeId, stateId)
    }

    private fun stateLabel(index: Int): String {
        var value = index + 1
        val result = StringBuilder()
        while (value > 0) {
            value -= 1
            result.insert(0, ('A'.code + value % 26).toChar())
            value /= 26
        }
        return result.toString()
    }

    @Synchronized
    fun statesForSelectedShape(): List<ShapeAnimationStateSnapshot> {
        val shapeId = selectedShapeId ?: return emptyList()
        return engine.statesForShape(shapeId)
    }

    @Synchronized
    fun activeStateForShape(shapeId: String): String? =
        activeStateByShape[shapeId]

    @Synchronized
    fun createState(
        shapeId: String,
        stateId: String,
        displayName: String,
        frames: List<AnimationFrameSegment>
    ): Boolean {
        if (!engine.ensureState(shapeId, stateId, displayName, frames)) return false
        activeStateByShape[shapeId] = stateId
        return true
    }

    @Synchronized
    fun selectState(shapeId: String, stateId: String): Boolean {
        if (engine.stateSnapshot(shapeId, stateId) == null) return false
        activeStateByShape[shapeId] = stateId
        return true
    }

    @Synchronized
    fun addKeyframe(shapeId: String, stateId: String, timeMs: Long, transform: Transform3D): Boolean =
        engine.addKeyframe(shapeId, stateId, timeMs, transform)

    @Synchronized
    fun setPathMotionTrack(track: ShapeStatePathMotionTrack): Boolean =
        engine.setPathMotionTrack(track)

    @Synchronized
    fun pathMotionTrack(shapeId: String, stateId: String): ShapeStatePathMotionTrack? =
        engine.pathMotionTrack(shapeId, stateId)

    @Synchronized
    fun removePathMotionTrack(shapeId: String, stateId: String): Boolean =
        engine.removePathMotionTrack(shapeId, stateId)

    @Synchronized
    fun setInterpolation(
        shapeId: String,
        stateId: String,
        timeMs: Long,
        settings: InterpolationSettings
    ): Boolean = engine.setInterpolation(shapeId, stateId, timeMs, settings)

    @Synchronized
    fun interpolationSettings(shapeId: String, stateId: String, timeMs: Long): InterpolationSettings? =
        engine.interpolationSettings(shapeId, stateId, timeMs)

    @Synchronized
    fun hasExplicitInterpolation(shapeId: String, stateId: String, timeMs: Long): Boolean =
        engine.hasExplicitInterpolation(shapeId, stateId, timeMs)

    @Synchronized
    fun updateFrameSettings(
        shapeId: String,
        stateId: String,
        frameNumber: Int,
        fps: FrameFpsSettings,
        smoothness: Float
    ): Boolean = engine.updateFrameSettings(shapeId, stateId, frameNumber, fps, smoothness)

    @Synchronized
    fun activeStatesSnapshot(): Map<String, String> = activeStateByShape.toMap()

    @Synchronized
    fun evaluateScene(clock: GlobalAnimationClockSnapshot): Map<String, Transform3D> =
        engine.evaluateScene(clock, activeStateByShape)

    @Synchronized
    fun projectData(globalFps: Int? = 60): ShapeAnimationProjectData =
        engine.projectData(activeStateByShape, globalFps)

    @Synchronized
    fun canRestore(data: ShapeAnimationProjectData): Boolean = engine.canRestore(data)

    @Synchronized
    fun restore(data: ShapeAnimationProjectData): Boolean {
        if (!engine.restore(data)) return false
        activeStateByShape.clear()
        activeStateByShape.putAll(data.activeStateByShape)
        selectedShapeId = selectedShapeId?.takeIf { shapeId ->
            data.states.any { it.shapeId == shapeId }
        }
        return true
    }
}
