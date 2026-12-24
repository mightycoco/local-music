package com.localmusic.player.domain.repository

import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.Song
import kotlinx.coroutines.flow.StateFlow

interface RemoteStreamController : AutoCloseable {
    val state: StateFlow<RemoteStreamState>

    fun prepare(song: Song?)

    fun play()

    fun pause()

    /** Set receiver master volume, normalized to 0..1. */
    fun setVolume(volume: Float)

    fun stopAndDisconnect()

    override fun close()
}