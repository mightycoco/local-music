package com.localmusic.player.data.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.paging.PagingSource
import androidx.sqlite.db.SupportSQLiteQuery
import com.localmusic.player.domain.model.LibraryFacet
import com.localmusic.player.domain.model.LibraryQuery
import com.localmusic.player.domain.model.Song
import kotlinx.coroutines.flow.Flow

/** Room access object for cached local song metadata. */
@Dao
@TypeConverters(SongSourceConverter::class)
interface SongDao {
    @RawQuery(observedEntities = [SongEntity::class])
    fun pageSongs(query: SupportSQLiteQuery): PagingSource<Int, Song>

    @RawQuery(observedEntities = [SongEntity::class])
    fun observeFacetCounts(query: SupportSQLiteQuery): Flow<List<LibraryFacet>>

    @RawQuery
    suspend fun songForQuery(query: SupportSQLiteQuery): Song?

    @Transaction
    suspend fun adjacentLibrarySong(query: LibraryQuery, currentSongId: String?, forward: Boolean): Song? {
        val nowMillis = System.currentTimeMillis()
        val current = currentSongId?.let { songForQuery(query.toCurrentSongQuery(it, nowMillis)) }
        for (candidate in query.toAdjacentSongQueries(current, forward, nowMillis)) {
            songForQuery(candidate)?.let { return it }
        }
        return null
    }

    @Upsert
    suspend fun upsertAll(songs: List<SongEntity>)

    @Query("SELECT * FROM songs")
    suspend fun allSongs(): List<SongEntity>

    @Query("SELECT " + SONG_READ_COLUMNS + " FROM songs WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun exportBatch(afterId: String, limit: Int): List<Song>

    @Query("SELECT id FROM songs WHERE sourceType = 'LOCAL'")
    suspend fun localSongIds(): List<String>

    @Query("DELETE FROM songs WHERE sourceType = 'LOCAL' AND id IN (:ids)")
    suspend fun deleteLocalIds(ids: List<String>)

    @Query("UPDATE songs SET playCount = playCount + 1, lastPlayedEpochMillis = :playedAtEpochMillis WHERE id = :songId")
    suspend fun recordPlayback(songId: String, playedAtEpochMillis: Long)

    @Query("SELECT " + SONG_READ_COLUMNS + " FROM songs WHERE uri IN (:uris)")
    suspend fun songsByUris(uris: List<String>): List<Song>

    @Query("SELECT " + SONG_READ_COLUMNS + " FROM songs WHERE id IN (:ids)")
    suspend fun songsByIds(ids: List<String>): List<Song>

    // Reconciliation needs persistence-only fields such as scanGeneration.
    @Query("SELECT * FROM songs WHERE uri IN (:uris)")
    suspend fun entitiesByUris(uris: List<String>): List<SongEntity>

    @Query("SELECT * FROM songs WHERE id IN (:ids)")
    suspend fun entitiesByIds(ids: List<String>): List<SongEntity>

    @Transaction
    suspend fun upsertStreamStations(stations: List<SongEntity>): List<Song> {
        val existingByUri = stations.map(SongEntity::uri).distinct().chunked(SQL_BATCH_SIZE)
            .flatMap { entitiesByUris(it) }.associateBy(SongEntity::uri)
        val merged = stations.map { station ->
            existingByUri[station.uri]?.let { existing ->
                station.copy(
                    id = existing.id,
                    playCount = existing.playCount,
                    lastPlayedEpochMillis = existing.lastPlayedEpochMillis,
                    isFavourite = existing.isFavourite,
                    scanGeneration = existing.scanGeneration
                )
            } ?: station
        }
        merged.chunked(SQL_BATCH_SIZE).forEach { upsertAll(it) }
        return merged.chunked(SQL_BATCH_SIZE).flatMap { batch ->
            val persisted = songsByIds(batch.map(SongEntity::id)).associateBy(Song::id)
            // SQL IN queries do not promise input order; callers expect station order.
            batch.map { persisted.getValue(it.id) }
        }
    }

    @Query("UPDATE songs SET title = :title, artist = :artist WHERE id = :songId AND sourceType = 'STREAM'")
    suspend fun updateStreamMetadata(songId: String, title: String, artist: String)

    @Query("DELETE FROM songs")
    suspend fun deleteAll()

    @Query("UPDATE songs SET isFavourite = :isFavourite WHERE id = :songId")
    suspend fun setFavourite(songId: String, isFavourite: Boolean)

    @Transaction
    suspend fun replaceScannedLibrary(
        songs: List<SongEntity>,
        generation: Long,
        deleteMissing: Boolean
    ) {
        val missingIds = if (deleteMissing) localSongIds().toMutableSet() else null
        songs.chunked(SQL_BATCH_SIZE).forEach { batch ->
            val retainedById = entitiesByIds(batch.map(SongEntity::id)).associateBy(SongEntity::id)
            val changed = batch.mapNotNull { scanned ->
                missingIds?.remove(scanned.id)
                val retained = retainedById[scanned.id]
                val merged = scanned.copy(
                    playCount = retained?.playCount ?: scanned.playCount,
                    lastPlayedEpochMillis = retained?.lastPlayedEpochMillis,
                    isFavourite = retained?.isFavourite ?: scanned.isFavourite,
                    // Retain this bookkeeping value when metadata is unchanged, so an
                    // unchanged scan does not rewrite every row or invalidate Paging.
                    scanGeneration = retained?.scanGeneration ?: generation
                )
                merged.takeUnless { it == retained }
            }
            if (changed.isNotEmpty()) upsertAll(changed)
        }
        missingIds?.toList()?.chunked(SQL_BATCH_SIZE)?.forEach { deleteLocalIds(it) }
    }
}

internal const val SQL_BATCH_SIZE = 500
