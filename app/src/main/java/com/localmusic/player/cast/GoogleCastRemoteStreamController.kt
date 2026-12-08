package com.localmusic.player.cast

import android.content.Context
import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import com.localmusic.player.domain.repository.RemoteStreamController
import java.net.URI
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GoogleCastRemoteStreamController internal constructor(
    private val connection: CastConnection,
    dispatcher: CoroutineDispatcher
) : RemoteStreamController {
    constructor(context: Context) : this(
        GoogleCastConnection(context.applicationContext),
        Dispatchers.Main.immediate
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow(RemoteStreamState())
    private var preparedSong: Song? = null
    private var activeClient: CastMediaConnection? = null
    private var activeRequest: RemoteRequest? = null
    private var loadJob: Job? = null
    private var requestGeneration = 0L
    private var closed = false

    override val state: StateFlow<RemoteStreamState> = mutableState.asStateFlow()

    init {
        connection.listener = object : CastConnection.Listener {
            override fun onConnecting() {
                clearRequest()
                preparedSong?.let { song ->
                    mutableState.value = song.toState(RemoteStreamStatus.Connecting)
                }
            }

            override fun onConnected() = loadPreparedSong()

            override fun onEnding() = reset()

            override fun onDisconnected() = reset()

            override fun onConnectionFailed(message: String) {
                clearRequest()
                mutableState.value = preparedSong?.toState(RemoteStreamStatus.Error)
                    ?.copy(errorMessage = message)
                    ?: RemoteStreamState(status = RemoteStreamStatus.Error, errorMessage = message)
            }
        }
        if (connection.connected) loadPreparedSong()
    }

    override fun prepare(song: Song?) {
        if (closed) return
        val eligibleSong = song?.takeIf(::isCastEligible)
        val unchanged = preparedSong?.id == eligibleSong?.id && preparedSong?.uri == eligibleSong?.uri
        preparedSong = eligibleSong
        if (unchanged) return
        reset()
        if (eligibleSong != null && connection.connected) loadPreparedSong()
    }

    override fun play() {
        activeClient?.play()
    }

    override fun pause() {
        activeClient?.pause()
    }

    override fun stopAndDisconnect() {
        // End the receiver application, rather than racing an asynchronous media STOP
        // against immediate sender disconnection. The standard dialog uses the same policy.
        reset()
        connection.endSession()
    }

    override fun close() {
        closed = true
        reset()
        connection.listener = null
        connection.close()
        scope.cancel()
    }

    private fun loadPreparedSong() {
        if (closed || !connection.connected) return
        val song = preparedSong ?: return
        clearRequest()
        val request = RemoteRequest(++requestGeneration, song)
        activeRequest = request
        mutableState.value = song.toState(RemoteStreamStatus.Connecting)
        loadJob = scope.launch(CoroutineExceptionHandler { _, _ ->
            fail(request, "Could not communicate with Cast device. Stop casting and try again.")
        }) {
            // Some receivers finish connecting before their media channel is available.
            var client = connection.media
            var waited = 0L
            while (client == null && waited < CLIENT_READY_TIMEOUT_MILLIS) {
                delay(POLL_MILLIS)
                if (!isCurrent(request)) return@launch
                waited += POLL_MILLIS
                client = connection.media
            }
            if (client == null) {
                fail(request, "Cast device did not provide a media connection")
                return@launch
            }
            val media = client
            activeClient = media
            media.onStatusUpdated = {
                if (isCurrent(request) && activeClient === media) updateFromMediaStatus(request, media)
            }
            // Rejoining an already playing stream must not restart it.
            if (media.snapshot.status in ACTIVE_STATUSES && media.snapshot.uri == song.uri) {
                updateFromMediaStatus(request, media)
                media.requestStatus()
                if (mutableState.value.status in READY_STATUSES) return@launch
            }
            var shouldLoad = mutableState.value.status != RemoteStreamStatus.Buffering

            for (attempt in 0..1) {
                if (!isCurrent(request)) return@launch
                var result: CastCommandResult? = null
                var awaitingResult = true
                if (shouldLoad) {
                    media.load(song) { response ->
                        if (isCurrent(request) && awaitingResult) result = response
                    }
                }
                var elapsed = 0L
                while (isCurrent(request) && elapsed < LOAD_TIMEOUT_MILLIS) {
                    val status = mutableState.value.status
                    if (status == RemoteStreamStatus.Playing || status == RemoteStreamStatus.Paused ||
                        status == RemoteStreamStatus.Error
                    ) {
                        awaitingResult = false
                        return@launch
                    }
                    val failure = result?.takeUnless { it.success }
                    if (failure != null && status != RemoteStreamStatus.Buffering) break
                    // An accepted LOAD is not proof of playback. Refresh status if the
                    // receiver has not delivered its initial status notification.
                    if (elapsed == STATUS_REFRESH_MILLIS) media.requestStatus()
                    delay(POLL_MILLIS)
                    elapsed += POLL_MILLIS
                }
                awaitingResult = false
                if (!isCurrent(request)) return@launch
                // Recheck at the deadline before considering another LOAD.
                if (mutableState.value.status in READY_STATUSES) {
                    return@launch
                }
                val failure = result?.takeUnless { it.success }
                val buffering = mutableState.value.status == RemoteStreamStatus.Buffering
                val retryable = !buffering && (failure?.retryable ?: true)
                if (attempt == 1 || !retryable) {
                    fail(request, failure?.message ?: "Cast device did not start the stream. Stop casting and try again.")
                    return@launch
                }
                delay(RETRY_DELAY_MILLIS)
                // A delayed status may arrive while backing off. Never restart it.
                if (!isCurrent(request) || mutableState.value.status in READY_STATUSES ||
                    mutableState.value.status == RemoteStreamStatus.Error
                ) return@launch
                shouldLoad = mutableState.value.status != RemoteStreamStatus.Buffering
            }
        }
    }

    private fun updateFromMediaStatus(request: RemoteRequest, client: CastMediaConnection) {
        val snapshot = client.snapshot
        // A terminal IDLE status may omit mediaInfo after a remote stop.
        if (snapshot.status == RemoteStreamStatus.Unavailable && snapshot.uri == null &&
            mutableState.value.status in ACTIVE_STATUSES
        ) {
            reset()
            return
        }
        if (snapshot.uri != request.song.uri) return
        when (snapshot.status) {
            RemoteStreamStatus.Playing, RemoteStreamStatus.Paused, RemoteStreamStatus.Buffering ->
                mutableState.value = request.song.toState(snapshot.status)
            RemoteStreamStatus.Error ->
                fail(request, snapshot.errorMessage ?: "Cast device could not play the stream")
            RemoteStreamStatus.Unavailable -> {
                // IDLE after playback (including a stop from Google Home) must not leave
                // the app showing Playing. Initial IDLE before LOAD is normal.
                if (mutableState.value.status in ACTIVE_STATUSES) reset()
            }
            else -> Unit
        }
    }

    private fun isCurrent(request: RemoteRequest): Boolean =
        !closed && activeRequest == request && connection.connected

    private fun fail(request: RemoteRequest, message: String) {
        if (isCurrent(request)) {
            mutableState.value = request.song.toState(RemoteStreamStatus.Error).copy(errorMessage = message)
        }
    }

    private fun clearRequest() {
        activeRequest = null
        loadJob?.cancel()
        loadJob = null
        activeClient?.onStatusUpdated = null
        activeClient = null
    }

    private fun reset() {
        clearRequest()
        mutableState.value = RemoteStreamState()
    }

    private fun Song.toState(status: RemoteStreamStatus) = RemoteStreamState(
        status = status,
        route = connection.route,
        requestedSongId = id,
        requestedUri = uri
    )

    private data class RemoteRequest(val generation: Long, val song: Song)

    private companion object {
        const val POLL_MILLIS = 250L
        const val CLIENT_READY_TIMEOUT_MILLIS = 5_000L
        const val STATUS_REFRESH_MILLIS = 5_000L
        const val LOAD_TIMEOUT_MILLIS = 20_000L
        const val RETRY_DELAY_MILLIS = 1_000L
        val READY_STATUSES = setOf(RemoteStreamStatus.Playing, RemoteStreamStatus.Paused)
        val ACTIVE_STATUSES = setOf(RemoteStreamStatus.Playing, RemoteStreamStatus.Paused, RemoteStreamStatus.Buffering)
    }
}

private fun isCastEligible(song: Song): Boolean =
    song.source == SongSource.STREAM &&
        runCatching { URI(song.uri).scheme?.lowercase() in setOf("http", "https") }.getOrDefault(false)
