package com.localmusic.player.playlist

interface PlaylistStore {
    suspend fun playlists(): List<M3uPlaylist>
    suspend fun save(playlist: M3uPlaylist)
    suspend fun delete(name: String)
    suspend fun rename(oldName: String, playlist: M3uPlaylist) {
        delete(oldName)
        save(playlist)
    }
}
