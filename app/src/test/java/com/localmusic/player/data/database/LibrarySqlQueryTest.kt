package com.localmusic.player.data.database

import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.LibraryQuery
import org.junit.Assert.assertEquals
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
}
