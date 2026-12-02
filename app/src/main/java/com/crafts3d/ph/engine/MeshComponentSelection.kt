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

    fun mode(): MeshSelectionMode = currentMode
    fun snapshot(): MeshComponentSelection? = current
    fun version(): Long = revision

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
    fun clear() {
        if (current != null) {
            current = null
            revision++
        }
    }
}
