package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PointShadowMathTest {
    @Test
    fun createsSixFiniteMatricesForAllCubemapFaces() {
        val matrices = PointShadowMath.viewProjections(
            PointShadowMath.Settings(Vector3(2f, -1f, 4f), nearPlane = 0.1f, farPlane = 30f)
        )
        assertNotNull(matrices)
        assertEquals(6, matrices!!.size)
        matrices.forEach { matrix ->
            assertEquals(16, matrix.size)
            assertTrue(matrix.all { it.isFinite() })
        }
    }

    @Test
    fun eachFaceLooksAlongItsExpectedCardinalDirection() {
        val origin = Vector3(1.5f, -2f, 3f)
        val matrices = PointShadowMath.viewProjections(
            PointShadowMath.Settings(origin, nearPlane = 0.1f, farPlane = 20f)
        )!!
        val directions = listOf(
            Vector3(1f, 0f, 0f), Vector3(-1f, 0f, 0f),
            Vector3(0f, 1f, 0f), Vector3(0f, -1f, 0f),
            Vector3(0f, 0f, 1f), Vector3(0f, 0f, -1f)
        )
        matrices.forEachIndexed { index, matrix ->
            val point = Vector3(
                origin.x + directions[index].x * 2f,
                origin.y + directions[index].y * 2f,
                origin.z + directions[index].z * 2f
            )
            val clipX = matrix[0] * point.x + matrix[4] * point.y + matrix[8] * point.z + matrix[12]
            val clipY = matrix[1] * point.x + matrix[5] * point.y + matrix[9] * point.z + matrix[13]
            val clipW = matrix[3] * point.x + matrix[7] * point.y + matrix[11] * point.z + matrix[15]
            assertTrue("Face $index must look toward its cardinal axis", clipW > 0f)
            assertEquals("Face $index horizontal center", 0f, clipX / clipW, 0.0001f)
            assertEquals("Face $index vertical center", 0f, clipY / clipW, 0.0001f)
        }
    }

    @Test
    fun rejectsInvalidNearFarAndNonFiniteLightPosition() {
        val origin = Vector3(0f, 0f, 0f)
        assertNull(PointShadowMath.viewProjections(
            PointShadowMath.Settings(origin, nearPlane = 0f, farPlane = 10f)
        ))
        assertNull(PointShadowMath.viewProjections(
            PointShadowMath.Settings(origin, nearPlane = 2f, farPlane = 2f)
        ))
        assertNull(PointShadowMath.viewProjections(
            PointShadowMath.Settings(Vector3(Float.NaN, 0f, 0f))
        ))
    }
}
