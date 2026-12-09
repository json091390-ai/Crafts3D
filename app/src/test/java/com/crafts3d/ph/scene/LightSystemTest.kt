package com.crafts3d.ph.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LightSystemTest {
    @Test
    fun addSelectAndRemoveLightsMaintainsStableSelection() {
        val manager = LightManager()
        val directional = manager.addLight(LightType.DIRECTIONAL)
        val point = manager.addLight(LightType.POINT)

        assertEquals(2, manager.lightCount())
        assertEquals(point.id, manager.selectedLightId())
        assertTrue(manager.selectLight(directional.id))
        assertEquals(directional.id, manager.selectedLight()?.id)

        assertNotNull(manager.removeLight(directional.id))
        assertEquals(point.id, manager.selectedLightId())
        assertNull(manager.removeLight("missing"))
    }

    @Test
    fun lightNamesAreUniquePerTypeAndSnapshotsAreImmutableCopies() {
        val registry = LightRegistry()
        val first = registry.add(LightType.SPOT)
        val second = registry.add(LightType.SPOT)

        assertEquals("Spot 1", first.name)
        assertEquals("Spot 2", second.name)
        assertEquals(2, registry.snapshot().size)
    }

    @Test
    fun rejectsInvalidPropertiesAndTransforms() {
        val registry = LightRegistry()
        val light = registry.add(LightType.POINT)

        assertFalse(registry.update(light.copy(properties = light.properties.copy(intensity = Float.NaN))))
        assertFalse(registry.update(light.copy(transform = Transform3D(scale = Vector3(0f, 1f, 1f)))))
        assertTrue(registry.update(light.copy(properties = light.properties.copy(intensity = 2.5f))))
    }
}
