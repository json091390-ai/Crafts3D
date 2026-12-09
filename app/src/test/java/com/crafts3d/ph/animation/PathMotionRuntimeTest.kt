package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.CameraPerspectiveState
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PathMotionRuntimeTest {
    private fun path(id: String, endX: Float = 10f) = BezierMotionPath(
        id = id,
        name = id,
        points = listOf(
            BezierPathPoint(Vector3(0f, 0f, 0f)),
            BezierPathPoint(Vector3(endX, 0f, 0f))
        )
    )

    @Test
    fun timelineFrameMovesAttachedFpvCameraAndUpdatesLookTarget() {
        val scene = SceneManager()
        val camera = scene.addCamera()!!
        val motionPath = path("path-a")
        val attachment = PathMotionAttachment(
            cameraId = camera.id,
            pathId = motionPath.id,
            startFrame = 0,
            endFrame = 10,
            lookAhead = true,
            lookAheadDistance = 2f
        )
        val store = PathMotionProjectStore(PathMotionProjectData(listOf(motionPath), listOf(attachment)))
        val runtime = PathMotionRuntime(scene, store)

        assertEquals(1, runtime.applyFrame(5))
        val world = scene.worldTransform(camera.id)!!
        val perspective = scene.getObject(camera.id)!!.cameraPerspective!!

        assertEquals(5f, world.position.x, 0.001f)
        assertEquals(0f, world.position.y, 0.001f)
        assertTrue(perspective.target.x > world.position.x)
        assertEquals(perspective.distance, distance(world.position, perspective.target), 0.001f)
    }

    @Test
    fun multipleFpvCamerasFollowTheirOwnPathsIndependently() {
        val scene = SceneManager()
        val first = scene.addCamera()!!
        val second = scene.addCamera()!!
        val firstPath = path("first", 10f)
        val secondPath = path("second", 20f).copy(
            points = listOf(
                BezierPathPoint(Vector3(0f, 0f, 5f)),
                BezierPathPoint(Vector3(20f, 0f, 5f))
            )
        )
        val attachments = listOf(
            PathMotionAttachment(first.id, firstPath.id, startFrame = 0, endFrame = 10),
            PathMotionAttachment(second.id, secondPath.id, startFrame = 0, endFrame = 20)
        )
        val runtime = PathMotionRuntime(
            scene,
            PathMotionProjectStore(PathMotionProjectData(listOf(firstPath, secondPath), attachments))
        )

        assertEquals(2, runtime.applyFrame(5))
        assertEquals(5f, scene.worldTransform(first.id)!!.position.x, 0.001f)
        assertEquals(5f, scene.worldTransform(second.id)!!.position.x, 0.001f)
        assertNotEquals(
            scene.getObject(first.id)!!.cameraPerspective!!.target,
            scene.getObject(second.id)!!.cameraPerspective!!.target
        )
    }

    @Test
    fun rotationOffsetChangesFpvLookDirection() {
        val scene = SceneManager()
        val camera = scene.addCamera()!!
        val motionPath = path("turn")
        val attachment = PathMotionAttachment(
            cameraId = camera.id,
            pathId = motionPath.id,
            startFrame = 0,
            endFrame = 10,
            rotationOffset = Vector3(0f, 90f, 0f)
        )
        val runtime = PathMotionRuntime(
            scene,
            PathMotionProjectStore(PathMotionProjectData(listOf(motionPath), listOf(attachment)))
        )

        assertEquals(1, runtime.applyFrame(5))
        val world = scene.worldTransform(camera.id)!!.position
        val target = scene.getObject(camera.id)!!.cameraPerspective!!.target
        assertTrue(target.z < world.z - 1f)
        assertEquals(world.x, target.x, 0.001f)
    }

    @Test
    fun shapesAndCharactersFollowIndependentPathsByRootTransform() {
        val scene = SceneManager()
        val shape = SceneObject(name = "Path Shape", type = SceneObjectType.SHAPE)
        val character = SceneObject(name = "Path Character", type = SceneObjectType.CHARACTER)
        assertTrue(scene.addObject(shape))
        assertTrue(scene.addObject(character))
        val shapePath = path("shape-path", 10f)
        val characterPath = path("character-path", 20f).copy(
            points = listOf(
                BezierPathPoint(Vector3(0f, 3f, 0f)),
                BezierPathPoint(Vector3(0f, 3f, -20f))
            )
        )
        val data = PathMotionProjectData(
            paths = listOf(shapePath, characterPath),
            attachments = listOf(
                PathMotionAttachment(shape.id, shapePath.id, startFrame = 0, endFrame = 10),
                PathMotionAttachment(character.id, characterPath.id, startFrame = 0, endFrame = 10)
            )
        )
        assertTrue(data.isValid(setOf(shape.id, character.id)))
        val runtime = PathMotionRuntime(scene, PathMotionProjectStore(data))

        assertEquals(2, runtime.applyFrame(5))
        assertEquals(5f, scene.worldTransform(shape.id)!!.position.x, 0.001f)
        assertEquals(3f, scene.worldTransform(character.id)!!.position.y, 0.001f)
        assertEquals(-10f, scene.worldTransform(character.id)!!.position.z, 0.001f)
    }

    @Test
    fun internalPerspectiveCameraIsNeverMovedByPathRuntime() {
        val scene = SceneManager()
        val internalCamera = scene.ensureDefaultCamera()
        val before = scene.worldTransform(internalCamera.id)!!
        val motionPath = path("should-not-apply")
        val attachment = PathMotionAttachment(
            cameraId = CameraPerspectiveState.DEFAULT_CAMERA_ID,
            pathId = motionPath.id
        )
        val runtime = PathMotionRuntime(
            scene,
            PathMotionProjectStore(PathMotionProjectData(listOf(motionPath), listOf(attachment)))
        )

        assertEquals(0, runtime.applyFrame(50))
        assertEquals(before, scene.worldTransform(internalCamera.id))
    }

    @Test
    fun selfOwnedPathUsesStableBindTransformAcrossPlaybackAndScrubbing() {
        val scene = SceneManager()
        val target = SceneObject(
            name = "Path Owner and Target",
            type = SceneObjectType.SHAPE,
            transform = com.crafts3d.ph.scene.Transform3D(position = Vector3(100f, 0f, 0f))
        )
        assertTrue(scene.addObject(target))
        val localPath = path("self-owned", 10f).copy(parentObjectId = target.id)
        val attachment = PathMotionAttachment(
            cameraId = target.id,
            pathId = localPath.id,
            startFrame = 0,
            endFrame = 10
        )
        val runtime = PathMotionRuntime(
            scene,
            PathMotionProjectStore(PathMotionProjectData(listOf(localPath), listOf(attachment)))
        )

        assertEquals(1, runtime.applyFrame(5))
        assertEquals(105f, scene.worldTransform(target.id)!!.position.x, 0.001f)

        assertEquals(1, runtime.applyFrame(8))
        assertEquals(108f, scene.worldTransform(target.id)!!.position.x, 0.001f)

        // Scrubbing backward must evaluate against the same bind transform,
        // not against the target's last animated position.
        assertEquals(1, runtime.applyFrame(5))
        assertEquals(105f, scene.worldTransform(target.id)!!.position.x, 0.001f)
    }

    @Test
    fun characterGroundContactOffsetAdjustsVerticalPathPosition() {
        val scene = SceneManager()
        val character = SceneObject(name = "Grounded Character", type = SceneObjectType.CHARACTER)
        assertTrue(scene.addObject(character))
        val motionPath = path("ground-contact").copy(
            points = listOf(
                BezierPathPoint(Vector3(0f, 2f, 0f)),
                BezierPathPoint(Vector3(0f, 2f, -10f))
            )
        )
        val attachment = PathMotionAttachment(
            cameraId = character.id,
            pathId = motionPath.id,
            startFrame = 0,
            endFrame = 10,
            groundContactOffset = -1.25f
        )
        val runtime = PathMotionRuntime(
            scene,
            PathMotionProjectStore(PathMotionProjectData(listOf(motionPath), listOf(attachment)))
        )

        assertEquals(1, runtime.applyFrame(5))
        assertEquals(0.75f, scene.worldTransform(character.id)!!.position.y, 0.001f)
    }

    private fun distance(a: Vector3, b: Vector3): Float {
        val x = a.x - b.x
        val y = a.y - b.y
        val z = a.z - b.z
        return kotlin.math.sqrt(x * x + y * y + z * z)
    }
}
