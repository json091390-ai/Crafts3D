package com.crafts3d.ph.engine

enum class MeshSelectionMode(val label: String) {
    VERTEX("Vertex"),
    EDGE("Edge"),
    FACE("Face")
}

data class MeshComponentSelection(
    val objectId: String,
    val mode: MeshSelectionMode,
    /** Triangle, edge, or point coordinates in the selected object's local space. */
    val positions: FloatArray
)

class MeshComponentSelectionState {
    @Volatile private var current: MeshComponentSelection? = null
    @Volatile private var currentMode: MeshSelectionMode = MeshSelectionMode.VERTEX
    @Volatile private var revision: Long = 0L
    @Volatile private var facePair: FacePairSnapshot = FacePairSnapshot("", FacePairStage.EMPTY, null, null)
    @Volatile private var faceSelections: FaceSelectionSet? = null
    @Volatile private var facePairListener: (() -> Unit)? = null

    fun mode(): MeshSelectionMode = currentMode
    fun snapshot(): MeshComponentSelection? = current
    fun version(): Long = revision

    /** UI listener is invoked after face-pair state changes; callers should post UI work. */
    fun setFacePairChangeListener(listener: (() -> Unit)?) {
        facePairListener = listener
    }

    /** Records one confirmed quad-face tap. First selects; second locks one face; a single tap on its opposite upgrades to dual lock. */
    @Synchronized
    fun recordFaceTap(objectId: String, positions: FloatArray): FacePairSnapshot {
        if (objectId.isBlank() || positions.size != 12 || positions.any { !it.isFinite() }) {
            return facePair
        }
        val currentPair = facePair
        val identity = faceIdentity(positions)
        val first = currentPair.firstFace
        val sameObject = currentPair.objectId == objectId
        val sameFirst = sameObject && first != null && faceIdentity(first) == identity
        facePair = when {
            !sameObject || currentPair.stage == FacePairStage.EMPTY ->
                FacePairSnapshot(objectId, FacePairStage.FIRST_FACE_SELECTED, positions.copyOf(), null)
            currentPair.stage == FacePairStage.PAIR_LOCKED -> currentPair
            currentPair.stage == FacePairStage.FIRST_FACE_SELECTED && sameFirst ->
                currentPair.copy(stage = FacePairStage.SINGLE_FACE_LOCKED, message = "Single face locked — tap the opposite face for Dual Face Lock")
            currentPair.stage == FacePairStage.FIRST_FACE_SELECTED ->
                FacePairSnapshot(objectId, FacePairStage.FIRST_FACE_SELECTED, positions.copyOf(), null)
            currentPair.stage == FacePairStage.SINGLE_FACE_LOCKED && sameFirst ->
                currentPair.copy(message = "Single face remains locked — tap the opposite face for Dual Face Lock")
            currentPair.stage == FacePairStage.SINGLE_FACE_LOCKED && isOpposingFacePair(first!!, positions) ->
                FacePairSnapshot(objectId, FacePairStage.PAIR_LOCKED, first.copyOf(), positions.copyOf(), "Opposing faces locked")
            currentPair.stage == FacePairStage.SINGLE_FACE_LOCKED ->
                currentPair.copy(message = "Single face remains locked — selected face is not opposite")
            else -> currentPair
        }
        revision++
        facePairListener?.invoke()
        return facePairSnapshot()
    }

    fun facePairSnapshot(): FacePairSnapshot = facePair.copy(
        firstFace = facePair.firstFace?.copyOf(),
        secondFace = facePair.secondFace?.copyOf()
    )

    /** Deep snapshot used by Scene Undo/Redo so component selection follows restored mesh geometry. */
    @Synchronized
    fun historySnapshot(): MeshComponentSelectionHistorySnapshot =
        MeshComponentSelectionHistorySnapshot(
            mode = currentMode,
            selection = current?.let { it.copy(positions = it.positions.copyOf()) },
            facePair = facePair.copy(
                firstFace = facePair.firstFace?.copyOf(),
                secondFace = facePair.secondFace?.copyOf()
            ),
            faceSelection = faceSelections?.let { FaceSelectionSet.of(it.objectId, it.faces) }
        )

