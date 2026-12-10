package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs

/** Inclusive frame range owned by one Animation System State. */
data class AnimationFrameRange(
    val start: Int = 0,
    val end: Int = 0
) {
    init {
        require(start >= 0) { "Start frame must be non-negative" }
        require(end >= start) { "End frame must not precede start frame" }
    }

    fun clamp(frame: Int): Int = frame.coerceIn(start, end)
}

/** A captured transform for one scene object at one timeline frame. */
enum class InterpolationMode { LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, CUSTOM }

data class InterpolationCurve(
    val x1: Float = 0.25f,
    val y1: Float = 0.10f,
    val x2: Float = 0.25f,
    val y2: Float = 1.0f
) {
    fun isValid(): Boolean = listOf(x1, y1, x2, y2).all { it.isFinite() && it in 0f..1f }
}

data class InterpolationSettings(
    val mode: InterpolationMode = InterpolationMode.LINEAR,
    val curve: InterpolationCurve = InterpolationCurve()
)

data class TransformKeyframe(
    val frame: Int,
    val transform: Transform3D,
    /** Easing applied from this keyframe to the next keyframe in the same track. */
    val interpolation: InterpolationSettings = InterpolationSettings()
)

/** Transform animation track for a single stable SceneObject ID. */
data class TransformAnimationTrack(
    val objectId: String,
    val keyframes: List<TransformKeyframe>
)

/** Immutable snapshot of one independently editable Animation System State. */
data class AnimationStateSnapshot(
    val stateId: String,
    val frameRange: AnimationFrameRange,
    val tracks: List<TransformAnimationTrack>
)

/** Animation data embedded in a saved Crafts3D project. */
data class AnimationProjectData(
    val states: List<AnimationStateSnapshot> = emptyList(),
    val activeStateId: String? = null,
    val activeFrame: Int? = null
)

/**
 * In-memory animation data model.
 *
 * Each State has independent frame bounds and transform tracks. Tracks are keyed by
 * SceneObject ID, so object renames do not break animation ownership. This class is
 * deliberately independent of Android Views and the renderer; the editor can safely
 * capture/evaluate transforms and apply evaluated values through SceneManager.
 */
class AnimationEngine {
    private data class MutableState(
        var frameRange: AnimationFrameRange = AnimationFrameRange(),
        val tracks: LinkedHashMap<String, java.util.TreeMap<Int, Transform3D>> = linkedMapOf(),
        val interpolation: LinkedHashMap<String, java.util.TreeMap<Int, InterpolationSettings>> = linkedMapOf(),
        val undo: MutableList<AnimationStateSnapshot> = mutableListOf(),
        val redo: MutableList<AnimationStateSnapshot> = mutableListOf()
    )

    private val states = linkedMapOf<String, MutableState>()

    @Synchronized
    fun ensureState(stateId: String, frameRange: AnimationFrameRange = AnimationFrameRange()): Boolean {
        if (stateId.isBlank()) return false
        states.getOrPut(stateId) { MutableState(frameRange = frameRange) }
        return true
    }

    @Synchronized
    fun removeState(stateId: String): Boolean = states.remove(stateId) != null

    @Synchronized
    fun setFrameRange(stateId: String, frameRange: AnimationFrameRange): Boolean {
        val state = states[stateId] ?: return false
        if (state.frameRange == frameRange) return true
        pushUndo(stateId, state)
        state.frameRange = frameRange
        state.tracks.values.forEach { track ->
            val outOfRange = track.keys.filter { it !in frameRange.start..frameRange.end }
            outOfRange.forEach(track::remove)
        }
        state.tracks.entries.removeAll { it.value.isEmpty() }
        state.interpolation.forEach { (objectId, values) ->
            values.keys.filter { it !in frameRange.start..frameRange.end }.forEach(values::remove)
        }
        state.interpolation.entries.removeAll { it.value.isEmpty() }
        return true
    }

    @Synchronized
    fun frameRange(stateId: String): AnimationFrameRange? = states[stateId]?.frameRange

