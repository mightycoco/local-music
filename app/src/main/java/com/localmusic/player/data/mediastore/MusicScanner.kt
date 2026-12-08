package com.localmusic.player.data.mediastore

import com.localmusic.player.domain.model.Song

/** Source abstraction for local music scans such as MediaStore and SAF folders. */
interface MusicScanner {
    suspend fun scan(): MusicScanResult

    /** Null means the source cannot cheaply report whether its contents changed. */
    suspend fun changeToken(): String? = null
}

data class MusicScanResult(
    val songs: List<Song>,
    val isComplete: Boolean
)
