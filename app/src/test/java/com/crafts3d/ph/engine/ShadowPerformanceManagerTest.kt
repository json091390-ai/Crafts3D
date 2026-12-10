package com.crafts3d.ph.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShadowPerformanceManagerTest {
    @Test
    fun unchangedSignatureReusesCompletedShadowMap() {
        val manager = ShadowPerformanceManager()
        val signature = listOf(1L, 2L, 3L)
        assertTrue(manager.needsRender(ShadowPassKind.POINT, signature))
        manager.markRendered(ShadowPassKind.POINT, signature)
        assertFalse(manager.needsRender(ShadowPassKind.POINT, signature))
    }

    @Test
    fun changedSceneOrLightRevisionInvalidatesSignature() {
        val manager = ShadowPerformanceManager()
        val signature = listOf(10L, 20L, 30L)
        manager.markRendered(ShadowPassKind.DIRECTIONAL, signature)
        assertTrue(manager.needsRender(ShadowPassKind.DIRECTIONAL, listOf(11L, 20L, 30L)))
    }

    @Test
    fun contextResetInvalidatesAllPasses() {
        val manager = ShadowPerformanceManager()
        val signature = listOf(1L, 2L)
        ShadowPassKind.values().forEach { manager.markRendered(it, signature) }
        manager.invalidateAll()
        ShadowPassKind.values().forEach { assertTrue(manager.needsRender(it, signature)) }
    }
}
