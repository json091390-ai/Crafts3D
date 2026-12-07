package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test

class AnimationStateLibraryTest {
    private fun state(id: String, name: String = id) = AnimationState(id = id, name = name)

    @Test fun addAndSelectKeepStableIdentity() {
        val a = state("a")
        val b = state("b")
        val library = AnimationStateLibrary(listOf(a)).add(b)
        assertEquals(listOf("a", "b"), library.states.map { it.id })
        assertEquals("b", library.activeStateId)
        assertEquals("a", library.select("a").activeStateId)
    }

    @Test fun updatePreservesOrderAndCannotChangeId() {
        val library = AnimationStateLibrary(listOf(state("a"), state("b")), "b")
            .update("a") { it.copy(name = "Intro") }
        assertEquals(listOf("Intro", "b"), library.states.map { it.name })
        assertEquals("b", library.activeStateId)
        assertThrows(IllegalArgumentException::class.java) {
            library.update("a") { it.copy(id = "changed") }
        }
    }

    @Test fun deleteSelectsNeighborAndSupportsEmptyLibrary() {
        val library = AnimationStateLibrary(listOf(state("a"), state("b"), state("c")), "b")
        val afterDelete = library.delete("b")
        assertEquals(listOf("a", "c"), afterDelete.states.map { it.id })
        assertEquals("c", afterDelete.activeStateId)
        val empty = AnimationStateLibrary(listOf(state("only"))).delete("only")
        assertTrue(empty.states.isEmpty())
        assertNull(empty.activeStateId)
    }

    @Test fun moveChangesContinuationOrderButPreservesSelection() {
        val library = AnimationStateLibrary(listOf(state("a"), state("b"), state("c")), "b")
            .move("c", 0)
        assertEquals(listOf("c", "a", "b"), library.states.map { it.id })
        assertEquals("b", library.activeStateId)
    }

    @Test fun continuePoseUsesEndPoseOfEveryPrecedingState() {
        val base = Transform3D()
        val first = AnimationState(
            id = "first", name = "First", startFrame = 1, endFrame = 2,
            initialPose = mapOf("cube" to base),
            tracks = listOf(AnimationTrack("cube", AnimationChannel.POSITION, listOf(
                AnimationKeyframe(2, Vector3(8f, 0f, 0f))
            )))
        )
        val second = AnimationState(
            id = "second", name = "Second", startFrame = 3, endFrame = 4,
            initialPose = mapOf("cube" to base),
            tracks = listOf(AnimationTrack("cube", AnimationChannel.POSITION, listOf(
                AnimationKeyframe(3, Vector3(10f, 0f, 0f))
            )))
        )
        val pose = AnimationStateLibrary(listOf(first, second)).evaluate("second", 3.0)
        assertEquals(10f, pose.getValue("cube").position.x, 0.001f)
    }

    @Test fun independentStateIgnoresPreviousStatePose() {
        val first = AnimationState(
            id = "first", name = "First",
            initialPose = mapOf("cube" to Transform3D(position = Vector3(8f, 0f, 0f)))
        )
        val second = AnimationState(
            id = "second", name = "Second", mode = AnimationStateMode.INDEPENDENT,
            initialPose = mapOf("cube" to Transform3D(position = Vector3(2f, 0f, 0f)))
        )
        val pose = AnimationStateLibrary(listOf(first, second)).evaluate("second", 1.0)
        assertEquals(2f, pose.getValue("cube").position.x, 0.001f)
    }

    @Test fun duplicateIdsAndInvalidSelectionAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            AnimationStateLibrary(listOf(state("same"), state("same")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AnimationStateLibrary(listOf(state("a")), "missing")
        }
    }
}