    /** Adds one keyframe. Existing data at the same object/frame is never overwritten. */
    @Synchronized
    fun addKeyframe(
        stateId: String,
        objectId: String,
        frame: Int,
        transform: Transform3D
    ): Boolean {
        if (objectId.isBlank() || !isValid(transform)) return false
        val state = states[stateId] ?: return false
        if (frame !in state.frameRange.start..state.frameRange.end) return false
        val track = state.tracks.getOrPut(objectId) { java.util.TreeMap() }
        if (track.containsKey(frame)) return false
        pushUndo(stateId, state)
        track[frame] = transform
        return true
    }

    /** Replaces or creates a keyframe; intended for explicit Record/update operations. */
    @Synchronized
    fun putKeyframe(
        stateId: String,
        objectId: String,
        frame: Int,
        transform: Transform3D
    ): Boolean {
        if (objectId.isBlank() || !isValid(transform)) return false
        val state = states[stateId] ?: return false
        if (frame !in state.frameRange.start..state.frameRange.end) return false
        val track = state.tracks[objectId]
        if (track?.get(frame) == transform) return true
        pushUndo(stateId, state)
        state.tracks.getOrPut(objectId) { java.util.TreeMap() }[frame] = transform
        return true
    }

    /** Copies every object's transform at one frame to another frame as one undoable action. */
    @Synchronized
    fun copyKeyframesAtFrame(stateId: String, sourceFrame: Int, targetFrame: Int): Boolean {
        val state = states[stateId] ?: return false
        if (sourceFrame == targetFrame) return false
        if (sourceFrame !in state.frameRange.start..state.frameRange.end ||
            targetFrame !in state.frameRange.start..state.frameRange.end
        ) return false

        val sourceValues = state.tracks.mapNotNull { (objectId, track) ->
            track[sourceFrame]?.let { objectId to it }
        }
        if (sourceValues.isEmpty()) return false
        // Never overwrite existing animation data; reject the whole copy atomically.
        if (sourceValues.any { (objectId, _) -> state.tracks[objectId]?.containsKey(targetFrame) == true }) {
            return false
        }

        pushUndo(stateId, state)
        sourceValues.forEach { (objectId, transform) ->
            state.tracks.getOrPut(objectId) { java.util.TreeMap() }[targetFrame] = transform
        }
        return true
    }

    @Synchronized
    fun deleteKeyframe(stateId: String, objectId: String, frame: Int): Transform3D? {
        val state = states[stateId] ?: return null
        val track = state.tracks[objectId] ?: return null
        val existing = track[frame] ?: return null
        pushUndo(stateId, state)
        val removed = track.remove(frame) ?: return null
        state.interpolation[objectId]?.remove(frame)
        if (state.interpolation[objectId]?.isEmpty() == true) state.interpolation.remove(objectId)
        if (track.isEmpty()) state.tracks.remove(objectId)
        return removed
    }

    /** Deletes all object keyframes at one frame as a single undoable user action. */
    @Synchronized
    fun deleteKeyframesAtFrame(stateId: String, frame: Int): Boolean {
        val state = states[stateId] ?: return false
        if (state.tracks.none { (_, track) -> track.containsKey(frame) }) return false
        pushUndo(stateId, state)
        state.tracks.values.forEach { it.remove(frame) }
        state.tracks.entries.removeAll { it.value.isEmpty() }
        state.interpolation.values.forEach { it.remove(frame) }
        state.interpolation.entries.removeAll { it.value.isEmpty() }
        return true
    }

    @Synchronized
    fun keyframes(stateId: String, objectId: String): List<TransformKeyframe> {
        val track = states[stateId]?.tracks?.get(objectId) ?: return emptyList()
        val state = states[stateId] ?: return emptyList()
        return track.map { (frame, transform) ->
            TransformKeyframe(frame, transform, state.interpolation[objectId]?.get(frame) ?: InterpolationSettings())
        }
    }

    @Synchronized
    fun evaluate(stateId: String, objectId: String, frame: Int): Transform3D? {
        val state = states[stateId] ?: return null
        return evaluateTrack(state, objectId, frame)
    }

