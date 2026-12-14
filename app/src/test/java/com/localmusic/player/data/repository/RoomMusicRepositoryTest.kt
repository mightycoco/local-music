package com.localmusic.player.data.repository

import androidx.paging.PagingSource
import androidx.sqlite.db.SupportSQLiteQuery
import com.localmusic.player.domain.model.LibraryFacet
import com.localmusic.player.domain.model.SongSource
import com.localmusic.player.data.database.SongDao
import com.localmusic.player.data.database.SongEntity
import com.localmusic.player.data.database.toEntity
import com.localmusic.player.data.mediastore.MusicScanResult
import com.localmusic.player.data.mediastore.MusicScanner
import com.localmusic.player.domain.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoomMusicRepositoryTest {
    @Test
    fun lookupsDeduplicateAndBatchBeyondSqliteLimit() = runTest {
        val rows = (1..1201).map(::song)
        val dao = MemorySongDao(rows)
        val repository = RoomMusicRepository(dao, Scanner(), ioDispatcher = StandardTestDispatcher(testScheduler))
        val uris = rows.map { it.uri }
        assertEquals(1201, repository.songsByUris(uris + uris).size)
        assertEquals(listOf(500, 500, 201), dao.uriQuerySizes)
        assertEquals(1201, repository.songsByIds(rows.map { it.id }).size)
        assertEquals(listOf(500, 500, 201), dao.idQuerySizes)
        assertTrue(repository.songsByUris(emptyList()).isEmpty())
    }

    @Test
    fun exportReadsEntireCatalogInBoundedBatches() = runTest {
        val rows = (1..1201).map(::song)
        val repository = RoomMusicRepository(MemorySongDao(rows), Scanner(), ioDispatcher = StandardTestDispatcher(testScheduler))
        val exported = mutableListOf<String>()
        val sizes = mutableListOf<Int>()
        repository.forEachSongBatch { batch -> sizes += batch.size; exported += batch.map { it.id } }
        assertEquals(listOf(500, 500, 201), sizes)
        assertEquals(rows.map { it.id }.sorted(), exported)
    }

    @Test
    fun realReconciliationPreservesUserStateAndSkipsUnchangedWrites() = runTest {
        val old = song(1).copy(isFavourite = true, playCount = 7, lastPlayedEpochMillis = 123, scanGeneration = 4)
        val dao = MemorySongDao(listOf(old, song(2)))
        dao.replaceScannedLibrary(listOf(song(1)), 9, deleteMissing = false)
        assertEquals(old, dao.rows.getValue(old.id))
        assertEquals(0, dao.upsertCalls)
        assertTrue(dao.rows.containsKey(song(2).id))
        dao.replaceScannedLibrary(listOf(song(1).copy(title = "Changed")), 10, deleteMissing = true)
        assertEquals(old.copy(title = "Changed"), dao.rows.getValue(old.id))
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun realStreamUpsertBatchesAndPreservesPersistedState() = runTest {
        val old = song(1).copy(isFavourite = true, sourceType = "STREAM")
        val dao = MemorySongDao(listOf(old))
        val stations = (1..1201).map { song(it).copy(id = "import-$it", sourceType = "STREAM") }
        val merged = dao.upsertStreamStations(stations)
        assertEquals(listOf(500, 500, 201), dao.uriQuerySizes)
        assertEquals(listOf(500, 500, 201), dao.idQuerySizes)
        assertEquals(listOf(old.id) + stations.drop(1).map(SongEntity::id), merged.map(Song::id))
        assertTrue(merged.first().isFavourite)
    }

    @Test
    fun unchangedStartupUsesCacheButSourceChangeAndForcedRefreshScan() = runTest {
        val scanner = Scanner()
        val state = MemoryRefreshState()
        var now = 1_000L
        val repository = RoomMusicRepository(MemorySongDao(), scanner,
            ioDispatcher = StandardTestDispatcher(testScheduler), refreshState = state, nowMillis = { now })
        repository.refreshLibrary(force = false)
        repository.refreshLibrary(force = false)
        assertEquals(1, scanner.scans)
        scanner.token = "changed"
        repository.refreshLibrary(force = false)
        assertEquals(2, scanner.scans)
        repository.refreshLibrary(force = true)
        assertEquals(3, scanner.scans)
        now += 24 * 60 * 60_000L
        repository.refreshLibrary(force = false)
        assertEquals(4, scanner.scans)
    }

    @Test
    fun unknownSourcesExpireAndIncompleteScansAreNeverCached() = runTest {
        val scanner = Scanner().apply { token = null; complete = false }
        val state = MemoryRefreshState()
        var now = 1_000L
        val repository = RoomMusicRepository(MemorySongDao(), scanner,
            ioDispatcher = StandardTestDispatcher(testScheduler), refreshState = state, nowMillis = { now })
        repeat(2) { repository.refreshLibrary(force = false) }
        assertEquals(2, scanner.scans)
        assertNull(state.value)
        scanner.complete = true
        repository.refreshLibrary(force = false)
        repository.refreshLibrary(force = false)
        assertEquals(3, scanner.scans)
        now += 15 * 60_000L
        repository.refreshLibrary(force = false)
        assertEquals(4, scanner.scans)
    }

    @Test
    fun concurrentRefreshesCannotReconcileOutOfOrder() = runTest {
        val gate = CompletableDeferred<Unit>()
        val scanner = Scanner().apply { this.gate = gate }
        val repository = RoomMusicRepository(MemorySongDao(), scanner, ioDispatcher = StandardTestDispatcher(testScheduler))
        val first = launch { repository.refreshLibrary() }
        runCurrent()
        val second = launch { repository.refreshLibrary() }
        runCurrent()
        assertEquals(1, scanner.scans)
        gate.complete(Unit)
        first.join(); second.join()
        assertEquals(2, scanner.scans)
    }

    private class Scanner : MusicScanner {
        var scans = 0
        var token: String? = "initial"
        var complete = true
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun changeToken() = token
        override suspend fun scan(): MusicScanResult { scans++; gate?.await(); return MusicScanResult(emptyList(), complete) }
    }

    private class MemoryRefreshState : LibraryRefreshState {
        var value: LibraryRefreshSnapshot? = null
        override fun read() = value
        override fun completed(snapshot: LibraryRefreshSnapshot) { value = snapshot }
    }

    /** Fakes storage primitives only; transactions/merge algorithms execute production DAO code. */
    private class MemorySongDao(initial: List<SongEntity> = emptyList()) : SongDao {
        val rows = initial.associateByTo(linkedMapOf()) { it.id }
        val uriQuerySizes = mutableListOf<Int>()
        val idQuerySizes = mutableListOf<Int>()
        var upsertCalls = 0
        override fun pageSongs(query: SupportSQLiteQuery): PagingSource<Int, Song> = error("Unused")
        override fun observeFacetCounts(query: SupportSQLiteQuery): Flow<List<LibraryFacet>> = error("Unused")
        override suspend fun songForQuery(query: SupportSQLiteQuery): Song? = error("Unused")
        override suspend fun upsertAll(songs: List<SongEntity>) { upsertCalls++; songs.forEach { rows[it.id] = it } }
        override suspend fun allSongs() = rows.values.toList()
        override suspend fun exportBatch(afterId: String, limit: Int) =
            rows.values.filter { it.id > afterId }.sortedBy { it.id }.take(limit).map(::readSong)
        override suspend fun localSongIds() = rows.values.filter { it.sourceType == "LOCAL" }.map { it.id }
        override suspend fun deleteLocalIds(ids: List<String>) { ids.forEach(rows::remove) }
        override suspend fun songsByUris(uris: List<String>): List<Song> = entitiesByUris(uris).map(::readSong)
        override suspend fun songsByIds(ids: List<String>): List<Song> = entitiesByIds(ids).map(::readSong)
        override suspend fun entitiesByUris(uris: List<String>): List<SongEntity> {
            require(uris.size <= 500); uriQuerySizes += uris.size
            return rows.values.filter { it.uri in uris }
        }
        override suspend fun entitiesByIds(ids: List<String>): List<SongEntity> {
            require(ids.size <= 500); idQuerySizes += ids.size
            return rows.values.filter { it.id in ids }
        }
        // The real generated Room projection is covered by LibraryPersistenceTest.
        private fun readSong(row: SongEntity) = Song(
            id = row.id, fileName = row.fileName, title = row.title, artist = row.artist, album = row.album,
            durationMillis = row.durationMillis, dateAddedEpochSeconds = row.dateAddedEpochSeconds,
            folderName = row.folderName, uri = row.uri, sizeBytes = row.sizeBytes,
            playCount = row.playCount, lastPlayedEpochMillis = row.lastPlayedEpochMillis,
            isFavourite = row.isFavourite, source = SongSource.valueOf(row.sourceType)
        )
        override suspend fun deleteAll() { rows.clear() }
        override suspend fun setFavourite(songId: String, isFavourite: Boolean) = error("Unused")
        override suspend fun recordPlayback(songId: String, playedAtEpochMillis: Long) = error("Unused")
        override suspend fun updateStreamMetadata(songId: String, title: String, artist: String) = error("Unused")
    }

    private fun song(number: Int) = Song(id = "song-$number", fileName = "$number.mp3", title = "Song $number",
        artist = "Artist", album = "Album", durationMillis = 1000, dateAddedEpochSeconds = 1,
        folderName = "Music", uri = "content://music/$number", sizeBytes = 100).toEntity()
}
