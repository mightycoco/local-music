package com.localmusic.player.cast

import com.localmusic.player.domain.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Session ownership outlives media-status messages and individual UI controllers. */
internal class CastPlaybackGate(private val marker: CastSessionMarker = MemoryCastSessionMarker()) {
    enum class Phase { None, Connecting, Remote, Stopping, Uncertain }

    data class State(
        val phase: Phase = Phase.None,
        val generation: Long = 0,
        val requestedSongId: String? = null,
        val requestedUri: String? = null,
        val localHandoffComplete: Boolean = false,
        val allowExistingLocalFallback: Boolean = false,
        val handoffFailed: Boolean = false,
        val errorMessage: String? = null
    ) {
        val blocksPreview: Boolean get() = phase != Phase.None
        val blocksLocalStart: Boolean get() = phase != Phase.None
        /** Local engines are released only after the receiver is ready, once per handoff. */
        val requiresLocalHandoff: Boolean
            get() = phase == Phase.Remote && !localHandoffComplete && !handoffFailed
    }

    private var terminationUnconfirmed = marker.read()
    private val mutableState = MutableStateFlow(
        if (terminationUnconfirmed) State(phase = Phase.Uncertain) else State()
    )
    val state: StateFlow<State> = mutableState.asStateFlow()
    val needsReconciliation: Boolean get() = terminationUnconfirmed

    fun sessionConnecting() {
        val previous = state.value
        publishWithMarker(previous.copy(
            phase = Phase.Connecting,
            generation = previous.generation + 1,
            localHandoffComplete = false,
            allowExistingLocalFallback = previous.phase == Phase.None || previous.allowExistingLocalFallback,
            handoffFailed = false,
            errorMessage = null
        ))
    }

    fun sessionConnected() {
        if (state.value.phase == Phase.None) sessionConnecting()
    }

    fun requesting(song: Song): Long {
        val previous = state.value
        publishWithMarker(previous.copy(
            phase = Phase.Connecting,
            generation = previous.generation + 1,
            requestedSongId = song.id,
            requestedUri = song.uri,
            localHandoffComplete = false,
            handoffFailed = false,
            errorMessage = null
        ))
        return state.value.generation
    }

    fun observingExistingSession(): Long {
        publishWithMarker(State(
            phase = Phase.Uncertain,
            generation = state.value.generation + 1
        ))
        return state.value.generation
    }

    /** A receiver's accepted LOAD or initial buffering is deliberately insufficient. */
    fun receiverReady(generation: Long, songId: String?, uri: String?) {
        val previous = state.value
        if (previous.generation != generation || previous.phase == Phase.Stopping || previous.handoffFailed) return
        if (previous.requestedUri != null && previous.requestedUri != uri) return
        if (previous.requestedSongId != null && previous.requestedSongId != songId) return
        publishWithMarker(previous.copy(
            phase = Phase.Remote,
            requestedSongId = songId,
            requestedUri = uri,
            allowExistingLocalFallback = false,
            errorMessage = null
        ))
    }

    /** Only the service may acknowledge its completed stop barrier for this request. */
    fun acknowledgeLocalStopped(generation: Long): Boolean {
        val previous = state.value
        if (previous.generation != generation || previous.phase != Phase.Remote || previous.handoffFailed) return false
        mutableState.value = previous.copy(localHandoffComplete = true)
        return true
    }

    fun localStopFailed(generation: Long, message: String): Boolean {
        val previous = state.value
        if (previous.generation != generation || previous.phase != Phase.Remote) return false
        mutableState.value = previous.copy(
            phase = Phase.Uncertain,
            localHandoffComplete = false,
            allowExistingLocalFallback = false,
            handoffFailed = true,
            errorMessage = message
        )
        return true
    }

    fun stopping() {
        val previous = state.value
        publishWithMarker(previous.copy(
            phase = Phase.Stopping,
            generation = previous.generation + 1,
            allowExistingLocalFallback = false,
            localHandoffComplete = false,
            errorMessage = null
        ))
    }

    fun uncertain(message: String? = null) {
        val previous = state.value
        publishWithMarker(previous.copy(
            phase = if (previous.phase == Phase.Stopping) Phase.Stopping else Phase.Uncertain,
            errorMessage = message
        ))
    }

    /** Only confirmed SDK termination/no-session reconciliation clears the durable marker. */
    fun sessionEnded() {
        val nextGeneration = state.value.generation + 1
        if (!terminationUnconfirmed && state.value.phase == Phase.None) {
            mutableState.value = State(generation = nextGeneration)
            return
        }
        if (marker.write(false)) {
            terminationUnconfirmed = false
            mutableState.value = State(generation = nextGeneration)
        } else {
            mutableState.value = State(
                phase = Phase.Uncertain,
                generation = nextGeneration,
                errorMessage = "Could not save Cast session termination. Try stopping casting again."
            )
        }
    }

    private fun publishWithMarker(next: State) {
        if (!terminationUnconfirmed && !marker.write(true)) {
            mutableState.value = next.copy(
                phase = Phase.Uncertain,
                allowExistingLocalFallback = false,
                errorMessage = "Could not save Cast session ownership. Stop casting and try again."
            )
            return
        }
        terminationUnconfirmed = true
        mutableState.value = next
    }
}

internal interface CastSessionMarker {
    fun read(): Boolean
    fun write(unconfirmed: Boolean): Boolean
}

internal class MemoryCastSessionMarker(private var pending: Boolean = false) : CastSessionMarker {
    override fun read(): Boolean = pending
    override fun write(unconfirmed: Boolean): Boolean {
        pending = unconfirmed
        return true
    }
}