    /**
     * Evaluates every track for one preview frame under a single engine lock.
     * Unlike snapshot()+evaluate() per track, this avoids copying every keyframe
     * and repeatedly entering the synchronized API on each playback tick.
     */
    @Synchronized
    fun evaluateAll(stateId: String, frame: Int): Map<String, Transform3D> {
        val state = states[stateId] ?: return emptyMap()
        val evaluated = LinkedHashMap<String, Transform3D>(state.tracks.size)
        state.tracks.keys.forEach { objectId ->
            evaluateTrack(state, objectId, frame)?.let { evaluated[objectId] = it }
        }
        return evaluated
    }

    private fun evaluateTrack(state: MutableState, objectId: String, frame: Int): Transform3D? {
        val track = state.tracks[objectId] ?: return null
        if (track.isEmpty()) return null

        val targetFrame = state.frameRange.clamp(frame)
        val lower = track.floorEntry(targetFrame)
        val upper = track.ceilingEntry(targetFrame)
        if (lower == null) return upper?.value
        if (upper == null) return lower.value
        if (lower.key == upper.key) return lower.value

        val rawAmount = (targetFrame - lower.key).toFloat() / (upper.key - lower.key).toFloat()
        val settings = state.interpolation[objectId]?.get(lower.key) ?: InterpolationSettings()
        return interpolate(lower.value, upper.value, applyEasing(rawAmount, settings))
    }

    /** Sets easing on the segment beginning at the specified keyframe. */
    @Synchronized
    fun setInterpolation(
        stateId: String,
        objectId: String,
        frame: Int,
        settings: InterpolationSettings
    ): Boolean {
        if (!settings.curve.isValid()) return false
        val state = states[stateId] ?: return false
        if (state.tracks[objectId]?.containsKey(frame) != true) return false
        if (state.interpolation[objectId]?.get(frame) == settings) return true
        pushUndo(stateId, state)
        state.interpolation.getOrPut(objectId) { java.util.TreeMap() }[frame] = settings
        return true
    }

    @Synchronized
    fun interpolationSettings(stateId: String, objectId: String, frame: Int): InterpolationSettings? {
        val state = states[stateId] ?: return null
        if (state.tracks[objectId]?.containsKey(frame) != true) return null
        return state.interpolation[objectId]?.get(frame) ?: InterpolationSettings()
    }

    /** True only when the selected keyframe has an explicitly stored interpolation choice. */
    @Synchronized
    fun hasExplicitInterpolation(stateId: String, objectId: String, frame: Int): Boolean {
        val state = states[stateId] ?: return false
        if (state.tracks[objectId]?.containsKey(frame) != true) return false
        return state.interpolation[objectId]?.containsKey(frame) == true
    }

    @Synchronized
    fun snapshot(stateId: String): AnimationStateSnapshot? {
        val state = states[stateId] ?: return null
        val tracks = state.tracks.map { (objectId, values) ->
            TransformAnimationTrack(
                objectId,
                values.map { (frame, transform) -> TransformKeyframe(frame, transform, state.interpolation[objectId]?.get(frame) ?: InterpolationSettings()) }
            )
        }
        return AnimationStateSnapshot(stateId, state.frameRange, tracks)
    }

    /** Returns whether the selected State has an available undo operation. */
    @Synchronized
    fun canUndo(stateId: String): Boolean = states[stateId]?.undo?.isNotEmpty() == true

    /** Returns whether the selected State has an available redo operation. */
    @Synchronized
    fun canRedo(stateId: String): Boolean = states[stateId]?.redo?.isNotEmpty() == true

    /** Restores the previous animation-data snapshot for this State. */
    @Synchronized
    fun undo(stateId: String): AnimationStateSnapshot? {
        val state = states[stateId] ?: return null
        val previous = state.undo.removeLastOrNull() ?: return null
        state.redo.add(snapshotOf(stateId, state))
        restoreState(state, previous)
        return snapshotOf(stateId, state)
    }

    /** Reapplies the most recently undone animation-data snapshot for this State. */
    @Synchronized
    fun redo(stateId: String): AnimationStateSnapshot? {
        val state = states[stateId] ?: return null
        val next = state.redo.removeLastOrNull() ?: return null
        state.undo.add(snapshotOf(stateId, state))
        restoreState(state, next)
        return snapshotOf(stateId, state)
    }

