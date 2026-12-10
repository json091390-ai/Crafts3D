package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assert(matrix.all { it.isFinite() })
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
        assert(matrix!!.all { it.isFinite() })
    }

    @Test
    fun rejectsZeroDirectionAndInvalidShadowBounds() {
        val base = DirectionalShadowMath.Settings(Vector3(0f, 0f, 0f), Vector3(0f, 0f, 0f))
        assertNull(DirectionalShadowMath.viewProjection(base))
        assertNull(DirectionalShadowMath.viewProjection(base.copy(direction = Vector3(0f, -1f, 0f), halfExtent = 0f)))
        assertNull(DirectionalShadowMath.viewProjection(base.copy(direction = Vector3(0f, -1f, 0f), depthDistance = 0f)))
    }
}
