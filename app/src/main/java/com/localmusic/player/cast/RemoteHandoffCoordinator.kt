package com.localmusic.player.cast

import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song

internal class RemoteHandoffCoordinator {
    private var pausedRequest: Pair<String?, String?>? = null

    fun shouldPauseLocal(state: RemoteStreamState, currentSong: Song?): Boolean {
        if (state.status == RemoteStreamStatus.Unavailable || state.status == RemoteStreamStatus.Connecting) {
            pausedRequest = null
            return false
        }
        val request = state.requestedSongId to state.requestedUri
        val matches =
            currentSong != null &&
                    state.requestedSongId == currentSong.id &&
                    state.requestedUri == currentSong.uri
        return state.status == RemoteStreamStatus.Playing && matches && pausedRequest != request
    }

    fun markLocalPaused(state: RemoteStreamState) {
        pausedRequest = state.requestedSongId to state.requestedUri
    }

    fun ownsPlayback(state: RemoteStreamState, currentSong: Song?): Boolean {
        if (currentSong == null ||
            state.requestedSongId != currentSong.id || state.requestedUri != currentSong.uri
        ) return false

        return when (state.status) {
            RemoteStreamStatus.Playing, RemoteStreamStatus.Paused -> true
            // A receiver that buffers again still owns playback after a completed handoff.
            RemoteStreamStatus.Buffering ->
                pausedRequest == (state.requestedSongId to state.requestedUri)
            else -> false
        }
    }
}
