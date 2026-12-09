package com.localmusic.player.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** release waits for the playback thread; STATE_IDLE from stop alone is optimistic. */
@UnstableApi
internal fun ExoPlayer.stopAndReleaseSafely(): Boolean {
    var succeeded = true
    val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) { succeeded = false }
    }
    fun attempt(action: () -> Unit) {
        try { action() } catch (_: Exception) { succeeded = false }
    }
    attempt { addListener(listener) }
    attempt { volume = 0f }
    attempt { playWhenReady = false }
    attempt { stop() }
    // A failed mute or stop must never bypass the playback-thread release barrier.
    // Keep the listener attached until release reports any synchronous timeout error.
    attempt { release() }
    attempt { removeListener(listener) }
    return succeeded
}
