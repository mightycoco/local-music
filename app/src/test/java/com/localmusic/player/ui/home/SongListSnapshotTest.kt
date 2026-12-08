package com.localmusic.player.ui.home

import androidx.paging.ItemSnapshotList
import org.junit.Assert.*
import org.junit.Test

class SongListSnapshotTest {
    @Test fun artworkWindowUsesTheReplacementSnapshotSizeWhenPagingShrinks() {
        val original = ItemSnapshotList(0, 0, List(100) { "old-$it" })
        val replacement = ItemSnapshotList(0, 0, listOf("new-0", "new-1"))
        val visibleIndices = (0..7).toList()

        // The former effect combined the remembered count with a live Paging accessor.
        assertThrows(IndexOutOfBoundsException::class.java) {
            (0..15.coerceAtMost(original.lastIndex)).mapNotNull { replacement[it] }
        }
        assertEquals(listOf("new-0", "new-1"), artworkWindowItems(replacement, visibleIndices))
    }

    @Test fun emptyReplacementAndStaleScrollPositionsHaveNoArtworkCandidates() {
        assertTrue(artworkWindowItems(emptyList<String>(), listOf(40, 41)).isEmpty())
        assertTrue(artworkWindowItems(listOf("new-0", "new-1"), listOf(40, 41)).isEmpty())
    }

    @Test fun placeholdersAreSkippedAndLookaheadRemainsBounded() {
        val snapshot = ItemSnapshotList(2, 20, List(12) { "song-$it" })
        assertEquals((0..8).map { "song-$it" }, artworkWindowItems(snapshot, listOf(0, 1, 2)))
        assertEquals((0..6).map { "song-$it" }, artworkWindowItems(snapshot, emptyList()))
    }

    @Test fun staleRowIndicesDoNotTouchPagingButValidRowsStillSendAccessHints() {
        val accessed = mutableListOf<Int>()
        val access = { index: Int -> accessed += index; "song-$index" }
        assertNull(itemAtOrNull(-1, 2, access))
        assertNull(itemAtOrNull(2, 2, access))
        assertNull(itemAtOrNull(0, 0, access))
        assertTrue(accessed.isEmpty())
        assertEquals("song-1", itemAtOrNull(1, 2, access))
        assertEquals(listOf(1), accessed)
    }
}