    private fun pushUndo(stateId: String, state: MutableState) {
        state.undo.add(snapshotOf(stateId, state))
        if (state.undo.size > 100) state.undo.removeAt(0)
        state.redo.clear()
    }

    private fun snapshotOf(stateId: String, state: MutableState): AnimationStateSnapshot =
        AnimationStateSnapshot(
            stateId,
            state.frameRange,
            state.tracks.map { (objectId, values) ->
                TransformAnimationTrack(
                    objectId,
                    values.map { (frame, transform) ->
                        TransformKeyframe(frame, transform, state.interpolation[objectId]?.get(frame) ?: InterpolationSettings())
                    }
                )
            }
        )

    private fun restoreState(state: MutableState, snapshot: AnimationStateSnapshot) {
        state.frameRange = snapshot.frameRange
        state.tracks.clear()
        state.interpolation.clear()
        snapshot.tracks.forEach { track ->
            val values = java.util.TreeMap<Int, Transform3D>()
            val settings = java.util.TreeMap<Int, InterpolationSettings>()
            track.keyframes.forEach { keyframe ->
                values[keyframe.frame] = keyframe.transform
                if (keyframe.interpolation != InterpolationSettings()) settings[keyframe.frame] = keyframe.interpolation
            }
            if (values.isNotEmpty()) state.tracks[track.objectId] = values
            if (settings.isNotEmpty()) state.interpolation[track.objectId] = settings
        }
    }

    @Synchronized
    fun stateIds(): List<String> = states.keys.toList()

    /** Returns immutable snapshots of every State in stable creation order. */
    @Synchronized
    fun snapshots(): List<AnimationStateSnapshot> = states.keys.mapNotNull { snapshot(it) }

    /**
     * Replaces all in-memory animation data after validating the complete payload.
     * Undo/redo history is intentionally reset when opening a project.
     */
    /** Validates a complete project payload without changing the live animation data. */
    @Synchronized
    fun canRestoreSnapshots(snapshots: List<AnimationStateSnapshot>): Boolean =
        buildRestoredStates(snapshots) != null

    /**
     * Removes animation tracks for objects that no longer exist in the scene.
     * Undo/redo snapshots are pruned too, so a later history operation cannot
     * resurrect tracks belonging to deleted objects.
     */
    @Synchronized
    fun removeTracksForMissingObjects(liveObjectIds: Set<String>): Boolean {
        var changed = false
        states.values.forEach { state ->
            val hasStaleHistory = (state.undo.asSequence() + state.redo.asSequence())
                .any { snapshot -> snapshot.tracks.any { it.objectId !in liveObjectIds } }
            val removed = state.tracks.keys.filter { it !in liveObjectIds }.toSet()
            if (removed.isNotEmpty() || hasStaleHistory) {
                removed.forEach {
                    state.tracks.remove(it)
                    state.interpolation.remove(it)
                }
                changed = true
                fun pruneHistory(history: MutableList<AnimationStateSnapshot>) {
                    for (index in history.indices) {
                        val snapshot = history[index]
                        history[index] = snapshot.copy(
                            tracks = snapshot.tracks.filter { it.objectId in liveObjectIds }
                        )
                    }
                }
                pruneHistory(state.undo)
                pruneHistory(state.redo)
            }
        }
        return changed
    }

    @Synchronized
    fun restoreSnapshots(snapshots: List<AnimationStateSnapshot>): Boolean {
        val restored = buildRestoredStates(snapshots) ?: return false
        states.clear()
        states.putAll(restored)
        return true
    }

