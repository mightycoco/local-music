package com.localmusic.player.cast

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.view.doOnAttach
import androidx.mediarouter.app.MediaRouteButton
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastStatusCodes
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import com.localmusic.player.domain.model.RemoteStreamRoute
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song
import java.util.concurrent.Executors

/** Google SDK calls and callbacks stay on the main thread. */
internal class GoogleCastConnection(context: Context) : CastConnection {
    private var sessionManager: SessionManager? = null
    private var mediaRouter: MediaRouter? = null
    private var activeSession: CastSession? = null
    private var activeMedia: GoogleCastMediaConnection? = null
    private var ending = false
    // Set only by an explicit app or MediaRouter "Stop casting" action.
    private var terminationRequested = false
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

    private val mediaRouterCallback = object : MediaRouter.Callback() {
        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            if (closed || activeSession == null) return
            if (isExplicitCastStopReason(reason)) {
                // The framework Cast dialog reports the user's Stop casting action here.
                terminationRequested = true
            }
        }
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
            // This callback also occurs for involuntary/unconfirmed termination.
            // It is not proof that the user explicitly chose Stop casting.
            ending = true
            detachMedia()
            listener?.onEnding()
        }

        override fun onSessionEnded(session: CastSession, error: Int) {
            if (isConfirmedCastSessionEnd(terminationRequested, error)) sessionDisconnected(session)
            else sessionFailed(session, "Cast session ended unexpectedly", error)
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
            sessionFailed(session, "Cast connection interrupted", reason)
        }
    }

    init {
        try {
            CastContext.getSharedInstance(context.applicationContext, CAST_INITIALIZER)
                .addOnSuccessListener { castContext ->
                    if (!closed) {
                        val manager = castContext.sessionManager
                        val router = MediaRouter.getInstance(context.applicationContext)
                        sessionManager = manager
                        mediaRouter = router
                        activeSession = manager.currentCastSession
                        // Observe the reason supplied by the standard Cast dialog. Only
                        // UNSELECT_REASON_STOPPED represents an explicit user stop.
                        castContext.mergedSelector?.let { selector ->
                            router.addCallback(selector, mediaRouterCallback)
                        }
                        manager.addSessionManagerListener(sessionListener, CastSession::class.java)
                        // Restore receiver ownership even when the app starts with an active session.
                        if (ending && activeSession != null) manager.endCurrentSession(true)
                        else if (connected) listener?.onConnected()
                        else if (activeSession != null) listener?.onConnecting()
                        else {
                            ending = false
                            terminationRequested = false
                            listener?.onDisconnected()
                        }
                    }
                }
                .addOnFailureListener { error -> initializationFailed(error) }
        } catch (error: Exception) {
            // The controller installs its listener immediately after constructing this adapter.
            Handler(Looper.getMainLooper()).post { initializationFailed(error) }
        }
    }

    override fun endSession() {
        if (closed) return
        ending = true
        terminationRequested = true
        detachMedia()
        // Ending the receiver application stops its audio too. Sending media STOP and
        // immediately disconnecting would race that asynchronous media command.
        sessionManager?.let { manager ->
            if (manager.currentCastSession != null) manager.endCurrentSession(true)
            else {
                activeSession = null
                ending = false
                terminationRequested = false
                listener?.onDisconnected()
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        listener = null
        detachMedia()
        sessionManager?.removeSessionManagerListener(sessionListener, CastSession::class.java)
        mediaRouter?.removeCallback(mediaRouterCallback)
        mediaRouter = null
        sessionManager = null
        activeSession = null
    }

    private fun beginSession(session: CastSession) {
        if (closed) return
        detachMedia()
        activeSession = session
        ending = false
        terminationRequested = false
        listener?.onConnecting()
    }

    private fun initializationFailed(error: Exception) {
        if (closed) return
        Log.w(LOG_TAG, "Cast initialization failed", error)
        listener?.onInitializationFailed("Cast is unavailable on this device. Try reopening the app.")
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
        terminationRequested = false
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

internal fun isExplicitCastStopReason(reason: Int): Boolean =
    reason == MediaRouter.UNSELECT_REASON_STOPPED

internal fun isConfirmedCastSessionEnd(terminationRequested: Boolean, errorCode: Int): Boolean =
    terminationRequested || errorCode == 0

private const val LOG_TAG = "LocalMusicCast"
private val CAST_INITIALIZER = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "LocalMusicCastInit").apply { isDaemon = true }
}

/** The route button must not fall back to synchronous Cast initialization during composition. */
internal fun configureCastButton(context: Context, button: MediaRouteButton) {
    button.isEnabled = false
    try {
        SharedCastPlayback.get(context).ensureSessionObservation()
        CastContext.getSharedInstance(context.applicationContext, CAST_INITIALIZER)
            .addOnSuccessListener {
                button.doOnAttach {
                    try {
                        CastButtonFactory.setUpMediaRouteButton(context, button)
                        button.isEnabled = true
                    } catch (error: Exception) {
                        Log.w(LOG_TAG, "Cast button initialization failed", error)
                    }
                }
            }
            .addOnFailureListener { error -> Log.w(LOG_TAG, "Cast button unavailable", error) }
    } catch (error: Exception) {
        Log.w(LOG_TAG, "Cast button unavailable", error)
    }
}
