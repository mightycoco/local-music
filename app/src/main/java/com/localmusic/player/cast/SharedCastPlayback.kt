package com.localmusic.player.cast

import android.content.Context
import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.repository.RemoteStreamController
import com.localmusic.player.playback.PlaybackPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process owner; UI/service leases never detach the authoritative receiver listeners. */
internal class SharedCastPlayback(
    val gate: CastPlaybackGate,
    private val createController: (CastPlaybackGate, MutableStateFlow<RemoteStreamState>) -> RemoteStreamController
) {
    private val mutableState = MutableStateFlow(RemoteStreamState())
    val state = mutableState.asStateFlow()
    private var controller: RemoteStreamController? = null
    private var preparedSong: Song? = null

    /** Safe on ordinary startup: only a durable unresolved session initializes the SDK. */
    fun reconcileOutstandingSession() {
        if (gate.needsReconciliation) ensureSessionObservation()
    }

    /** Called when the Cast route UI is first used, before a session can be selected. */
    fun ensureSessionObservation() {
        if (controller != null) return
        com.localmusic.player.diagnostics.DiagnosticsLog.record("cast.session_observation_requested")
        controller = createController(gate, mutableState).also { owned ->
            preparedSong?.let(owned::prepare)
        }
    }

    fun setVolume(volume: Float) {
        if (gate.needsReconciliation) controller?.setVolume(volume.coerceIn(0f, 1f))
    }

    fun acknowledgeLocalStopped(generation: Long): Boolean {
        if (!gate.acknowledgeLocalStopped(generation)) return false
        val ownership = gate.state.value
        val remote = mutableState.value
        if (remote.requestedSongId == ownership.requestedSongId && remote.requestedUri == ownership.requestedUri) {
            mutableState.value = remote.copy(localPlaybackStopped = true)
        }
        return true
    }

    fun localStopFailed(generation: Long, message: String): Boolean {
        if (!gate.localStopFailed(generation, message)) return false
        mutableState.value = mutableState.value.copy(localPlaybackStopped = false, errorMessage = message)
        return true
    }

    fun acquireController(): RemoteStreamController = object : RemoteStreamController {
        private var closed = false
        override val state = this@SharedCastPlayback.state

        override fun prepare(song: Song?) {
            if (closed) return
            preparedSong = song
            com.localmusic.player.diagnostics.DiagnosticsLog.record("cast.prepare_requested")
            controller?.prepare(song)
        }

        override fun play() {
            if (!closed) {
                com.localmusic.player.diagnostics.DiagnosticsLog.record("cast.play_requested")
                controller?.play()
            }
        }

        override fun pause() {
            if (!closed) {
                com.localmusic.player.diagnostics.DiagnosticsLog.record("cast.pause_requested")
                controller?.pause()
            }
        }

        override fun setVolume(volume: Float) {
            if (!closed) this@SharedCastPlayback.setVolume(volume)
        }

        override fun stopAndDisconnect() {
            if (closed) return
            com.localmusic.player.diagnostics.DiagnosticsLog.record("cast.stop_and_disconnect_requested")
            if (controller == null && gate.needsReconciliation) ensureSessionObservation()
            controller?.stopAndDisconnect()
        }

        override fun close() {
            closed = true
        }
    }

    companion object {
        @Volatile private var shared: SharedCastPlayback? = null

        /** Obtain on the app main looper; all subsequent commands also use that looper. */
        fun get(context: Context): SharedCastPlayback = shared ?: synchronized(this) {
            shared ?: run {
                val application = context.applicationContext
                val preferences = PlaybackPreferences(
                    application.getSharedPreferences("local-music-playback", Context.MODE_PRIVATE)
                )
                val marker = object : CastSessionMarker {
                    override fun read(): Boolean = preferences.castSessionTerminationUnconfirmed()
                    override fun write(unconfirmed: Boolean): Boolean =
                        preferences.setCastSessionTerminationUnconfirmed(unconfirmed)
                }
                SharedCastPlayback(CastPlaybackGate(marker)) { gate, state ->
                    GoogleCastRemoteStreamController(
                        GoogleCastConnection(application), Dispatchers.Main.immediate, gate, state
                    )
                }.also { shared = it }
            }
        }
    }
}
