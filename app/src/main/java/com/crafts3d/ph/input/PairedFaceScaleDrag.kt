package com.crafts3d.ph.input

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Projects a screen drag onto the locked face's actual world-space normal.
 * The normal is derived from transformed face points (not by transforming a
 * local normal as a direction), so rotation and non-uniform scale are handled.
 */
internal object PairedFaceScaleDrag {
    fun inwardDelta(
        face: FloatArray,
        worldMatrix: FloatArray,
        worldAxisX: Float,
        worldAxisY: Float,
        worldAxisZ: Float,
        dx: Float,
        dy: Float,
        screenUnitX: Float,
        screenUnitY: Float
    ): Float? {
        if (face.size != 12 || worldMatrix.size != 16 ||
            face.any { !it.isFinite() } || worldMatrix.any { !it.isFinite() } ||
            listOf(worldAxisX, worldAxisY, worldAxisZ, dx, dy, screenUnitX, screenUnitY).any { !it.isFinite() }
        ) return null

        fun transformPoint(index: Int): FloatArray {
            val x = face[index * 3]
            val y = face[index * 3 + 1]
            val z = face[index * 3 + 2]
            return floatArrayOf(
                worldMatrix[0] * x + worldMatrix[4] * y + worldMatrix[8] * z + worldMatrix[12],
                worldMatrix[1] * x + worldMatrix[5] * y + worldMatrix[9] * z + worldMatrix[13],
                worldMatrix[2] * x + worldMatrix[6] * y + worldMatrix[10] * z + worldMatrix[14]
            )
        }

        val p0 = transformPoint(0)
        val p1 = transformPoint(1)
        val p2 = transformPoint(2)
        val ax = p1[0] - p0[0]
        val ay = p1[1] - p0[1]
        val az = p1[2] - p0[2]
        val bx = p2[0] - p0[0]
        val by = p2[1] - p0[1]
        val bz = p2[2] - p0[2]
        val nx = ay * bz - az * by
        val ny = az * bx - ax * bz
        val nz = ax * by - ay * bx
        val normalLength = sqrt(nx * nx + ny * ny + nz * nz)
        val axisLength = sqrt(worldAxisX * worldAxisX + worldAxisY * worldAxisY + worldAxisZ * worldAxisZ)
        if (!normalLength.isFinite() || normalLength <= 0.0001f ||
            !axisLength.isFinite() || axisLength <= 0.0001f
        ) return null

        val alignment = (nx * worldAxisX + ny * worldAxisY + nz * worldAxisZ) /
            (normalLength * axisLength)
        if (!alignment.isFinite() || abs(alignment) < 0.65f) return null

        val projectedDrag = dx * screenUnitX + dy * screenUnitY
        if (!projectedDrag.isFinite()) return null
        return -projectedDrag * if (alignment >= 0f) 1f else -1f
    }
}
