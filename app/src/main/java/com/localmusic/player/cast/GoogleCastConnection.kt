package com.localmusic.player.cast

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.cast.CastStatusCodes
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import com.localmusic.player.domain.model.RemoteStreamRoute
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song

/** Google SDK calls and callbacks stay on the main thread. */
internal class GoogleCastConnection(context: Context) : CastConnection {
    private val sessionManager = CastContext.getSharedInstance(context.applicationContext).sessionManager
    private var activeSession: CastSession? = sessionManager.currentCastSession
    private var activeMedia: GoogleCastMediaConnection? = null
    private var ending = false
    private var closed = false

    override var listener: CastConnection.Listener? = null

    override val connected: Boolean
        get() = !closed && !ending && activeSession?.isConnected == true

    override val route: RemoteStreamRoute?
        get() = activeSession?.castDevice?.let { device ->
            RemoteStreamRoute(device.deviceId, device.friendlyName ?: "Cast device")
        }

    override val media: CastMediaConnection?
        get() {
            val client = activeSession?.remoteMediaClient.takeIf { connected }
            if (activeMedia?.client !== client) {
                detachMedia()
                activeMedia = client?.let(::GoogleCastMediaConnection)
            }
            return activeMedia
        }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {
            beginSession(session)
        }

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            sessionConnected(session)
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            sessionFailed(session, "Could not connect to Cast device", error)
        }

        override fun onSessionEnding(session: CastSession) {
            if (closed || session !== activeSession) return
            ending = true
            detachMedia()
            listener?.onEnding()
        }

        override fun onSessionEnded(session: CastSession, error: Int) {
            if (error != 0) Log.w(LOG_TAG, "Cast session ended: $error")
            sessionDisconnected(session)
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {
            beginSession(session)
        }

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            sessionConnected(session)
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            sessionFailed(session, "Could not reconnect to Cast device", error)
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) {
            Log.w(LOG_TAG, "Cast session suspended: $reason")
            sessionDisconnected(session)
        }
    }

    init {
        sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
    }

    override fun endSession() {
        if (closed) return
        ending = true
        detachMedia()
        // Ending the receiver application stops its audio too. Sending media STOP and
        // immediately disconnecting would race that asynchronous media command.
        sessionManager.endCurrentSession(true)
    }

    override fun close() {
        if (closed) return
        closed = true
        listener = null
        detachMedia()
        sessionManager.removeSessionManagerListener(sessionListener, CastSession::class.java)
        activeSession = null
    }

    private fun beginSession(session: CastSession) {
        if (closed) return
        detachMedia()
        activeSession = session
        ending = false
        listener?.onConnecting()
    }

    private fun sessionConnected(session: CastSession) {
        if (closed || ending || session !== activeSession) return
        listener?.onConnected()
    }

    private fun sessionFailed(session: CastSession, message: String, code: Int) {
        if (closed || session !== activeSession) return
        Log.w(LOG_TAG, "$message: $code")
        ending = true
        detachMedia()
        listener?.onConnectionFailed("$message (code $code)")
    }

    private fun sessionDisconnected(session: CastSession) {
        if (closed || session !== activeSession) return
        detachMedia()
        activeSession = null
        ending = false
        listener?.onDisconnected()
    }

    private fun detachMedia() {
        activeMedia?.close()
        activeMedia = null
    }
}

private class GoogleCastMediaConnection(val client: RemoteMediaClient) : CastMediaConnection {
    override var onStatusUpdated: (() -> Unit)? = null

    private val callback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            this@GoogleCastMediaConnection.onStatusUpdated?.invoke()
        }

        override fun onMetadataUpdated() {
            this@GoogleCastMediaConnection.onStatusUpdated?.invoke()
        }
    }

    init {
        client.registerCallback(callback)
    }

    override val snapshot: CastMediaSnapshot
        get() {
            val status = when (client.playerState) {
                MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> RemoteStreamStatus.Buffering
                MediaStatus.PLAYER_STATE_PLAYING -> RemoteStreamStatus.Playing
                MediaStatus.PLAYER_STATE_PAUSED -> RemoteStreamStatus.Paused
                MediaStatus.PLAYER_STATE_IDLE -> {
                    if (client.idleReason == MediaStatus.IDLE_REASON_ERROR) RemoteStreamStatus.Error
                    else RemoteStreamStatus.Unavailable
                }
                else -> RemoteStreamStatus.Connecting
            }
            return CastMediaSnapshot(
                uri = client.mediaInfo?.contentId,
                status = status,
                errorMessage =
                    if (status == RemoteStreamStatus.Error) "Cast device could not play the stream"
                    else null
            )
        }

    override fun load(song: Song, onResult: (CastCommandResult) -> Unit) {
        client.load(
            MediaLoadRequestData.Builder()
                .setMediaInfo(song.toMediaInfo())
                .setAutoplay(true)
                .build()
        ).setResultCallback { result ->
            val status = result.status
            val code = status.statusCode
            if (!status.isSuccess) Log.w(LOG_TAG, "Cast stream load failed: $code")
            onResult(
                CastCommandResult(
                    success = status.isSuccess,
                    retryable = code == CastStatusCodes.TIMEOUT ||
                            code == CastStatusCodes.NETWORK_ERROR ||
                            code == CastStatusCodes.APPLICATION_NOT_RUNNING,
                    message = if (status.isSuccess) null else "Cast device could not load the stream (code $code)"
                )
            )
        }
    }

    override fun requestStatus() {
        client.requestStatus().setResultCallback { result ->
            if (result.status.isSuccess) onStatusUpdated?.invoke()
            else Log.w(LOG_TAG, "Cast status request failed: ${result.status.statusCode}")
        }
    }

    override fun play() {
        client.play()
    }

    override fun pause() {
        client.pause()
    }

    fun close() {
        onStatusUpdated = null
        client.unregisterCallback(callback)
    }
}

private fun Song.toMediaInfo(): MediaInfo {
    val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
        putString(MediaMetadata.KEY_TITLE, title)
        putString(MediaMetadata.KEY_ARTIST, artist)
        artworkUri?.let { artwork -> addImage(WebImage(Uri.parse(artwork))) }
    }
    return MediaInfo.Builder(uri)
        .setStreamType(MediaInfo.STREAM_TYPE_LIVE)
        .setContentType(mimeType.ifBlank { "audio/mpeg" })
        .setMetadata(metadata)
        .build()
}

private const val LOG_TAG = "LocalMusicCast"
