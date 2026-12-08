package com.localmusic.player.data.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.paging.PagingSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.localmusic.player.data.mediastore.MusicScanResult
import com.localmusic.player.data.mediastore.MusicScanner
import com.localmusic.player.data.repository.RoomMusicRepository
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import com.localmusic.player.domain.model.LibraryFacet
import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.LibraryQuery
import com.localmusic.player.domain.model.SortOrder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises generated Room implementations and transactions, not copied merge logic. */
@RunWith(AndroidJUnit4::class)
class LibraryPersistenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: LocalMusicDatabase

    @Before fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(context, LocalMusicDatabase::class.java).build()
    }

    @After fun closeDatabase() = database.close()

    @Test fun directSongReadsPreserveAllFieldsAndLegacySourceFallback() = runBlocking {
        val dao = database.songDao()
        val local = detailedSong("a-local", SongSource.LOCAL)
        val stream = detailedSong("b-stream", SongSource.STREAM)
            .copy(year = null, lastPlayedEpochMillis = null, artworkUri = null)
        val legacy = detailedSong("c-legacy", SongSource.LOCAL)
        val expected = listOf(local, stream, legacy)
        dao.upsertAll(listOf(
            local.toEntity().copy(scanGeneration = 19),
            stream.toEntity().copy(scanGeneration = 20),
            legacy.toEntity().copy(sourceType = "UNKNOWN_FUTURE_SOURCE", scanGeneration = 21)
        ))

        assertEquals(expected, dao.songsByIds(expected.map(Song::id)).sortedBy(Song::id))
        assertEquals(expected, dao.songsByUris(expected.map(Song::uri)).sortedBy(Song::id))
        assertEquals(expected.take(2), dao.exportBatch("", 2))
        assertEquals(listOf(legacy), dao.exportBatch(stream.id, 2))

        val source = dao.pageSongs(LibraryQuery(sortOrder = SortOrder.Name).toSqlQuery(includeWindow = false))
        try {
            val result = source.load(PagingSource.LoadParams.Refresh(
                key = null, loadSize = 100, placeholdersEnabled = true
            ))
            assertTrue("Room paging failed: $result", result is PagingSource.LoadResult.Page)
            val page = result as PagingSource.LoadResult.Page<Int, Song>
            assertEquals(expected, page.data.sortedBy(Song::id))
        } finally {
            source.invalidate()
        }
    }

    @Test fun streamUpsertReturnsProjectedSongsInInputOrderWithUserStatePreserved() = runBlocking {
        val dao = database.songDao()
        val existing = detailedSong("z-existing", SongSource.STREAM)
        val added = detailedSong("a-new", SongSource.STREAM)
        dao.upsertAll(listOf(existing.toEntity().copy(scanGeneration = 42)))
        val incoming = existing.copy(
            id = "replacement-id", title = "Updated stream", playCount = 0,
            lastPlayedEpochMillis = null, isFavourite = false
        )

        val result = dao.upsertStreamStations(listOf(incoming.toEntity(), added.toEntity()))

        assertEquals(listOf(existing.copy(title = incoming.title), added), result)
        assertEquals(42L, dao.entitiesByIds(listOf(existing.id)).single().scanGeneration)
        assertEquals(2, dao.allSongs().size)
    }

    @Test fun facetReadsReturnTheSharedModelWithoutCollapsingUnicodeNames() = runBlocking {
        val dao = database.songDao()
        dao.upsertAll(listOf(
            detailedSong("one", SongSource.LOCAL).copy(artist = "Ärtist").toEntity(),
            detailedSong("two", SongSource.LOCAL).copy(artist = "ärtist").toEntity(),
            detailedSong("three", SongSource.LOCAL).copy(artist = "Ärtist").toEntity()
        ))
        val facets = dao.observeFacetCounts(LibraryQuery(filter = LibraryFilter.Artists).toFacetSqlQuery()).first()
        assertEquals(setOf(LibraryFacet("Ärtist", 2), LibraryFacet("ärtist", 1)), facets.toSet())
    }

    @Test fun reconciliationAndPlaybackHistoryUseActualDao() = runBlocking {
        val dao = database.songDao()
        val retained = song(1).copy(isFavourite = true, playCount = 7, lastPlayedEpochMillis = 123L)
        dao.upsertAll(listOf(retained, song(2)))
        dao.replaceScannedLibrary(listOf(song(1).copy(title = "Updated")), 1, deleteMissing = false)
        assertEquals(2, dao.allSongs().size)
        val updated = dao.songsByIds(listOf(retained.id)).single()
        assertTrue(updated.isFavourite)
        assertEquals(7, updated.playCount)
        assertEquals(123L, updated.lastPlayedEpochMillis)
        dao.recordPlayback(retained.id, 456L)
        assertEquals(8, dao.songsByIds(listOf(retained.id)).single().playCount)
        dao.replaceScannedLibrary(listOf(song(1).copy(title = "Updated")), 2, deleteMissing = true)
        assertEquals(1, dao.allSongs().size)
        assertEquals(456L, dao.allSongs().single().lastPlayedEpochMillis)
    }

    @Test fun failedReconciliationRollsBackEarlierWrites() = runBlocking {
        val dao = database.songDao()
        val original = song(1)
        dao.upsertAll(listOf(original))
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_song BEFORE INSERT ON songs WHEN NEW.id = 'song-2' BEGIN SELECT RAISE(ABORT, 'test failure'); END"
        )
        try {
            dao.replaceScannedLibrary(listOf(original.copy(title = "Changed"), song(2)), 1, true)
            fail("The failing insert must abort reconciliation")
        } catch (_: android.database.SQLException) { }
        assertEquals(original, dao.allSongs().single())
    }

    @Test fun playlistRenameRollsBackIfDeletingOriginalFails() = runBlocking {
        val dao = database.playlistDao()
        val original = PlaylistEntity("Original", "#EXTM3U")
        dao.upsert(original)
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_delete BEFORE DELETE ON playlists BEGIN SELECT RAISE(ABORT, 'test failure'); END"
        )
        try {
            dao.rename(original.name, original.copy(name = "Renamed"))
            fail("Rename must fail atomically")
        } catch (_: android.database.SQLException) { }
        assertEquals(listOf(original), dao.all())
    }

    @Test fun largeLookupsAndExportsIncludeEveryRow() = runBlocking {
        val rows = (1..1201).map(::song)
        rows.chunked(500).forEach { database.songDao().upsertAll(it) }
        val repository = RoomMusicRepository(database.songDao(), object : MusicScanner {
            override suspend fun scan() = MusicScanResult(emptyList(), true)
        })
        assertEquals(1201, repository.songsByUris(rows.map { it.uri }).size)
        val exported = mutableListOf<String>()
        repository.forEachSongBatch { batch ->
            assertTrue(batch.size <= 500)
            exported += batch.map { it.id }
        }
        assertEquals(rows.map { it.id }.toSet(), exported.toSet())
        assertEquals(1201, exported.size)
    }

    @Test fun everyPublishedSchemaMigratesWithUserStatePreserved() = runBlocking {
        for (version in 1..9) {
            val name = "migration-$version-test.db"
            context.deleteDatabase(name)
            try {
                createOldDatabase(name, version)
                val migrated = Room.databaseBuilder(context, LocalMusicDatabase::class.java, name)
                    .addMigrations(LocalMusicDatabase.MIGRATION_1_2, LocalMusicDatabase.MIGRATION_2_3,
                        LocalMusicDatabase.MIGRATION_3_4, LocalMusicDatabase.MIGRATION_4_5,
                        LocalMusicDatabase.MIGRATION_5_6, LocalMusicDatabase.MIGRATION_6_7,
                        LocalMusicDatabase.MIGRATION_7_8, LocalMusicDatabase.MIGRATION_8_9)
                    .build()
                try {
                    val retained = migrated.songDao().allSongs().single()
                    assertTrue("Favourite from schema $version", retained.isFavourite)
                    assertEquals(7, retained.playCount)
                    assertEquals(123L, retained.lastPlayedEpochMillis)
                } finally { migrated.close() }
            } finally { context.deleteDatabase(name) }
        }
    }

    private fun createOldDatabase(name: String, version: Int) {
        val json = InstrumentationRegistry.getInstrumentation().context.assets
            .open("com.localmusic.player.data.database.LocalMusicDatabase/$version.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val path = context.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            val entities = json.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.getJSONArray("indices")
                for (i in 0 until indices.length()) old.execSQL(indices.getJSONObject(i)
                    .getString("createSql").replace("\${TABLE_NAME}", table))
                if (table == "songs") {
                    val fields = entity.getJSONArray("fields")
                    val values = ContentValues()
                    for (i in 0 until fields.length()) {
                        val field = fields.getJSONObject(i)
                        val column = field.getString("columnName")
                        if (field.getString("affinity") == "INTEGER") values.put(column, 0L)
                        else values.put(column, "")
                    }
                    values.put("id", "retained")
                    values.put("uri", "content://music/retained")
                    values.put("playCount", 7)
                    values.put("isFavourite", 1)
                    values.put("lastPlayedEpochMillis", 123L)
                    old.insertOrThrow("songs", null, values)
                }
            }
            val setup = json.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.version = version
        }
    }

    private fun song(number: Int) = Song(id = "song-$number", fileName = "$number.mp3", title = "Song $number",
        artist = "Artist", album = "Album", durationMillis = 1000, dateAddedEpochSeconds = 1,
        folderName = "Music", uri = "content://music/$number", sizeBytes = 100).toEntity()

    private fun detailedSong(id: String, source: SongSource) = Song(
        id = id, fileName = "$id.flac", title = "Title $id", artist = "Ärtist", album = "Album",
        genre = "Jazz", albumArtist = "Album artist", composer = "Composer", year = 1984,
        comments = "Comments\nSecond line", description = "Description", durationMillis = 123_456,
        dateAddedEpochSeconds = 456_789, folderName = "Folder", uri = "content://music/$id",
        mimeType = "audio/flac", sizeBytes = 9_876_543, playCount = 12,
        lastPlayedEpochMillis = 987_654_321, isFavourite = true, source = source,
        artworkUri = "content://artwork/$id"
    )
}
