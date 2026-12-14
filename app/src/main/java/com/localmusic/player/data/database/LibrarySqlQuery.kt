package com.localmusic.player.data.database

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.LibraryQuery
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SortOrder

internal fun LibraryQuery.toSqlQuery(includeWindow: Boolean = true): SupportSQLiteQuery {
    val (selection, arguments) = selection(System.currentTimeMillis())
    val windowClause =
        if (includeWindow) {
            arguments += limit
            arguments += offset
            " LIMIT ? OFFSET ?"
        } else {
            ""
        }
    return SimpleSQLiteQuery(
        "SELECT $SONG_READ_COLUMNS FROM songs${selection.whereClause()} ORDER BY ${sortOrder.orderTerms().orderBy()}$windowClause",
        arguments.toTypedArray()
    )
}

internal fun LibraryQuery.toCurrentSongQuery(id: String, nowMillis: Long): SupportSQLiteQuery {
    val (selection, arguments) = selection(nowMillis)
    selection += "id = ?"
    arguments += id
    return SimpleSQLiteQuery(
        "SELECT $SONG_READ_COLUMNS FROM songs${selection.whereClause()} LIMIT 1",
        arguments.toTypedArray()
    )
}

internal fun LibraryQuery.toAdjacentSongQueries(
    current: Song?,
    forward: Boolean,
    nowMillis: Long = System.currentTimeMillis()
): List<SupportSQLiteQuery> {
    if (sortOrder == SortOrder.RecentlyPlayed && current != null) {
        val currentIsNull = current.lastPlayedEpochMillis == null
        if (forward != currentIsNull) {
            // NULL is last in the normal DESC order. Keep the two date groups separate
            // so SQLite can seek in its date index instead of sorting a multi-index OR.
            return listOf(
                adjacentSongQuery(current, forward, nowMillis, primaryIsNull = currentIsNull),
                adjacentSongQuery(null, forward, nowMillis, primaryIsNull = !currentIsNull)
            )
        }
    }
    return listOf(adjacentSongQuery(current, forward, nowMillis))
}

private fun LibraryQuery.adjacentSongQuery(
    current: Song?,
    forward: Boolean,
    nowMillis: Long,
    primaryIsNull: Boolean? = null
): SupportSQLiteQuery {
    val (selection, arguments) = selection(nowMillis)
    val order = sortOrder.orderTerms().let { terms ->
        if (primaryIsNull == false) listOf(terms.first().copy(nullable = false)) + terms.drop(1) else terms
    }
    if (primaryIsNull != null) {
        selection += "${order.first().expression} IS ${if (primaryIsNull) "" else "NOT "}NULL"
    }
    if (current != null) {
        // The inclusive leading bound lets SQLite seek into the ordering index before
        // resolving secondary keys. It excludes no row admitted by the strict comparison.
        val first = order.first()
        val firstValue = first.value(current)
        val ascending = first.ascending(forward)
        if (firstValue != null) {
            val comparison = "${first.expression} ${if (ascending) ">=" else "<="} ?"
            selection += if (first.nullable && !ascending) "($comparison OR ${first.expression} IS NULL)" else comparison
            arguments += firstValue
        } else if (!ascending) {
            selection += "${first.expression} IS NULL"
        }

        val alternatives = order.indices.mapNotNull { index ->
            if (index == 0 && primaryIsNull == true) return@mapNotNull null
            val term = order[index]
            val value = term.value(current)
            val after = term.ascending(forward)
            // SQLite sorts NULL before non-NULL for ASC, and after it for DESC.
            if (value == null && !after) return@mapNotNull null
            val equalPrefix = order.take(index).map { prefix ->
                val prefixValue = prefix.value(current)
                if (prefixValue == null) "${prefix.expression} IS NULL"
                else "${prefix.expression} = ?".also { arguments += prefixValue }
            }
            val comparison = if (value == null) "${term.expression} IS NOT NULL" else {
                arguments += value
                val comparison = "${term.expression} ${if (after) ">" else "<"} ?"
                if (term.nullable && !after) "($comparison OR ${term.expression} IS NULL)" else comparison
            }
            (equalPrefix + comparison).joinToString(prefix = "(", postfix = ")", separator = " AND ")
        }
        selection += alternatives.joinToString(prefix = "(", postfix = ")", separator = " OR ")
    }
    return SimpleSQLiteQuery(
        "SELECT $SONG_READ_COLUMNS FROM songs${selection.whereClause()} ORDER BY ${order.orderBy(forward)} LIMIT 1",
        arguments.toTypedArray()
    )
}

private fun LibraryQuery.selection(nowMillis: Long): Pair<MutableList<String>, MutableList<Any>> {
    val selection = mutableListOf<String>()
    val arguments = mutableListOf<Any>()
    filter.toSelection(selection, arguments, nowMillis)
    // Ignore a stale facet selection on non-facet filters. Query generation
    // must not throw while Paging creates a source during a screen transition.
    filter.browseColumn()?.let { column ->
        browseValue?.trim()?.takeIf(String::isNotEmpty)?.let { value ->
            selection += "$column COLLATE NOCASE = ?"
            arguments += value
        }
    }
    appendSearchSelection(searchQuery, selection, arguments)
    return selection to arguments
}

