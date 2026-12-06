package com.crafts3d.ph.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationClipLibraryTest {
    private fun clip(id: String, name: String = id) = AnimationClip(id = id, name = name)

    @Test
    fun addAndSelectKeepAllClipsAndTrackActiveId() {
        val first = clip("one")
        val second = clip("two")
        val library = AnimationClipLibrary().add(first).add(second)

        assertEquals(listOf("one", "two"), library.clips.map { it.id })
        assertEquals("two", library.activeClipId)
        assertEquals(first, library.select("one").activeClip)
        assertEquals("two", library.activeClipId)
    }

    @Test
    fun addWithoutSelectingPreservesCurrentSelection() {
        val library = AnimationClipLibrary(listOf(clip("one")))
            .add(clip("two"), select = false)

        assertEquals("one", library.activeClipId)
        assertEquals(2, library.clips.size)
    }

    @Test
    fun renameAndUpdatePreserveOtherClipsAndStableIds() {
        val library = AnimationClipLibrary(listOf(clip("one"), clip("two")))
        val renamed = library.rename("one", "Walk")
        val updated = renamed.update("two") { it.copy(endFrame = 48) }

        assertEquals("Walk", updated.clips[0].name)
        assertEquals(48, updated.clips[1].endFrame)
        assertEquals(listOf("one", "two"), updated.clips.map { it.id })
        assertEquals("one", library.clips[0].name)
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateIdsAreRejectedWhenConstructingLibrary() {
        AnimationClipLibrary(listOf(clip("same"), clip("same")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun addingDuplicateIdIsRejected() {
        AnimationClipLibrary(listOf(clip("same"))).add(clip("same"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun activeIdMustBelongToCollection() {
        AnimationClipLibrary(listOf(clip("one")), "missing")
    }

    @Test(expected = IllegalArgumentException::class)
    fun updateCannotChangeClipId() {
        AnimationClipLibrary(listOf(clip("one"))).update("one") { it.copy(id = "other") }
    }

    @Test
    fun deletingActiveClipSelectsNextAtSamePosition() {
        val library = AnimationClipLibrary(listOf(clip("one"), clip("two"), clip("three")))
            .select("two")
        val updated = library.delete("two")

        assertEquals(listOf("one", "three"), updated.clips.map { it.id })
        assertEquals("three", updated.activeClipId)
        assertEquals("two", library.activeClipId)
    }

    @Test
    fun deletingLastClipSelectsPreviousAndDeletingOnlyClipEmptiesLibrary() {
        val library = AnimationClipLibrary(listOf(clip("one"), clip("two"))).select("two")
        val updated = library.delete("two")
        val empty = updated.delete("one")

        assertEquals("one", updated.activeClipId)
        assertTrue(empty.clips.isEmpty())
        assertNull(empty.activeClipId)
        assertNull(empty.activeClip)
    }

    @Test
    fun deletingInactiveClipKeepsActiveSelection() {
        val library = AnimationClipLibrary(listOf(clip("one"), clip("two"))).select("two")
        assertEquals("two", library.delete("one").activeClipId)
    }

    @Test
    fun collectionCopiesInputListAndKeepsClipIdsStable() {
        val mutable = mutableListOf(clip("one"))
        val library = AnimationClipLibrary(mutable)
        mutable += clip("two")

        assertEquals(1, library.clips.size)
        assertNotEquals("two", library.activeClipId)
    }
}
