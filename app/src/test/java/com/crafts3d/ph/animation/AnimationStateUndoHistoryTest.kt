package com.crafts3d.ph.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationStateUndoHistoryTest {
    private fun state(id: String, name: String = id) =
        AnimationState(id = id, name = name, startFrame = 1, endFrame = 24)

    @Test
    fun undoAndRedoRestoreExactStateLibrarySnapshots() {
        val first = AnimationStateLibrary(listOf(state("a")))
        val second = first.add(state("b"))
        val history = AnimationStateUndoHistory(first)

        assertTrue(history.record(second))
        assertEquals(second.states, history.currentLibrary.states)
        assertEquals(first.states, history.undo()?.states)
        assertEquals(second.states, history.redo()?.states)
    }

    @Test
    fun undoRestoresStateEditsAndSelection() {
        val first = AnimationStateLibrary(listOf(state("a"), state("b")), "a")
        val changed = first.update("a") { it.copy(name = "Renamed") }.select("b")
        val history = AnimationStateUndoHistory(first)

        history.record(changed)
        val restored = history.undo()!!
        assertEquals("a", restored.activeStateId)
        assertEquals("a", restored.states.first().name)
    }

    @Test
    fun newEditAfterUndoClearsRedoBranch() {
        val first = AnimationStateLibrary(listOf(state("a")))
        val second = first.add(state("b"))
        val alternate = first.add(state("c"))
        val history = AnimationStateUndoHistory(first)

        history.record(second)
        history.undo()
        history.record(alternate)

        assertFalse(history.canRedo)
        assertEquals(listOf("a", "c"), history.currentLibrary.states.map { it.id })
    }

    @Test
    fun identicalSnapshotsAreIgnored() {
        val library = AnimationStateLibrary(listOf(state("a")))
        val history = AnimationStateUndoHistory(library)

        assertFalse(history.record(AnimationStateLibrary(library.states, library.activeStateId)))
        assertEquals(0, history.undoCount)
    }

    @Test
    fun historyIsBoundedAndResetClearsBothStacks() {
        val first = AnimationStateLibrary(listOf(state("0")))
        val history = AnimationStateUndoHistory(first, maxEntries = 2)
        history.record(first.add(state("1")))
        history.record(first.add(state("1")).add(state("2")))
        history.record(first.add(state("1")).add(state("2")).add(state("3")))

        assertEquals(2, history.undoCount)
        history.undo()
        history.reset(first)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertEquals(first.states, history.currentLibrary.states)
    }
}
