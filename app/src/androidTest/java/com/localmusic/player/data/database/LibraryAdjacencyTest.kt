package com.localmusic.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.localmusic.player.data.mediastore.MusicScanResult
import com.localmusic.player.data.mediastore.MusicScanner
import com.localmusic.player.data.repository.RoomMusicRepository
import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.LibraryQuery
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SortOrder
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryAdjacencyTest {
    private lateinit var database: LocalMusicDatabase
    private lateinit var repository: RoomMusicRepository

    @Before fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LocalMusicDatabase::class.java).build()
        repository = RoomMusicRepository(database.songDao(), object : MusicScanner {
            override suspend fun scan() = MusicScanResult(emptyList(), true)
        })
    }

    @After fun closeDatabase() = database.close()

    @Test fun everySortMatchesPagingIncludingNullsCaseTiesAndUnicode() = runBlocking {
        seedVariedSongs()
        SortOrder.entries.forEach { order -> verifyNeighbors(LibraryQuery(sortOrder = order)) }
        assertEquals(listOf("alpha", "beta", "tie-a", "tie-z", "unicode-upper", "unicode-lower"),
            orderedIds(LibraryQuery(sortOrder = SortOrder.Name)))
        val recent = orderedIds(LibraryQuery(sortOrder = SortOrder.RecentlyPlayed))
        assertEquals(listOf("tie-a", "tie-z", "unicode-upper"), recent.takeLast(3))
    }

    @Test fun filtersFacetsAndMetadataSearchDefineTheNavigableCatalog() = runBlocking {
        seedVariedSongs()
        LibraryFilter.entries.forEach { filter -> verifyNeighbors(LibraryQuery(filter = filter, sortOrder = SortOrder.Name)) }
        mapOf(
            LibraryFilter.Artists to "artist",
            LibraryFilter.Albums to "selected album",
            LibraryFilter.Genres to "jazz",
            LibraryFilter.Folders to "selected folder"
        ).forEach { (filter, browseValue) ->
            verifyNeighbors(LibraryQuery(filter = filter, browseValue = browseValue, sortOrder = SortOrder.Name))
        }
        verifyNeighbors(LibraryQuery(searchQuery = "needle", sortOrder = SortOrder.Name))
        verifyNeighbors(LibraryQuery(filter = LibraryFilter.Artists, browseValue = "artist", searchQuery = "needle", sortOrder = SortOrder.Name))
        verifyNeighbors(LibraryQuery(filter = LibraryFilter.RecentlyPlayed, sortOrder = SortOrder.RecentlyPlayed))
        verifyNeighbors(LibraryQuery(filter = LibraryFilter.MostPlayed, sortOrder = SortOrder.MostPlayed))

        val favourites = LibraryQuery(filter = LibraryFilter.Favourites, sortOrder = SortOrder.Name)
        // An existing song outside the result behaves like an absent current selection.
        assertEquals(orderedIds(favourites).first(), repository.adjacentLibrarySong(favourites, "beta", true)?.id)
        assertEquals(orderedIds(favourites).last(), repository.adjacentLibrarySong(favourites, "beta", false)?.id)
        verifyNeighbors(LibraryQuery(searchQuery = "no song matches this"))
    }

    @Test fun adjacencyCrossesPagingBoundariesWithoutWrapping() = runBlocking {
        val songs = (0..1200).map { number ->
            val id = number.toString().padStart(4, '0')
            song(id, "Song $id")
        }
        songs.chunked(500).forEach { database.songDao().upsertAll(it.map(Song::toEntity)) }
        val query = LibraryQuery(sortOrder = SortOrder.Name, limit = 50, offset = 200)
        assertEquals(songs[1001], repository.adjacentLibrarySong(query, songs[1000].id, true))
        assertEquals(songs[999], repository.adjacentLibrarySong(query, songs[1000].id, false))
        assertNull(repository.adjacentLibrarySong(query, songs.last().id, true))
        assertNull(repository.adjacentLibrarySong(query, songs.first().id, false))
        assertEquals(songs.first(), repository.adjacentLibrarySong(query, "missing", true))
        assertEquals(songs.last(), repository.adjacentLibrarySong(query, null, false))
    }

    @Test fun emptyLibraryHasNoAdjacentSongs() = runBlocking {
        assertNull(repository.adjacentLibrarySong(LibraryQuery(), null, true))
        assertNull(repository.adjacentLibrarySong(LibraryQuery(), "missing", false))
    }

    private suspend fun verifyNeighbors(query: LibraryQuery) {
        val ids = orderedIds(query)
        assertEquals("$query first", ids.firstOrNull(), repository.adjacentLibrarySong(query, null, true)?.id)
        assertEquals("$query last", ids.lastOrNull(), repository.adjacentLibrarySong(query, null, false)?.id)
        ids.forEachIndexed { index, id ->
            assertEquals("$query next after $id", ids.getOrNull(index + 1), repository.adjacentLibrarySong(query, id, true)?.id)
            assertEquals("$query previous before $id", ids.getOrNull(index - 1), repository.adjacentLibrarySong(query, id, false)?.id)
        }
    }

    private fun orderedIds(query: LibraryQuery): List<String> =
        database.openHelper.readableDatabase.query(query.toSqlQuery(includeWindow = false)).use { cursor ->
            buildList {
                val column = cursor.getColumnIndexOrThrow("id")
                while (cursor.moveToNext()) add(cursor.getString(column))
            }
        }

    private suspend fun seedVariedSongs() {
        val recent = System.currentTimeMillis() - 60_000
        database.songDao().upsertAll(listOf(
            song("tie-z", "same").copy(artist = "artist", lastPlayedEpochMillis = null),
            song("tie-a", "SAME").copy(artist = "ARTIST", lastPlayedEpochMillis = null, isFavourite = true),
            song("unicode-lower", "ä").copy(artist = "z", album = "Other", genre = "Rock", folderName = "Other", playCount = 8, lastPlayedEpochMillis = recent),
            song("beta", "Beta").copy(artist = "B", album = "Other", genre = "Rock", folderName = "Other", playCount = 2, lastPlayedEpochMillis = 0, dateAddedEpochSeconds = 0),
            song("alpha", "Alpha").copy(artist = "artist", description = "needle in metadata", isFavourite = true, playCount = 3, lastPlayedEpochMillis = recent, durationMillis = 900),
            song("unicode-upper", "Ä").copy(artist = "Ärtist", description = "needle", lastPlayedEpochMillis = null, durationMillis = 100)
        ).map(Song::toEntity))
    }

    private fun song(id: String, title: String): Song = Song(
        id = id, fileName = "$id.mp3", title = title, artist = "Artist", album = "Selected Album",
        genre = "Jazz", durationMillis = 1_000, dateAddedEpochSeconds = 100,
        folderName = "Selected Folder", uri = "content://music/$id"
    )
}
