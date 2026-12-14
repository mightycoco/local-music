package com.localmusic.player.data.database

import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.LibraryQuery
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySqlQueryTest {
    @Test fun staleBrowseValueDoesNotChangeAnyNonFacetQuery() {
        val facets = setOf(LibraryFilter.Artists, LibraryFilter.Albums, LibraryFilter.Genres, LibraryFilter.Folders)
        LibraryFilter.entries.filterNot(facets::contains).forEach { filter ->
            val current = LibraryQuery(filter = filter, searchQuery = "song")
            val expected = current.toSqlQuery(includeWindow = false)
            val stale = current.copy(browseValue = "Previous artist").toSqlQuery(includeWindow = false)
            assertEquals(filter.name, expected.sql, stale.sql)
            assertEquals(filter.name, expected.argCount, stale.argCount)
        }
    }

    @Test fun selectedFacetStillProducesItsColumnPredicate() {
        mapOf(
            LibraryFilter.Artists to "artist",
            LibraryFilter.Albums to "album",
            LibraryFilter.Genres to "genre",
            LibraryFilter.Folders to "folderName"
        ).forEach { (filter, column) ->
            val query = LibraryQuery(filter = filter, browseValue = " Selected value ")
                .toSqlQuery(includeWindow = false)
            assertTrue(query.sql, query.sql.contains("WHERE $column COLLATE NOCASE = ?"))
            assertEquals(1, query.argCount)
        }
    }

    @Test fun blankFacetValueDoesNotAddAnEmptyPredicate() {
        val query = LibraryQuery(filter = LibraryFilter.Artists, browseValue = " ")
        assertEquals(query.copy(browseValue = null).toSqlQuery().sql, query.toSqlQuery().sql)
        assertEquals(2, query.toSqlQuery().argCount)
    }

    @Test fun adjacencyIgnoresPagingWindowsAndUsesTheSameDeterministicOrder() {
        SortOrder.entries.forEach { order ->
            val query = LibraryQuery(sortOrder = order, offset = 400, limit = 1)
            val pagingOrder = query.toSqlQuery(includeWindow = false).sql.substringAfterLast(" ORDER BY ")
            val forward = query.toAdjacentSongQueries(null, forward = true).single().sql
            val backward = query.toAdjacentSongQueries(null, forward = false).single().sql
            assertTrue(forward, forward.endsWith("ORDER BY $pagingOrder LIMIT 1"))
            assertFalse(forward, "OFFSET" in forward)
            assertFalse(backward, "OFFSET" in backward)
            assertTrue(pagingOrder, pagingOrder.endsWith("id COLLATE BINARY ASC"))
            val reversed = pagingOrder.split(", ").joinToString(", ") {
                if (it.endsWith(" ASC")) it.removeSuffix(" ASC") + " DESC"
                else it.removeSuffix(" DESC") + " ASC"
            }
            assertTrue(backward, backward.endsWith("ORDER BY $reversed LIMIT 1"))
        }
    }

    @Test fun adjacencyBindsIdsSearchAndSortValuesAsData() {
        val unsafe = "name'; DROP TABLE songs; --"
        val query = LibraryQuery(filter = LibraryFilter.Artists, browseValue = unsafe, searchQuery = unsafe, sortOrder = SortOrder.Name)
        val current = Song(unsafe, title = unsafe, artist = unsafe, album = "Album", durationMillis = 1,
            dateAddedEpochSeconds = 1, folderName = "Folder", uri = "content://song")
        (listOf(query.toCurrentSongQuery(unsafe, 0)) + query.toAdjacentSongQueries(current, true)).forEach { sqlQuery ->
            assertFalse(sqlQuery.sql, unsafe in sqlQuery.sql)
            assertTrue(sqlQuery.argCount > 0)
            assertTrue(sqlQuery.sql.endsWith("LIMIT 1"))
        }
    }
}
