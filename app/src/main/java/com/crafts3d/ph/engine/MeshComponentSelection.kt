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

    fun mode(): MeshSelectionMode = currentMode
    fun snapshot(): MeshComponentSelection? = current
    fun version(): Long = revision

    /** Records one confirmed face tap. First tap selects, second arms, third locks a distinct face. */
    @Synchronized
    fun recordFaceTap(objectId: String, positions: FloatArray): FacePairSnapshot {
        if (objectId.isBlank() || positions.size != 12 || positions.any { !it.isFinite() }) {
            return facePair
        }
        val currentPair = facePair
        val identity = faceIdentity(positions)
        val first = currentPair.firstFace
        val sameObject = currentPair.objectId == objectId
        val sameFirst = sameObject && first != null && faceIdentity(first).equals(identity)
        facePair = when {
            !sameObject || currentPair.stage == FacePairStage.EMPTY ->
                FacePairSnapshot(objectId, FacePairStage.FIRST_FACE_SELECTED, positions.copyOf(), null)
            currentPair.stage == FacePairStage.PAIR_LOCKED -> currentPair
            currentPair.stage == FacePairStage.FIRST_FACE_SELECTED && sameFirst ->
                currentPair.copy(stage = FacePairStage.FIRST_FACE_ARMED)
            currentPair.stage == FacePairStage.FIRST_FACE_SELECTED ->
                FacePairSnapshot(objectId, FacePairStage.FIRST_FACE_SELECTED, positions.copyOf(), null)
            currentPair.stage == FacePairStage.FIRST_FACE_ARMED && sameFirst -> currentPair
            currentPair.stage == FacePairStage.FIRST_FACE_ARMED ->
                FacePairSnapshot(objectId, FacePairStage.PAIR_LOCKED, first!!.copyOf(), positions.copyOf())
            else -> currentPair
        }
        revision++
        return facePair
    }

    fun facePairSnapshot(): FacePairSnapshot = facePair.copy(
        firstFace = facePair.firstFace?.copyOf(),
        secondFace = facePair.secondFace?.copyOf()
    )

    @Synchronized
    fun unlockFacePair() {
        facePair = FacePairSnapshot("", FacePairStage.EMPTY, null, null)
        revision++
    }


    @Synchronized
    fun setMode(mode: MeshSelectionMode) {
        if (currentMode != mode) {
            currentMode = mode
            current = null
            revision++
        }
    }

    @Synchronized
    fun select(objectId: String, positions: FloatArray) {
        val expected = when (currentMode) {
            MeshSelectionMode.VERTEX -> 3
            MeshSelectionMode.EDGE -> 6
            MeshSelectionMode.FACE -> if (positions.size == 9 || positions.size == 12) positions.size else -1
        }
        if (objectId.isBlank() || positions.size != expected || positions.any { !it.isFinite() }) {
            current = null
        } else {
            current = MeshComponentSelection(objectId, currentMode, positions.copyOf())
        }
        revision++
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
        if (current != null) {
            current = null
            revision++
        }
    }
}


/** Persistent mobile-safe two-face pairing protocol. Geometry is never changed by selection. */
enum class FacePairStage {
    EMPTY,
    FIRST_FACE_SELECTED,
    FIRST_FACE_ARMED,
    PAIR_LOCKED
}

data class FacePairSnapshot(
    val objectId: String,
    val stage: FacePairStage,
    val firstFace: FloatArray?,
    val secondFace: FloatArray?
)

private fun faceIdentity(positions: FloatArray): List<Long> =
    positions.toList().chunked(3).map { point ->
        val x = kotlin.math.round(point[0] * 100_000f).toLong()
        val y = kotlin.math.round(point[1] * 100_000f).toLong()
        val z = kotlin.math.round(point[2] * 100_000f).toLong()
        (x * 73856093L) xor (y * 19349663L) xor (z * 83492791L)
    }.sorted()

