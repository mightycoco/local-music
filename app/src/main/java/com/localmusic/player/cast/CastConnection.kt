package com.localmusic.player.cast

import com.localmusic.player.domain.model.RemoteStreamRoute
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song

/** Small SDK boundary so asynchronous receiver behaviour can be tested without a device. */
internal interface CastConnection : AutoCloseable {
    val connected: Boolean
    val route: RemoteStreamRoute?
    val media: CastMediaConnection?
    /** Current Cast receiver master volume, normalized to 0..1. */
    val volume: Float?
    var listener: Listener?
    fun setVolume(volume: Float)
    fun endSession()

    interface Listener {
        fun onConnecting()
        fun onConnected()
        fun onEnding()
        fun onDisconnected()
        fun onConnectionFailed(message: String)
        fun onVolumeChanged(volume: Float)
        fun onInitializationFailed(message: String) = onConnectionFailed(message)
    }
}

internal interface CastMediaConnection {
    val snapshot: CastMediaSnapshot
    var onStatusUpdated: (() -> Unit)?
    fun load(song: Song, onResult: (CastCommandResult) -> Unit)
    fun requestStatus()
    fun play()
    fun pause()
}

internal data class CastMediaSnapshot(
    val uri: String? = null,
    val status: RemoteStreamStatus = RemoteStreamStatus.Unavailable,
    val errorMessage: String? = null
)

internal data class CastCommandResult(
    val success: Boolean,
    val retryable: Boolean = false,
    val message: String? = null
)