    @Synchronized
    fun restoreHistorySnapshot(snapshot: MeshComponentSelectionHistorySnapshot) {
        currentMode = snapshot.mode
        current = snapshot.selection?.let { it.copy(positions = it.positions.copyOf()) }
        facePair = snapshot.facePair.copy(
            firstFace = snapshot.facePair.firstFace?.copyOf(),
            secondFace = snapshot.facePair.secondFace?.copyOf()
        )
        faceSelections = snapshot.faceSelection?.let { FaceSelectionSet.of(it.objectId, it.faces) }
        revision++
        facePairListener?.invoke()
    }

    /** Refreshes the persistent single-face lock after its selected cap is transformed. */
    @Synchronized
    fun updateSingleLockedFaceGeometry(face: FloatArray): Boolean {
        if (facePair.stage != FacePairStage.SINGLE_FACE_LOCKED ||
            face.size != 12 || face.any { !it.isFinite() }
        ) return false
        facePair = facePair.copy(
            firstFace = face.copyOf(),
            message = "Single face remains locked"
        )
        revision++
        facePairListener?.invoke()
        return true
    }

    /** Refreshes the locked pair after a geometry operation moves both selected caps. */
    @Synchronized
    fun updateLockedFaceGeometry(firstFace: FloatArray, secondFace: FloatArray): Boolean {
        if (facePair.stage != FacePairStage.PAIR_LOCKED ||
            firstFace.size != 12 || secondFace.size != 12 ||
            firstFace.any { !it.isFinite() } || secondFace.any { !it.isFinite() }
        ) return false
        facePair = facePair.copy(
            firstFace = firstFace.copyOf(),
            secondFace = secondFace.copyOf(),
            message = "Opposing faces remain locked"
        )
        revision++
        facePairListener?.invoke()
        return true
    }

    @Synchronized
    fun unlockFacePair() {
        facePair = FacePairSnapshot("", FacePairStage.EMPTY, null, null)
        revision++
        facePairListener?.invoke()
    }

    @Synchronized
    fun setMode(mode: MeshSelectionMode) {
        if (currentMode != mode) {
            currentMode = mode
            current = null
            faceSelections = null
            revision++
        }
    }

    @Synchronized
    fun select(objectId: String, positions: FloatArray) {
        val validSize = when (currentMode) {
            // Vertex Mode supports one tapped vertex or any number of box-selected vertices.
            MeshSelectionMode.VERTEX -> positions.size >= 3 && positions.size % 3 == 0
            MeshSelectionMode.EDGE -> positions.size == 6
            MeshSelectionMode.FACE -> positions.size >= 9 && positions.size % 3 == 0
        }
        if (objectId.isBlank() || !validSize || positions.any { !it.isFinite() }) {
            current = null
            faceSelections = null
        } else {
            current = MeshComponentSelection(objectId, currentMode, positions.copyOf())
            if (currentMode == MeshSelectionMode.FACE) faceSelections = null
        }
        revision++
    }

    /** Additively stores independently bounded faces; shared vertices are deduplicated for Gizmo transforms. */
    @Synchronized
    fun selectFaces(objectId: String, faces: Iterable<FloatArray>): FaceSelectionSet? {
        if (currentMode != MeshSelectionMode.FACE || objectId.isBlank()) return faceSelections
        var selected = faceSelections?.takeIf { it.objectId == objectId }
            ?: current?.takeIf { it.objectId == objectId && it.mode == MeshSelectionMode.FACE }
                ?.let { FaceSelectionSet.of(objectId, listOf(it.positions)) }
            ?: FaceSelectionSet.empty(objectId)
        faces.forEach { selected = selected.add(it) }
        if (selected.faces.isEmpty()) return faceSelections
        faceSelections = selected
        current = MeshComponentSelection(objectId, MeshSelectionMode.FACE, selected.uniqueVertices)
        revision++
        return FaceSelectionSet.of(selected.objectId, selected.faces)
    }

    fun faceSelectionSnapshot(): FaceSelectionSet? = faceSelections?.let {
        FaceSelectionSet.of(it.objectId, it.faces)
    }

