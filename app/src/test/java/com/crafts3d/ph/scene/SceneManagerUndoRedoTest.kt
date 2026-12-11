package com.crafts3d.ph.scene

import com.crafts3d.ph.animation.AnimationEngine
import com.crafts3d.ph.animation.AnimationFrameRange
import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.BezierPathPoint
import com.crafts3d.ph.animation.PathMotionProjectData
import com.crafts3d.ph.animation.PathMotionProjectStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SceneManagerUndoRedoTest {
    @Test
    fun objectCreationTransformUndoAndRedoRestoreCompleteSceneState() {
        val scene = SceneManager()
        val original = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)

        assertTrue(scene.addObject(original))
        assertTrue(scene.canUndo())
        assertTrue(scene.undo())
        assertNull(scene.getObject(original.id))
        assertTrue(scene.canRedo())

        assertTrue(scene.redo())
        assertEquals(original.id, scene.getObject(original.id)?.id)

        val changed = Transform3D(position = Vector3(3f, 2f, 1f))
        assertTrue(scene.updateTransform(original.id, changed))
        assertTrue(scene.undo())
        assertEquals(Transform3D(), scene.getObject(original.id)?.transform)
        assertTrue(scene.redo())
        assertEquals(changed, scene.getObject(original.id)?.transform)
    }

    @Test
    fun pointerMoveUpdatesInsideOneBatchBecomeOneUndoStep() {
        val scene = SceneManager()
        val item = SceneObject(name = "Move Me", type = SceneObjectType.OBJECT)
        assertTrue(scene.addObject(item))

        scene.beginUndoBatch()
        assertTrue(scene.updateTransform(item.id, Transform3D(position = Vector3(1f, 0f, 0f))))
        assertTrue(scene.updateTransform(item.id, Transform3D(position = Vector3(2f, 0f, 0f))))
        assertTrue(scene.updateTransform(item.id, Transform3D(position = Vector3(3f, 0f, 0f))))
        scene.endUndoBatch()

        assertEquals(Vector3(3f, 0f, 0f), scene.getObject(item.id)?.transform?.position)
        assertTrue(scene.undo())
        assertEquals(Transform3D(), scene.getObject(item.id)?.transform)
        assertTrue(scene.undo())
        assertNull(scene.getObject(item.id))
        assertFalse(scene.undo())
    }

    @Test
    fun newEditAfterUndoInvalidatesRedoHistory() {
        val scene = SceneManager()
        val item = SceneObject(name = "Branch", type = SceneObjectType.OBJECT)
        assertTrue(scene.addObject(item))
        assertTrue(scene.updateTransform(item.id, Transform3D(position = Vector3(1f, 0f, 0f))))
        assertTrue(scene.undo())
        assertTrue(scene.canRedo())

        assertTrue(scene.updateTransform(item.id, Transform3D(position = Vector3(0f, 2f, 0f))))
        assertFalse(scene.canRedo())
        assertFalse(scene.redo())
    }

    @Test
    fun transientPlaybackPoseChangesDoNotCreateUndoEntries() {
        val scene = SceneManager()
        val item = SceneObject(name = "Playback Target", type = SceneObjectType.OBJECT)
        assertTrue(scene.addObject(item))
        assertTrue(scene.updateTransform(item.id, Transform3D(position = Vector3(1f, 0f, 0f))))

        val revisionBeforePlayback = scene.shadowRevision()
        scene.withoutHistoryRecording {
            assertTrue(scene.updateTransform(item.id, Transform3D(position = Vector3(8f, 0f, 0f))))
        }

        assertTrue(scene.shadowRevision() > revisionBeforePlayback)
        assertEquals(Vector3(8f, 0f, 0f), scene.getObject(item.id)?.transform?.position)
        assertTrue(scene.undo())
        assertEquals(Transform3D(), scene.getObject(item.id)?.transform)
    }

    @Test
    fun pathMotionEditsAreUndoableWithTheScene() {
        val pathStore = PathMotionProjectStore()
        val scene = SceneManager(pathMotionStore = pathStore)
        val edited = PathMotionProjectData(
            paths = listOf(
                BezierMotionPath(
                    name = "Route",
                    points = listOf(
                        BezierPathPoint(Vector3(0f, 0f, 0f)),
                        BezierPathPoint(Vector3(5f, 0f, 0f))
                    )
                )
            )
        )

        assertTrue(pathStore.restore(edited, emptySet()))
        assertEquals(1, pathStore.snapshot().paths.size)
        assertTrue(scene.undo())
        assertTrue(pathStore.snapshot().paths.isEmpty())
        assertTrue(scene.redo())
        assertEquals("Route", pathStore.snapshot().paths.single().name)
    }

    @Test
    fun lightAndAnimationDataParticipateInTheSameGlobalHistory() {
        val lights = LightManager()
        val animation = AnimationEngine()
        val scene = SceneManager(lights, animation)
        val item = SceneObject(name = "Animated Shape", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(item))

        animation.ensureState("Main", AnimationFrameRange(0, 20))
        lights.addLight(LightType.POINT, "Point Light")
        assertTrue(animation.addKeyframe("Main", item.id, 0, Transform3D()))
        assertEquals(1, lights.allLights().size)
        assertEquals(1, animation.snapshots().single().tracks.size)

        assertTrue(scene.undo())
        assertTrue(animation.snapshots().single().tracks.isEmpty())

        assertTrue(scene.undo())
        assertTrue(lights.allLights().isEmpty())

        assertTrue(scene.redo())
        assertEquals(1, lights.allLights().size)
    }
}
