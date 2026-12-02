package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.cos
import kotlin.math.sin

/** Pure component transforms that keep render vertices and editable topology in sync. */
enum class ComponentAxis { X, Y, Z }

data class ComponentGeometryResult(
    val meshPositions: FloatArray,
    val selectionPositions: FloatArray,
    val meshTopology: MeshTopology? = null
)

object ComponentGeometryTransform {
    private const val MATCH_EPSILON_SQUARED = 0.000001f

    fun translate(
        meshPositions: FloatArray,
        selectionPositions: FloatArray,
        delta: FloatArray,
        topology: MeshTopology? = null
    ): ComponentGeometryResult? {
        if (delta.size != 3 || delta.any { !it.isFinite() }) return null
        if (!isValid(meshPositions, selectionPositions)) return null
        return transform(meshPositions, selectionPositions, topology) { x, y, z, _, _, _ ->
            floatArrayOf(x + delta[0], y + delta[1], z + delta[2])
        }
    }

    fun rotate(
        meshPositions: FloatArray,
        selectionPositions: FloatArray,
        axis: ComponentAxis,
        degrees: Float,
        topology: MeshTopology? = null
    ): ComponentGeometryResult? {
        if (!isValid(meshPositions, selectionPositions) || !degrees.isFinite()) return null
        val radians = Math.toRadians(degrees.toDouble()).toFloat()
        val c = cos(radians)
        val s = sin(radians)
        return transform(meshPositions, selectionPositions, topology) { x, y, z, px, py, pz ->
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

    fun scale(
        meshPositions: FloatArray,
        selectionPositions: FloatArray,
        scaleX: Float,
        scaleY: Float,
        scaleZ: Float,
        topology: MeshTopology? = null
    ): ComponentGeometryResult? {
        if (!isValid(meshPositions, selectionPositions) ||
            !scaleX.isFinite() || !scaleY.isFinite() || !scaleZ.isFinite() ||
            scaleX <= 0f || scaleY <= 0f || scaleZ <= 0f
        ) return null
        return transform(meshPositions, selectionPositions, topology) { x, y, z, px, py, pz ->
            floatArrayOf(
                px + (x - px) * scaleX,
                py + (y - py) * scaleY,
                pz + (z - pz) * scaleZ
            )
        }
    }

    private fun transform(
        mesh: FloatArray,
        selected: FloatArray,
        topology: MeshTopology?,
        operation: (Float, Float, Float, Float, Float, Float) -> FloatArray
    ): ComponentGeometryResult? {
        if (topology != null && !topology.isValid()) return null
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

        fun apply(x: Float, y: Float, z: Float): FloatArray? {
            val p = operation(x, y, z, pivotX, pivotY, pivotZ)
            return p.takeIf { it.size == 3 && it.all { value -> value.isFinite() } }
        }

        for (i in updatedMesh.indices step 3) {
            val x = mesh[i]
            val y = mesh[i + 1]
            val z = mesh[i + 2]
            if (matches(x, y, z)) {
                val p = apply(x, y, z) ?: return null
                updatedMesh[i] = p[0]
                updatedMesh[i + 1] = p[1]
                updatedMesh[i + 2] = p[2]
                changed = true
            }
        }
        if (!changed) return null

        for (i in updatedSelection.indices step 3) {
            val p = apply(selected[i], selected[i + 1], selected[i + 2]) ?: return null
            updatedSelection[i] = p[0]
            updatedSelection[i + 1] = p[1]
            updatedSelection[i + 2] = p[2]
        }

        val updatedTopology = if (topology == null) null else {
            var topologyChanged = false
            val vertices = ArrayList<Vector3>(topology.vertices.size)
            for (vertex in topology.vertices) {
                if (!matches(vertex.x, vertex.y, vertex.z)) {
                    vertices += vertex
                } else {
                    val p = apply(vertex.x, vertex.y, vertex.z) ?: return null
                    topologyChanged = true
                    vertices += Vector3(p[0], p[1], p[2])
                }
            }
            // Do not commit mismatched triangle/topology geometry.
            if (!topologyChanged) return null
            topology.copy(vertices = vertices).takeIf { it.isValid() } ?: return null
        }
        return ComponentGeometryResult(updatedMesh, updatedSelection, updatedTopology)
    }

    private fun isValid(mesh: FloatArray, selected: FloatArray): Boolean =
        mesh.size >= 9 && mesh.size % 9 == 0 && mesh.all { it.isFinite() } &&
            selected.isNotEmpty() && selected.size % 3 == 0 && selected.all { it.isFinite() }
}
