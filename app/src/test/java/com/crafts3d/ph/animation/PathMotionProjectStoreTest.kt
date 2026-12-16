package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PathMotionProjectStoreTest {
    private fun path(id: String) = BezierMotionPath(
        id = id,
        name = id,
        points = listOf(
            BezierPathPoint(Vector3(0f, 0f, 0f)),
            BezierPathPoint(Vector3(5f, 0f, 0f))
        )
    )

    @Test
    fun restoresCompletePayloadForMultipleIndependentFpvCameras() {
        val first = path("path-a")
        val second = path("path-b")
        val data = PathMotionProjectData(
            paths = listOf(first, second),
            attachments = listOf(
                PathMotionAttachment("fpv-a", first.id),
                PathMotionAttachment("fpv-b", second.id, reverse = true)
            )
        )
        val store = PathMotionProjectStore()

        assertTrue(store.canRestore(data, setOf("fpv-a", "fpv-b")))
        assertTrue(store.restore(data, setOf("fpv-a", "fpv-b")))
        assertEquals(data, store.snapshot())
    }

    @Test
    fun rejectsInternalPerspectiveCameraAndMissingCameraReferences() {
        val path = path("path-a")
        val store = PathMotionProjectStore()
        val data = PathMotionProjectData(
            paths = listOf(path),
            attachments = listOf(PathMotionAttachment("internal-camera", path.id))
        )

        assertFalse(store.canRestore(data, emptySet()))
        assertFalse(store.restore(data, emptySet()))
        assertTrue(store.snapshot().paths.isEmpty())
    }

    @Test
    fun failedRestoreLeavesPreviouslyLoadedProjectDataUntouched() {
        val path = path("path-a")
        val original = PathMotionProjectData(
            paths = listOf(path),
            attachments = listOf(PathMotionAttachment("fpv-a", path.id))
        )
        val store = PathMotionProjectStore()
        assertTrue(store.restore(original, setOf("fpv-a")))

        val invalid = original.copy(
            attachments = listOf(PathMotionAttachment("missing-camera", path.id))
        )
        assertFalse(store.restore(invalid, setOf("fpv-a")))
        assertEquals(original, store.snapshot())
    }

    @Test
    fun restoringEmptyLegacyPayloadClearsPreviousPathMotionState() {
        val path = path("path-a")
        val store = PathMotionProjectStore(
            PathMotionProjectData(listOf(path), listOf(PathMotionAttachment("fpv-a", path.id)))
        )

        assertTrue(store.restore(PathMotionProjectData(), emptySet()))
        assertEquals(PathMotionProjectData(), store.snapshot())
    }
}
