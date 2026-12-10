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
