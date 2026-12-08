package com.localmusic.player.data.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.Transaction

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists") suspend fun all(): List<PlaylistEntity>

    @Upsert suspend fun upsert(playlist: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE name = :name") suspend fun delete(name: String)

    @Transaction
    suspend fun rename(oldName: String, playlist: PlaylistEntity) {
        // Insert first: if it fails, Room rolls back without losing the original.
        upsert(playlist)
        if (oldName != playlist.name) delete(oldName)
    }
}
