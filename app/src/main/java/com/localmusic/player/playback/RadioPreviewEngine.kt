package com.localmusic.player.playback

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.ExoPlayer
import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.domain.repository.RadioPreviewController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Owns the service's separate lazy preview player. */
@UnstableApi
internal class RadioPreviewEngine internal constructor(
    private val createPlayer: () -> RadioPreviewPlayer
) : RadioPreviewController {
    constructor(context: Context) : this({ AndroidRadioPreviewPlayer(context.applicationContext) })

    private var player: RadioPreviewPlayer? = null
    private var closed = false
    private val _previewStation = MutableStateFlow<RadioStation?>(null)
    override val previewStation = _previewStation.asStateFlow()
    private val _previewError = MutableStateFlow<String?>(null)
    override val previewError = _previewError.asStateFlow()

    override fun play(station: RadioStation) {
        if (closed) return
        _previewError.value = null
        _previewStation.value = station
        try {
            val activePlayer = player ?: createPlayer().also { created ->
                player = created
                created.onError = { error ->
                    _previewError.value = formatPlaybackError(error)
                    stop()
                }
            }
            activePlayer.play(station)
        } catch (error: Exception) {
            _previewError.value = formatPlaybackError(error)
            stop()
        }
    }

    override fun stop() {
        try {
            player?.stop()
        } catch (error: Exception) {
            _previewError.value = formatPlaybackError(error)
        }
        _previewStation.value = null
    }

    /** A main/preview ownership transfer waits for release, not optimistic idle state. */
    fun stopForTransfer(): Boolean {
        val previous = player ?: return true
        player = null
        _previewStation.value = null
        var succeeded = true
        val reportError = previous.onError
        previous.onError = { error ->
            succeeded = false
            reportError?.invoke(error)
        }
        try {
            previous.stop()
        } catch (error: Exception) {
            succeeded = false
            _previewError.value = formatPlaybackError(error)
        }
        // Even when stop throws, release must still be attempted before dropping this engine.
        try {
            previous.release()
        } catch (error: Exception) {
            succeeded = false
            _previewError.value = formatPlaybackError(error)
        } finally {
            previous.onError = null
        }
        return succeeded
    }

    override fun close() {
        if (closed) return
        closed = true
        stopForTransfer()
        _previewStation.value = null
        _previewError.value = null
    }

    private fun formatPlaybackError(error: Throwable): String {
        val decoderError = generateSequence(error) { it.cause }
            .filterIsInstance<MediaCodecRenderer.DecoderInitializationException>()
            .firstOrNull()
        if (decoderError != null) {
            val decoderName = decoderError.message
                ?.substringAfter("decoder ", "")
                ?.substringBefore(" ")
                ?.takeIf(String::isNotBlank)
                ?: "unknown"
            return "Unsupported codec \"$decoderName\""
        }

        val message = generateSequence(error) { it.cause }
            .mapNotNull { it.message?.takeIf(String::isNotBlank) }
            .firstOrNull()
            ?: "Unable to play this stream"
        return if (message.contains("HlsMediaSource", ignoreCase = true) ||
            message.contains("exoplayer.hls", ignoreCase = true)
        ) {
            "Unsupported stream format \"HLS\""
        } else {
            message
        }
    }
}

/** Narrow player boundary makes lazy creation, reuse and disposal testable without Android. */
internal interface RadioPreviewPlayer {
    var onError: ((Throwable) -> Unit)?
    fun play(station: RadioStation)
    fun stop()
    fun release()
}

@UnstableApi
private class AndroidRadioPreviewPlayer(context: Context) : RadioPreviewPlayer {
    override var onError: ((Throwable) -> Unit)? = null
    private val player = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA).build(), false
        )
        .setHandleAudioBecomingNoisy(true)
        .build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    onError?.invoke(error)
                }
            })
        }

    override fun play(station: RadioStation) {
        player.setMediaItem(
            MediaItem.Builder().setUri(station.streamUrl.toUri())
                .setMediaMetadata(MediaMetadata.Builder().setTitle(station.name)
                    .setArtist("Online radio").build()).build()
        )
        player.prepare()
        player.play()
    }

    override fun stop() {
        player.stop()
        player.clearMediaItems()
    }

    override fun release() {
        check(player.stopAndReleaseSafely()) { "Could not finish stopping radio preview" }
    }
}
