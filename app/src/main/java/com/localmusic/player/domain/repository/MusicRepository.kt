package com.localmusic.player.domain.repository

import androidx.paging.PagingData
import com.localmusic.player.domain.model.LibraryFacet
import com.localmusic.player.domain.model.LibraryQuery
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.StreamStation
import kotlinx.coroutines.flow.Flow

/** Boundary for the common music library; UI never talks to storage or MediaStore directly. */
interface MusicRepository {
    fun pageLibrary(query: LibraryQuery): Flow<PagingData<Song>>

    fun observeLibraryFacets(query: LibraryQuery): Flow<List<LibraryFacet>>

    /**
     * Finds the adjacent item in the entire filtered library, without wrapping at its edges.
     * If the current song is absent, returns the first item for Next or the last for Previous.
     */
    suspend fun adjacentLibrarySong(query: LibraryQuery, currentSongId: String?, forward: Boolean): Song?

    suspend fun songsByUris(uris: List<String>): List<Song>

    suspend fun songsByIds(ids: List<String>): List<Song>

    suspend fun refreshLibrary(force: Boolean = true)

    /** Iterates the entire catalog without retaining it in UI state. */
    suspend fun forEachSongBatch(consume: suspend (List<Song>) -> Unit)

    suspend fun recordPlayback(songId: String, playedAtEpochMillis: Long)

    suspend fun addFolderSource(folderUri: String)

    suspend fun removeFolderSource(folderUri: String)

    suspend fun setFavourite(songId: String, isFavourite: Boolean)

    suspend fun upsertStreamStations(stations: List<StreamStation>): List<Song>

    suspend fun updateStreamMetadata(songId: String, title: String, artist: String)
}