private fun List<String>.whereClause(): String =
    if (isEmpty()) "" else joinToString(prefix = " WHERE ", separator = " AND ")

private fun appendSearchSelection(
    searchQuery: String,
    selection: MutableList<String>,
    arguments: MutableList<Any>
) {
    searchQuery.trim().takeIf(String::isNotEmpty)?.let { query ->
        val searchExpression = "%$query%"
        selection +=
            "(" +
                    SEARCH_COLUMNS.joinToString(" OR ") { "$it LIKE ? COLLATE NOCASE" } +
                    ")"
        repeat(SEARCH_COLUMNS.size) { arguments += searchExpression }
    }
}

internal fun LibraryQuery.toFacetSqlQuery(): SupportSQLiteQuery {
    val column = requireNotNull(filter.browseColumn()) { "$filter does not support facets." }
    val selection = mutableListOf("TRIM($column) != ''")
    val arguments = mutableListOf<Any>()
    appendSearchSelection(searchQuery, selection, arguments)
    val whereClause = selection.joinToString(prefix = " WHERE ", separator = " AND ")
    return SimpleSQLiteQuery(
        "SELECT $column AS value, COUNT(*) AS songCount FROM songs$whereClause " +
                "GROUP BY $column COLLATE NOCASE ORDER BY $column COLLATE NOCASE ASC",
        arguments.toTypedArray()
    )
}

private fun LibraryFilter.toSelection(selection: MutableList<String>, arguments: MutableList<Any>, nowMillis: Long) {
    when (this) {
        LibraryFilter.AllSongs,
        LibraryFilter.Artists,
        LibraryFilter.Albums,
        LibraryFilter.Genres,
        LibraryFilter.Folders -> Unit

        LibraryFilter.Favourites -> selection += "isFavourite = 1"
        LibraryFilter.RecentlyAdded -> selection += "dateAddedEpochSeconds > 0"
        LibraryFilter.RecentlyPlayed -> selection += "lastPlayedEpochMillis IS NOT NULL"
        LibraryFilter.MostPlayed -> selection += "playCount > 0"
        LibraryFilter.NeverPlayed -> selection += "playCount = 0"
        LibraryFilter.LastThirtyDays -> {
            selection += "lastPlayedEpochMillis >= ?"
            arguments += nowMillis - THIRTY_DAYS_MILLIS
        }
    }
}

private fun LibraryFilter.browseColumn(): String? =
    when (this) {
        LibraryFilter.Artists -> "artist"
        LibraryFilter.Albums -> "album"
        LibraryFilter.Genres -> "genre"
        LibraryFilter.Folders -> "folderName"
        else -> null
    }

private data class SongOrderTerm(
    val expression: String,
    val descending: Boolean = false,
    val nullable: Boolean = false,
    val value: (Song) -> Any?
) {
    fun ascending(forward: Boolean): Boolean = forward != descending
}

private fun List<SongOrderTerm>.orderBy(forward: Boolean = true): String =
    joinToString(", ") { "${it.expression} ${if (it.ascending(forward)) "ASC" else "DESC"}" }

private fun SortOrder.orderTerms(): List<SongOrderTerm> =
    when (this) {
        SortOrder.NewestAdded,
        SortOrder.DateAdded -> listOf(SongOrderTerm("dateAddedEpochSeconds", descending = true, value = Song::dateAddedEpochSeconds), TITLE)
        SortOrder.Name -> listOf(TITLE, SongOrderTerm("artist COLLATE NOCASE", value = Song::artist))
        SortOrder.Artist -> listOf(SongOrderTerm("artist COLLATE NOCASE", value = Song::artist), TITLE)
        SortOrder.Album -> listOf(SongOrderTerm("album COLLATE NOCASE", value = Song::album), TITLE)
        SortOrder.Duration -> listOf(SongOrderTerm("durationMillis", descending = true, value = Song::durationMillis), TITLE)
        SortOrder.RecentlyPlayed -> listOf(SongOrderTerm("lastPlayedEpochMillis", descending = true, nullable = true, value = Song::lastPlayedEpochMillis), TITLE)
        SortOrder.MostPlayed -> listOf(SongOrderTerm("playCount", descending = true, value = Song::playCount), TITLE)
    } + SongOrderTerm("id COLLATE BINARY", value = Song::id)

// A unique final key gives Paging and keyset navigation the same order even for metadata ties.
private val TITLE = SongOrderTerm("title COLLATE NOCASE", value = Song::title)

private val SEARCH_COLUMNS =
    listOf(
        "title",
        "artist",
        "album",
        "albumArtist",
        "genre",
        "composer",
        "year",
        "comments",
        "description",
        "fileName",
        "folderName"
    )

private const val THIRTY_DAYS_MILLIS = 30L * 24 * 60 * 60 * 1_000