    /** Toggle one local-space vertex without disturbing the other locked vertices. */
    @Synchronized
    fun toggleVertex(objectId: String, position: FloatArray): MeshComponentSelection? {
        if (currentMode != MeshSelectionMode.VERTEX || objectId.isBlank() ||
            position.size != 3 || position.any { !it.isFinite() }
        ) return current
        val existing = current?.takeIf {
            it.objectId == objectId && it.mode == MeshSelectionMode.VERTEX
        }?.positions ?: FloatArray(0)
        val key = position.map { kotlin.math.round(it * 100_000f).toLong() }
        val match = (existing.indices step 3).firstOrNull { index ->
            (0..2).all { axis ->
                kotlin.math.round(existing[index + axis] * 100_000f).toLong() == key[axis]
            }
        }
        val updated = if (match != null) {
            FloatArray(existing.size - 3).also { out ->
                existing.copyInto(out, 0, 0, match)
                existing.copyInto(out, match, match + 3, existing.size)
            }
        } else existing + position
        current = if (updated.isEmpty()) null
            else MeshComponentSelection(objectId, MeshSelectionMode.VERTEX, updated)
        revision++
        return current
    }

    @Synchronized
    fun translateSelected(delta: FloatArray): MeshComponentSelection? {
        val selected = current ?: return null
        if (delta.size != 3 || delta.any { !it.isFinite() }) return null
        val moved = selected.positions.copyOf()
        for (index in moved.indices step 3) {
            moved[index] += delta[0]
            moved[index + 1] += delta[1]
            moved[index + 2] += delta[2]
        }
        current = selected.copy(positions = moved)
        revision++
        return current
    }

    @Synchronized
    fun clear() {
        if (current != null || faceSelections != null) {
            current = null
            faceSelections = null
            revision++
        }
    }
}

/** Persistent mobile-safe single/dual face locking protocol. Selection never changes geometry. */
enum class FacePairStage {
    EMPTY,
    FIRST_FACE_SELECTED,
    SINGLE_FACE_LOCKED,
    PAIR_LOCKED
}

data class FacePairSnapshot(
    val objectId: String,
    val stage: FacePairStage,
    val firstFace: FloatArray?,
    val secondFace: FloatArray?,
    val message: String? = null
)

data class MeshComponentSelectionHistorySnapshot(
    val mode: MeshSelectionMode,
    val selection: MeshComponentSelection?,
    val facePair: FacePairSnapshot,
    val faceSelection: FaceSelectionSet? = null
)


private data class FaceVector(val x: Double, val y: Double, val z: Double) {
    operator fun minus(other: FaceVector) = FaceVector(x - other.x, y - other.y, z - other.z)
    fun dot(other: FaceVector) = x * other.x + y * other.y + z * other.z
    fun normalized(): FaceVector? {
        val length = kotlin.math.sqrt(dot(this))
        return if (length < 1e-8) null else FaceVector(x / length, y / length, z / length)
    }
}

private fun faceCenter(points: FloatArray): FaceVector {
    var x = 0.0; var y = 0.0; var z = 0.0
    val count = points.size / 3
    for (i in points.indices step 3) {
        x += points[i].toDouble() / count
        y += points[i + 1].toDouble() / count
        z += points[i + 2].toDouble() / count
    }
    return FaceVector(x, y, z)
}

private fun faceNormal(points: FloatArray): FaceVector? {
    if (points.size != 12) return null
    val ax = points[3] - points[0]
    val ay = points[4] - points[1]
    val az = points[5] - points[2]
    val bx = points[6] - points[0]
    val by = points[7] - points[1]
    val bz = points[8] - points[2]
    return FaceVector(
        (ay * bz - az * by).toDouble(),
        (az * bx - ax * bz).toDouble(),
        (ax * by - ay * bx).toDouble()
    ).normalized()
}

/** Reject adjacent/side faces: normals must oppose and centers must lie across the first face. */
private fun isOpposingFacePair(first: FloatArray, second: FloatArray): Boolean {
    val firstNormal = faceNormal(first) ?: return false
    val secondNormal = faceNormal(second) ?: return false
    val direction = (faceCenter(second) - faceCenter(first)).normalized() ?: return false
    return firstNormal.dot(secondNormal) <= -0.80 &&
        firstNormal.dot(direction) <= -0.80 &&
        secondNormal.dot(direction) >= 0.80
}

private fun faceIdentity(positions: FloatArray): List<Long> =
    positions.toList().chunked(3)
        .map { point ->
            listOf(
                kotlin.math.round(point[0] * 100_000f).toLong(),
                kotlin.math.round(point[1] * 100_000f).toLong(),
                kotlin.math.round(point[2] * 100_000f).toLong()
            )
        }
        .sortedWith(compareBy<List<Long>>({ it[0] }, { it[1] }, { it[2] }))
        .flatten()
