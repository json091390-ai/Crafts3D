package com.crafts3d.ph.engine

import kotlin.math.cos
import kotlin.math.sin

/** Pure, allocation-bounded component geometry transforms in object-local space. */
enum class ComponentAxis { X, Y, Z }

data class ComponentGeometryResult(
    val meshPositions: FloatArray,
    val selectionPositions: FloatArray
)

object ComponentGeometryTransform {
    private const val MATCH_EPSILON_SQUARED = 0.000001f

    /**
     * Applies a degree rotation to only the selected component and every duplicated
     * triangle-list vertex sharing one of its selected coordinates. The pivot is
     * the selected component's centroid, so the object transform remains unchanged.
     */
    fun rotate(
        meshPositions: FloatArray,
        selectionPositions: FloatArray,
        axis: ComponentAxis,
        degrees: Float
    ): ComponentGeometryResult? {
        if (!isValid(meshPositions, selectionPositions) || !degrees.isFinite()) return null
        val radians = Math.toRadians(degrees.toDouble()).toFloat()
        val c = cos(radians)
        val s = sin(radians)
        return transform(meshPositions, selectionPositions) { x, y, z, px, py, pz ->
            val dx = x - px
            val dy = y - py
            val dz = z - pz
            when (axis) {
                ComponentAxis.X -> floatArrayOf(px + dx, py + dy * c - dz * s, pz + dy * s + dz * c)
                ComponentAxis.Y -> floatArrayOf(px + dx * c + dz * s, py + dy, pz - dx * s + dz * c)
                ComponentAxis.Z -> floatArrayOf(px + dx * c - dy * s, py + dx * s + dy * c, pz + dz)
            }
        }
    }

    /** Applies positive per-axis scale factors around the selected component centroid. */
    fun scale(
        meshPositions: FloatArray,
        selectionPositions: FloatArray,
        scaleX: Float,
        scaleY: Float,
        scaleZ: Float
    ): ComponentGeometryResult? {
        if (!isValid(meshPositions, selectionPositions) ||
            !scaleX.isFinite() || !scaleY.isFinite() || !scaleZ.isFinite() ||
            scaleX <= 0f || scaleY <= 0f || scaleZ <= 0f
        ) return null
        return transform(meshPositions, selectionPositions) { x, y, z, px, py, pz ->
            floatArrayOf(
                px + (x - px) * scaleX,
                py + (y - py) * scaleY,
                pz + (z - pz) * scaleZ
            )
        }
    }

    private inline fun transform(
        mesh: FloatArray,
        selected: FloatArray,
        operation: (Float, Float, Float, Float, Float, Float) -> FloatArray
    ): ComponentGeometryResult? {
        val count = selected.size / 3
        val pivotX = (0 until count).sumOf { selected[it * 3].toDouble() }.toFloat() / count
        val pivotY = (0 until count).sumOf { selected[it * 3 + 1].toDouble() }.toFloat() / count
        val pivotZ = (0 until count).sumOf { selected[it * 3 + 2].toDouble() }.toFloat() / count
        val updatedSelection = selected.copyOf()
        val updatedMesh = mesh.copyOf()
        var changed = false

        fun matches(x: Float, y: Float, z: Float): Boolean {
            for (i in selected.indices step 3) {
                val dx = x - selected[i]
                val dy = y - selected[i + 1]
                val dz = z - selected[i + 2]
                if (dx * dx + dy * dy + dz * dz <= MATCH_EPSILON_SQUARED) return true
            }
            return false
        }

        for (i in updatedMesh.indices step 3) {
            val x = mesh[i]
            val y = mesh[i + 1]
            val z = mesh[i + 2]
            if (matches(x, y, z)) {
                val p = operation(x, y, z, pivotX, pivotY, pivotZ)
                if (p.size != 3 || p.any { !it.isFinite() }) return null
                updatedMesh[i] = p[0]
                updatedMesh[i + 1] = p[1]
                updatedMesh[i + 2] = p[2]
                changed = true
            }
        }
        if (!changed) return null

        for (i in updatedSelection.indices step 3) {
            val p = operation(selected[i], selected[i + 1], selected[i + 2], pivotX, pivotY, pivotZ)
            updatedSelection[i] = p[0]
            updatedSelection[i + 1] = p[1]
            updatedSelection[i + 2] = p[2]
        }
        return ComponentGeometryResult(updatedMesh, updatedSelection)
    }

    private fun isValid(mesh: FloatArray, selected: FloatArray): Boolean =
        mesh.size >= 9 && mesh.size % 9 == 0 && mesh.all { it.isFinite() } &&
            selected.isNotEmpty() && selected.size % 3 == 0 && selected.all { it.isFinite() }
}
