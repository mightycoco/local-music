package com.localmusic.player.cast

import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song

internal class RemoteHandoffCoordinator {
    fun ownsPlayback(state: RemoteStreamState, currentSong: Song?): Boolean {
        if (currentSong == null ||
            state.requestedSongId != currentSong.id || state.requestedUri != currentSong.uri
        ) return false

        return when (state.status) {
            RemoteStreamStatus.Playing, RemoteStreamStatus.Paused -> true
            // A receiver that buffers again still owns playback after a completed handoff.
            RemoteStreamStatus.Buffering -> state.localPlaybackStopped
            else -> false
        }
    }
}
