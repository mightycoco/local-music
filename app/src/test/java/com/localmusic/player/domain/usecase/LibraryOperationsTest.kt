package com.localmusic.player.domain.usecase

import com.localmusic.player.domain.model.LibraryQuery
import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.StreamStation
import com.localmusic.player.domain.repository.MusicRepository
import com.localmusic.player.domain.repository.StreamSourceResolver
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LibraryOperationsTest {
    @Test
    fun exportIncludesAllRepositoryBatchesAndSanitizesLabels() = runTest {
        val songs = (1..1201).map { testSong("song-$it") }.toMutableList()
        songs[0] = songs[0].copy(title = "First\nInjected", artist = "Artist\rName")
        val repository = FakeMusicRepository(songs)
        val output = StringBuilder()

        ExportMusicLibraryUseCase(repository)(output)

        assertEquals(1201, output.lines().count { it.startsWith("content://") })
        assertEquals(listOf(500, 500, 201), repository.exportBatchSizes)
        assertTrue("Artist Name - First Injected" in output)
        assertTrue("content://media/song-1201" in output)
    }

    @Test
    fun importResolvesTheSourceBeforePersistingAllPlayableEntries() = runTest {
        val entries = listOf(
            StreamStation("First", "Artist", -1, "https://example.com/first"),
            StreamStation("Second", "Artist", 180, "https://example.com/second")
        )
        val saved = listOf(testSong("first"), testSong("second"))
        val repository = FakeMusicRepository().apply { importedSongs = saved }
        var resolvedSource: String? = null
        val resolver = object : StreamSourceResolver {
            override suspend fun resolve(sourceUrl: String): List<StreamStation> {
                resolvedSource = sourceUrl
                return entries
            }
        }

        val result = ImportStreamSourceUseCase(resolver, repository)("https://example.com/list.m3u")

        assertEquals("https://example.com/list.m3u", resolvedSource)
        assertEquals(listOf(entries), repository.imports)
        assertEquals(saved, result)
    }

    @Test
    fun failedStreamResolutionDoesNotWritePartialEntries() = runTest {
        val repository = FakeMusicRepository()
        val resolver = object : StreamSourceResolver {
            override suspend fun resolve(sourceUrl: String): List<StreamStation> =
                throw IOException("Source unavailable")
        }

        try {
            ImportStreamSourceUseCase(resolver, repository)("https://example.com/list.m3u")
            fail("Expected the resolution failure")
        } catch (error: IOException) {
            assertEquals("Source unavailable", error.message)
        }
        assertTrue(repository.imports.isEmpty())
    }

    @Test
    fun savingDirectoryStationKeepsItsStreamAndArtworkMetadata() = runTest {
        val station = RadioStation("directory-id", "Station", "https://example.com/live", "https://example.com/cover.png")
        val saved = testSong("persisted-id")
        val repository = FakeMusicRepository().apply { importedSongs = listOf(saved) }

        assertEquals(saved, SaveRadioStationUseCase(repository)(station))
        assertEquals(listOf(listOf(StreamStation(
            title = "Station",
            artist = "Online radio",
            durationSeconds = -1,
            uri = station.streamUrl,
            artworkUri = station.faviconUrl
        ))), repository.imports)
    }

    private class FakeMusicRepository(private val songs: List<Song> = emptyList()) : MusicRepository {
        val exportBatchSizes = mutableListOf<Int>()
        val imports = mutableListOf<List<StreamStation>>()
        var importedSongs: List<Song> = emptyList()

        override fun pageLibrary(query: LibraryQuery) = error("Not used by this test")
        override fun observeLibraryFacets(query: LibraryQuery) = error("Not used by this test")
        override suspend fun adjacentLibrarySong(query: LibraryQuery, currentSongId: String?, forward: Boolean): Song? =
            error("Not used by this test")
        override suspend fun songsByUris(uris: List<String>): List<Song> = error("Not used by this test")
        override suspend fun songsByIds(ids: List<String>): List<Song> = error("Not used by this test")
        override suspend fun refreshLibrary(force: Boolean) = error("Not used by this test")
        override suspend fun recordPlayback(songId: String, playedAtEpochMillis: Long) = error("Not used by this test")
        override suspend fun addFolderSource(folderUri: String) = error("Not used by this test")
        override suspend fun removeFolderSource(folderUri: String) = error("Not used by this test")
        override suspend fun setFavourite(songId: String, isFavourite: Boolean) = error("Not used by this test")
        override suspend fun updateStreamMetadata(songId: String, title: String, artist: String) = error("Not used by this test")

        override suspend fun forEachSongBatch(consume: suspend (List<Song>) -> Unit) {
            songs.chunked(500).forEach { exportBatchSizes += it.size; consume(it) }
        }

        override suspend fun upsertStreamStations(stations: List<StreamStation>): List<Song> {
            imports.add(stations)
            return importedSongs
        }
    }

    private fun testSong(id: String): Song = Song(
        id = id,
        title = "A Song",
        artist = "An Artist",
        album = "An Album",
        durationMillis = 180_000,
        dateAddedEpochSeconds = 1_700_000_000,
        folderName = "Music",
        uri = "content://media/$id"
    )
}
