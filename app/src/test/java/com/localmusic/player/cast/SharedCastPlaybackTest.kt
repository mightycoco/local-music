package com.localmusic.player.cast

import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import com.localmusic.player.domain.repository.RemoteStreamController
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class SharedCastPlaybackTest {
    private val song = Song("radio", title = "Radio", artist = "", album = "", durationMillis = 0,
        dateAddedEpochSeconds = 0, folderName = "", uri = "https://example.com/live", source = SongSource.STREAM)

    @Test fun ordinaryStartupPreparationAndLeaseDisposalDoNotInitializeCast() {
        var creations = 0
        val shared = SharedCastPlayback(CastPlaybackGate()) { _, state ->
            creations++
            FakeController(state)
        }
        shared.reconcileOutstandingSession()
        shared.acquireController().apply { prepare(song); close(); play(); stopAndDisconnect() }
        assertEquals(0, creations)
    }

    @Test fun closingUiOrServiceLeasesDoesNotDisposeTheAuthoritativeController() {
        var creations = 0
        lateinit var owned: FakeController
        val shared = SharedCastPlayback(CastPlaybackGate()) { _, state ->
            creations++
            FakeController(state).also { owned = it }
        }
        val firstUi = shared.acquireController()
        firstUi.prepare(song)
        shared.ensureSessionObservation()
        shared.ensureSessionObservation()
        val service = shared.acquireController()
        val secondUi = shared.acquireController()
        firstUi.close()
        service.close()
        firstUi.prepare(null)
        firstUi.stopAndDisconnect()
        owned.state.value = RemoteStreamState(status = RemoteStreamStatus.Playing, requestedSongId = song.id)
        secondUi.pause()

        assertEquals(1, creations)
        assertEquals(listOf(song), owned.preparations)
        assertEquals(0, owned.closes)
        assertEquals(0, owned.stops)
        assertEquals(1, owned.pauses)
        assertEquals(RemoteStreamStatus.Playing, secondUi.state.value.status)
    }

    @Test fun outstandingSessionIsReconciledOnceWithoutNeedingAUiLease() {
        var creations = 0
        val gate = CastPlaybackGate(MemoryCastSessionMarker(true))
        val shared = SharedCastPlayback(gate) { _, state ->
            creations++
            FakeController(state)
        }
        assertTrue(gate.state.value.blocksLocalStart)
        shared.reconcileOutstandingSession()
        shared.reconcileOutstandingSession()
        assertEquals(1, creations)
        assertTrue(gate.state.value.blocksLocalStart)
    }

    @Test fun appVolumeCommandsReachTheSharedReceiverController() {
        lateinit var owned: FakeController
        val gate = CastPlaybackGate()
        val shared = SharedCastPlayback(gate) { _, state ->
            FakeController(state).also { owned = it }
        }
        shared.ensureSessionObservation()
        gate.sessionConnecting()

        shared.setVolume(0.67f)

        assertEquals(0.67f, owned.recordedVolume, 0.001f)
    }

    @Test fun onlyMatchingAcknowledgementsPublishLocalStopToUiObservers() {
        lateinit var owned: FakeController
        val gate = CastPlaybackGate()
        val shared = SharedCastPlayback(gate) { _, state ->
            FakeController(state).also { owned = it }
        }
        shared.ensureSessionObservation()
        gate.sessionConnecting()
        val generation = gate.requesting(song)
        owned.state.value = RemoteStreamState(status = RemoteStreamStatus.Playing,
            requestedSongId = song.id, requestedUri = song.uri)
        gate.receiverReady(generation, song.id, song.uri)

        assertFalse(shared.acknowledgeLocalStopped(generation - 1))
        assertFalse(shared.state.value.localPlaybackStopped)
        assertTrue(shared.acknowledgeLocalStopped(generation))
        assertTrue(shared.state.value.localPlaybackStopped)
        assertTrue(shared.localStopFailed(generation, "Main player did not stop"))
        assertFalse(shared.state.value.localPlaybackStopped)
        assertEquals("Main player did not stop", shared.state.value.errorMessage)
    }

    private class FakeController(override val state: MutableStateFlow<RemoteStreamState>) : RemoteStreamController {
        val preparations = mutableListOf<Song?>()
        var closes = 0
        var stops = 0
        var pauses = 0
        var recordedVolume = -1f
        override fun prepare(song: Song?) { preparations.add(song) }
        override fun play() = Unit
        override fun pause() { pauses++ }
        override fun setVolume(volume: Float) { recordedVolume = volume }
        override fun stopAndDisconnect() { stops++ }
        override fun close() { closes++ }
    }
}
