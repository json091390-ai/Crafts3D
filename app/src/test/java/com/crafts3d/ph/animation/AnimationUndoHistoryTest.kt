package com.crafts3d.ph.animation

import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationUndoHistoryTest {
    private fun clip(name: String, frame: Int = 1) = AnimationClip(
        id = "test-$name",
        name = name,
        endFrame = 24,
        tracks = listOf(
            AnimationTrack(
                objectId = "cube",
                channel = AnimationChannel.POSITION,
                keyframes = listOf(AnimationKeyframe(frame, Vector3(frame.toFloat(), 0f, 0f)))
            )
        )
    )

    @Test
    fun undoAndRedoRestoreExactImmutableClipSnapshots() {
        val original = clip("Walk")
        val edited = original.copy(name = "Run")
        val history = AnimationUndoHistory(original)

        assertTrue(history.record(edited))
        assertEquals(edited, history.currentClip)
        assertEquals(original, history.undo())
        assertTrue(history.canRedo)
        assertEquals(edited, history.redo())
        assertFalse(history.canRedo)
    }

    @Test
    fun newEditAfterUndoClearsRedoBranch() {
        val first = clip("First")
        val second = first.copy(name = "Second")
        val alternate = first.copy(name = "Alternate")
        val history = AnimationUndoHistory(first)

        history.record(second)
        assertEquals(first, history.undo())
        history.record(alternate)

        assertFalse(history.canRedo)
        assertEquals(alternate, history.currentClip)
    }

    @Test
    fun identicalSnapshotDoesNotCreateHistoryEntry() {
        val original = clip("Walk")
        val history = AnimationUndoHistory(original)

        assertFalse(history.record(original.copy()))
        assertFalse(history.canUndo)
        assertEquals(0, history.undoCount)
    }

    @Test
    fun historyIsBoundedToConfiguredEntryCount() {
        val history = AnimationUndoHistory(clip("0"), maxEntries = 2)
        history.record(clip("1"))
        history.record(clip("2"))
        history.record(clip("3"))

        assertEquals(2, history.undoCount)
        assertEquals(clip("2"), history.undo())
        assertEquals(clip("1"), history.undo())
        assertFalse(history.canUndo)
    }

    @Test
    fun nullableSnapshotsAllowUndoingClipCreationAndDeletion() {
        val history = AnimationUndoHistory()
        val created = clip("Created")

        history.record(created)
        assertNull(history.undo())
        assertEquals(created, history.redo())

        history.record(null)
        assertEquals(null, history.currentClip)
        assertEquals(created, history.undo())
    }

    @Test
    fun resetClearsBothStacksAndSetsNewCurrentClip() {
        val first = clip("First")
        val second = clip("Second")
        val history = AnimationUndoHistory(first)
        history.record(second)
        history.undo()

        history.reset(second)

        assertEquals(second, history.currentClip)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }
}
