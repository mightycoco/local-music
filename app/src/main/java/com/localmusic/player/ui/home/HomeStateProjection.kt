package com.localmusic.player.ui.home

import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.repository.RepeatMode
import com.localmusic.player.bluetooth.CarAudioDevice
import com.localmusic.player.ui.theme.AppThemeMode
import com.localmusic.player.playlist.M3uPlaylistEntry

internal data class PlaybackModeState(val isShuffleEnabled: Boolean, val repeatMode: RepeatMode)

internal data class AppearanceState(
    val themeMode: AppThemeMode,
    val dynamicColorEnabled: Boolean,
    val isExternalArtworkDownloadEnabled: Boolean,
    val isVisualizerPreferred: Boolean
)

internal data class CarModeState(
    val isEnabled: Boolean,
    val isCarAudioConnected: Boolean,
    val isManuallyEnabled: Boolean,
    val isKeepDisplayOnEnabled: Boolean,
    val connectedDevices: List<CarAudioDevice>,
    val markedDeviceIds: Set<String>
)

internal fun resolvePlaybackQueue(
    queueSongIds: List<String>,
    songsById: Map<String, Song>
): List<Song> {
    return queueSongIds.distinct().mapNotNull(songsById::get)
}

internal fun resolveReplacementQueue(queue: List<Song>, startSong: Song): List<Song> {
    val uniqueQueue = queue.distinctBy(Song::id)
    return if (uniqueQueue.any { it.id == startSong.id }) uniqueQueue else uniqueQueue + startSong
}

internal fun shouldApplyPlaybackSnapshot(
    pendingSongId: String?,
    observedSongId: String?,
    observedQueueSongIds: List<String>
): Boolean =
    pendingSongId == null ||
            (observedSongId == pendingSongId && pendingSongId in observedQueueSongIds)

internal fun resolvePlaylistEntriesToEnqueue(
    queueEntries: List<M3uPlaylistEntry>,
    playlistEntries: List<M3uPlaylistEntry>,
    songsByUri: Map<String, Song>
): List<Song> {
    val queuedUris = queueEntries.mapTo(mutableSetOf()) { it.uri }
    return playlistEntries.mapNotNull { entry -> songsByUri[entry.uri] }.filter { song ->
        queuedUris.add(song.uri)
    }
}

internal data class PersistedQueueRestoration(
    val songs: List<Song>,
    val startSong: Song
)

internal fun resolvePersistedQueue(
    queueEntries: List<M3uPlaylistEntry>,
    songsByUri: Map<String, Song>,
    lastPlayedSongUri: String?
): PersistedQueueRestoration? {
    val songs = queueEntries.mapNotNull { entry -> songsByUri[entry.uri] }.distinctBy(Song::uri)
    val startSong = songs.firstOrNull { it.uri == lastPlayedSongUri } ?: songs.firstOrNull() ?: return null
    return PersistedQueueRestoration(songs = songs, startSong = startSong)
}

internal fun playlistArtworkByUri(
    songs: List<Song>,
    artworkBySongId: Map<String, String>
): Map<String, String> =
    songs.mapNotNull { song -> artworkBySongId[song.id]?.let { song.uri to it } }.toMap()

