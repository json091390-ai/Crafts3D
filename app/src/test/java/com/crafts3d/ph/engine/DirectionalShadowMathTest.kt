package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionalShadowMathTest {
    @Test
    fun producesFiniteOpenGlColumnMajorMatrixForValidDirectionalLight() {
        val matrix = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(
                center = Vector3(2f, 1f, -3f),
                direction = Vector3(-0.4f, -1f, 0.3f),
                halfExtent = 15f,
                depthDistance = 50f
            )
        )
        assertNotNull(matrix)
        assertEquals(16, matrix!!.size)
        assertTrue(matrix.all { it.isFinite() })
    }

    @Test
    fun handlesLightDirectionParallelToWorldUp() {
        val matrix = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(
                center = Vector3(0f, 0f, 0f),
                direction = Vector3(0f, -1f, 0f)
            )
        )
        assertNotNull(matrix)
        assertTrue(matrix!!.all { it.isFinite() })
    }

    @Test
    fun rejectsZeroDirectionAndInvalidShadowBounds() {
        val base = DirectionalShadowMath.Settings(Vector3(0f, 0f, 0f), Vector3(0f, 0f, 0f))
        assertNull(DirectionalShadowMath.viewProjection(base))
        assertNull(DirectionalShadowMath.viewProjection(base.copy(direction = Vector3(0f, -1f, 0f), halfExtent = 0f)))
        assertNull(DirectionalShadowMath.viewProjection(base.copy(direction = Vector3(0f, -1f, 0f), depthDistance = 0f)))
    }

    @Test
    fun mapsConfiguredWorldCenterToShadowMapCenter() {
        val center = Vector3(3f, -2f, 5f)
        val matrix = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(
                center = center,
                direction = Vector3(-0.3f, -1f, 0.2f),
                halfExtent = 12f,
                depthDistance = 40f
            )
        )!!
        val x = matrix[0] * center.x + matrix[4] * center.y + matrix[8] * center.z + matrix[12]
        val y = matrix[1] * center.x + matrix[5] * center.y + matrix[9] * center.z + matrix[13]
        val w = matrix[3] * center.x + matrix[7] * center.y + matrix[11] * center.z + matrix[15]
        assertEquals(0f, x / w, 0.0001f)
        assertEquals(0f, y / w, 0.0001f)
    }

    @Test
    fun mapsConfiguredWorldCenterInsideOpenGlDepthClipRange() {
        val center = Vector3(3f, -2f, 5f)
        val matrix = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(
                center = center,
                direction = Vector3(-0.3f, -1f, 0.2f),
                halfExtent = 12f,
                depthDistance = 40f
            )
        )!!
        val clipZ = matrix[2] * center.x + matrix[6] * center.y +
            matrix[10] * center.z + matrix[14]
        val clipW = matrix[3] * center.x + matrix[7] * center.y +
            matrix[11] * center.z + matrix[15]
        val ndcZ = clipZ / clipW
        assertTrue("Shadow-map center must be inside OpenGL's [-1, 1] depth clip range", ndcZ > -1f && ndcZ < 1f)
    }

    @Test
    fun keepsNearAndFarInteriorPointsInsideDepthClipRange() {
        val center = Vector3(3f, -2f, 5f)
        val direction = Vector3(-0.3f, -1f, 0.2f)
        val distance = 40f
        val length = kotlin.math.sqrt(
            direction.x * direction.x + direction.y * direction.y + direction.z * direction.z
        )
        val ray = Vector3(direction.x / length, direction.y / length, direction.z / length)
        val matrix = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(
                center = center,
                direction = direction,
                halfExtent = 12f,
                depthDistance = distance
            )
        )!!

        fun ndcDepth(point: Vector3): Float {
            val z = matrix[2] * point.x + matrix[6] * point.y +
                matrix[10] * point.z + matrix[14]
            val w = matrix[3] * point.x + matrix[7] * point.y +
                matrix[11] * point.z + matrix[15]
            return z / w
        }

        val nearInterior = Vector3(
            center.x - ray.x * (distance * 0.8f),
            center.y - ray.y * (distance * 0.8f),
            center.z - ray.z * (distance * 0.8f)
        )
        val farInterior = Vector3(
            center.x + ray.x * (distance * 0.8f),
            center.y + ray.y * (distance * 0.8f),
            center.z + ray.z * (distance * 0.8f)
        )
        assertTrue("Near interior point must remain inside OpenGL depth clip range", ndcDepth(nearInterior) in -1f..1f)
        assertTrue("Far interior point must remain inside OpenGL depth clip range", ndcDepth(farInterior) in -1f..1f)
    }

    @Test
    fun normalizesVeryLargeFiniteDirectionalVectorsWithoutOverflow() {
        val center = Vector3(3f, -2f, 5f)
        val reference = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(center, Vector3(0f, -1f, 0f))
        )!!
        val large = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(center, Vector3(0f, -1.0e30f, 0f))
        )!!
        for (index in 0 until 16) {
            assertEquals(reference[index], large[index], 0.00001f)
        }
    }

    @Test
    fun normalizesEquivalentDirectionalLightVectors() {
        val center = Vector3(3f, -2f, 5f)
        val unit = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(center, Vector3(0f, -1f, 0f))
        )
        val scaled = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(center, Vector3(0f, -8f, 0f))
        )
        assertNotNull(unit)
        assertNotNull(scaled)
        for (index in 0 until 16) assertEquals(unit!![index], scaled!![index], 0.00001f)
    }
}
