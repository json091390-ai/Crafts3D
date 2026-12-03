package com.crafts3d.ph.input

import com.crafts3d.ph.engine.TransformMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraGestureRoutingTest {
    @Test
    fun emptyViewportDragOrbitsInEveryTransformMode() {
        listOf(
            TransformMode.SELECT,
            TransformMode.MOVE,
            TransformMode.ROTATE,
            TransformMode.SCALE
        ).forEach { mode ->
            assertTrue("$mode should orbit when the drag misses the Gizmo", shouldOrbitSingleFingerDrag(mode, false))
        }
    }

    @Test
    fun draggingAnActiveGizmoHandleDoesNotOrbit() {
        listOf(
            TransformMode.MOVE,
            TransformMode.ROTATE,
            TransformMode.SCALE
        ).forEach { mode ->
            assertFalse("$mode should keep the drag for the Gizmo", shouldOrbitSingleFingerDrag(mode, true))
        }
    }

    @Test
    fun selectModeAlwaysUsesCameraOrbit() {
        assertTrue(shouldOrbitSingleFingerDrag(TransformMode.SELECT, true))
    }
}