    private fun buildRestoredStates(
        snapshots: List<AnimationStateSnapshot>
    ): LinkedHashMap<String, MutableState>? {
        if (snapshots.size > MAX_PROJECT_STATES) return null
        if (snapshots.map { it.stateId }.distinct().size != snapshots.size) return null
        val restored = linkedMapOf<String, MutableState>()
        var totalKeyframes = 0
        for (snapshot in snapshots) {
            if (snapshot.stateId.isBlank() || snapshot.tracks.size > MAX_TRACKS_PER_STATE) return null
            val trackIds = snapshot.tracks.map { it.objectId }
            if (trackIds.any { it.isBlank() } || trackIds.distinct().size != trackIds.size) return null
            val state = MutableState(frameRange = snapshot.frameRange)
            for (track in snapshot.tracks) {
                if (track.keyframes.map { it.frame }.distinct().size != track.keyframes.size) return null
                val values = java.util.TreeMap<Int, Transform3D>()
                for (keyframe in track.keyframes) {
                    if (keyframe.frame !in snapshot.frameRange.start..snapshot.frameRange.end ||
                        !isValid(keyframe.transform)
                    ) return null
                    values[keyframe.frame] = keyframe.transform
                    if (!keyframe.interpolation.curve.isValid()) return null
                    if (keyframe.interpolation != InterpolationSettings()) {
                        state.interpolation.getOrPut(track.objectId) { java.util.TreeMap() }[keyframe.frame] = keyframe.interpolation
                    }
                    totalKeyframes++
                    if (totalKeyframes > MAX_PROJECT_KEYFRAMES) return null
                }
                if (values.isNotEmpty()) state.tracks[track.objectId] = values
            }
            restored[snapshot.stateId] = state
        }
        return restored
    }

    companion object {
        const val MAX_PROJECT_STATES = 100
        const val MAX_TRACKS_PER_STATE = 1000
        const val MAX_PROJECT_KEYFRAMES = 100_000
    }

    private fun applyEasing(amount: Float, settings: InterpolationSettings): Float {
        val t = amount.coerceIn(0f, 1f)
        // Use the exact same cubic-Bezier presets rendered by InterpolationPanel.
        // This keeps the graph and evaluated motion in sync for every mode.
        val curve = when (settings.mode) {
            InterpolationMode.LINEAR -> InterpolationCurve(0.33f, 0.33f, 0.67f, 0.67f)
            InterpolationMode.EASE_IN -> InterpolationCurve(0.42f, 0f, 1f, 1f)
            InterpolationMode.EASE_OUT -> InterpolationCurve(0f, 0f, 0.58f, 1f)
            InterpolationMode.EASE_IN_OUT -> InterpolationCurve(0.42f, 0f, 0.58f, 1f)
            InterpolationMode.CUSTOM -> settings.curve
        }
        return cubicBezierYForX(t, curve)
    }

    private fun cubicBezierYForX(x: Float, curve: InterpolationCurve): Float {
        fun bezier(t: Float, p1: Float, p2: Float): Float {
            val u = 1f - t
            return 3f * u * u * t * p1 + 3f * u * t * t * p2 + t * t * t
        }
        var low = 0f
        var high = 1f
        repeat(18) {
            val mid = (low + high) * 0.5f
            if (bezier(mid, curve.x1, curve.x2) < x) low = mid else high = mid
        }
        return bezier((low + high) * 0.5f, curve.y1, curve.y2).coerceIn(0f, 1f)
    }

    private fun interpolate(from: Transform3D, to: Transform3D, amount: Float): Transform3D =
        Transform3D(
            position = lerp(from.position, to.position, amount),
            rotation = Vector3(
                lerpAngle(from.rotation.x, to.rotation.x, amount),
                lerpAngle(from.rotation.y, to.rotation.y, amount),
                lerpAngle(from.rotation.z, to.rotation.z, amount)
            ),
            scale = lerp(from.scale, to.scale, amount)
        )

    private fun lerp(from: Vector3, to: Vector3, amount: Float) = Vector3(
        from.x + (to.x - from.x) * amount,
        from.y + (to.y - from.y) * amount,
        from.z + (to.z - from.z) * amount
    )

    /** Interpolates the shortest angular path and normalizes the result to [0, 360). */
    private fun lerpAngle(from: Float, to: Float, amount: Float): Float {
        val delta = ((to - from + 540f) % 360f) - 180f
        return ((from + delta * amount) % 360f + 360f) % 360f
    }

    private fun isValid(transform: Transform3D): Boolean =
        isFinite(transform.position) &&
            isFinite(transform.rotation) &&
            isFinite(transform.scale) &&
            abs(transform.scale.x) >= 0.001f &&
            abs(transform.scale.y) >= 0.001f &&
            abs(transform.scale.z) >= 0.001f

    private fun isFinite(value: Vector3): Boolean =
        value.x.isFinite() && value.y.isFinite() && value.z.isFinite()
}
