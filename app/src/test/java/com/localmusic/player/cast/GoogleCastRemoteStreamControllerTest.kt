package com.localmusic.player.cast

import com.localmusic.player.domain.model.RemoteStreamRoute
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GoogleCastRemoteStreamControllerTest {
    private val song = Song(
        id = "station",
        uri = "https://example.com/live.mp3",
        title = "Station",
        artist = "Example",
        album = "",
        durationMillis = 0,
        dateAddedEpochSeconds = 0,
        folderName = "Online streams",
        source = SongSource.STREAM
    )

    @Test
    fun receiverVolumeIsAdoptedAndAppChangesUpdateReceiverMasterVolume() = runTest {
        fixture().use { fixture ->
            fixture.controller.prepare(song)
            runCurrent()
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)

            assertEquals(0.42f, fixture.controller.state.value.volume!!, 0.001f)
            fixture.controller.setVolume(0.73f)

            assertEquals(listOf(0.73f), fixture.connection.volumeChanges)
            assertEquals(0.73f, fixture.controller.state.value.volume!!, 0.001f)
        }
    }

    @Test
    fun externalReceiverVolumeChangesUpdateObservedState() = runTest {
        fixture().use { fixture ->
            fixture.controller.prepare(song)
            runCurrent()
            fixture.connection.volume = 0.81f
            fixture.connection.listener?.onVolumeChanged(0.81f)

            assertEquals(0.81f, fixture.controller.state.value.volume!!, 0.001f)
        }
    }

    @Test
    fun oneDeviceSelectionWaitsForDelayedMediaChannel() = runTest {
        fixture(connected = false, mediaReady = false).use { fixture ->
            fixture.controller.prepare(song)
            fixture.connection.connect()
            runCurrent()
            advanceTimeBy(1_000)
            fixture.connection.media = fixture.media
            advanceTimeBy(500)
            runCurrent()

            assertEquals(listOf(song), fixture.media.loads.map { it.song })
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            assertEquals(RemoteStreamStatus.Playing, fixture.controller.state.value.status)
        }
    }

    @Test
    fun transientLoadFailureRecoversWithoutSelectingDeviceAgain() = runTest {
        fixture().use { fixture ->
            fixture.controller.prepare(song)
            runCurrent()
            fixture.media.loads.single().reply(transientFailure)
            advanceTimeBy(2_000)
            runCurrent()

            assertEquals(2, fixture.media.loads.size)
            fixture.media.loads.last().reply(CastCommandResult(success = true))
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            advanceUntilIdle()

            assertEquals(RemoteStreamStatus.Playing, fixture.controller.state.value.status)
            assertEquals(2, fixture.media.loads.size)
        }
    }

    @Test
    fun transientFailuresAreBoundedAndReported() = runTest {
        fixture().use { fixture ->
            fixture.media.automaticLoadResult = transientFailure
            fixture.controller.prepare(song)
            advanceUntilIdle()

            assertEquals(2, fixture.media.loads.size)
            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            assertEquals(transientFailure.message, fixture.controller.state.value.errorMessage)
        }
    }

    @Test
    fun missingLoadAndStatusCallbacksCannotLeaveConnectingForever() = runTest {
        fixture().use { fixture ->
            fixture.controller.prepare(song)
            advanceUntilIdle()

            assertEquals(2, fixture.media.loads.size)
            assertTrue(fixture.media.statusRequests > 0)
            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            assertTrue(fixture.controller.state.value.errorMessage.orEmpty().isNotBlank())
        }
    }

    @Test
    fun acceptedLoadWaitsForMatchingReceiverPlayback() = runTest {
        fixture().use { fixture ->
            fixture.controller.prepare(song)
            runCurrent()
            fixture.media.loads.single().reply(CastCommandResult(success = true))
            runCurrent()

            assertEquals(RemoteStreamStatus.Connecting, fixture.controller.state.value.status)
            fixture.media.emit("https://example.com/old.mp3", RemoteStreamStatus.Playing)
            assertEquals(RemoteStreamStatus.Connecting, fixture.controller.state.value.status)
            fixture.media.emit(song.uri, RemoteStreamStatus.Buffering)
            assertEquals(RemoteStreamStatus.Buffering, fixture.controller.state.value.status)
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            assertEquals(RemoteStreamStatus.Playing, fixture.controller.state.value.status)
            assertEquals(song.id, fixture.controller.state.value.requestedSongId)
        }
    }

    @Test
    fun statusRefreshRecoversMissingInitialNotificationWithoutReload() = runTest {
        fixture().use { fixture ->
            fixture.media.automaticLoadResult = CastCommandResult(success = true)
            fixture.media.onRequestStatus = {
                fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            }
            fixture.controller.prepare(song)
            advanceUntilIdle()

            assertEquals(1, fixture.media.loads.size)
            assertTrue(fixture.media.statusRequests > 0)
            assertEquals(RemoteStreamStatus.Playing, fixture.controller.state.value.status)
        }
    }

    @Test
    fun playbackArrivingDuringBackoffPreventsSecondLoad() = runTest {
        fixture().use { fixture ->
            fixture.media.automaticLoadResult = transientFailure
            fixture.controller.prepare(song)
            runCurrent()
            advanceTimeBy(500)
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            advanceUntilIdle()

            assertEquals(1, fixture.media.loads.size)
            assertEquals(RemoteStreamStatus.Playing, fixture.controller.state.value.status)
        }
    }

    @Test
    fun rejectedStreamIsReportedWithoutRetry() = runTest {
        fixture().use { fixture ->
            fixture.media.automaticLoadResult = CastCommandResult(
                success = false,
                message = "Receiver rejected this media format"
            )
            fixture.controller.prepare(song)
            advanceUntilIdle()

            assertEquals(1, fixture.media.loads.size)
            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            assertEquals("Receiver rejected this media format", fixture.controller.state.value.errorMessage)
        }
    }

    @Test
    fun oldSongCallbacksCannotFailOrConfirmNewSong() = runTest {
        fixture().use { fixture ->
            val nextSong = song.copy(id = "next", uri = "https://example.com/next.mp3")
            fixture.controller.prepare(song)
            runCurrent()
            val oldLoad = fixture.media.loads.single()
            val oldStatusCallback = fixture.media.onStatusUpdated!!
            fixture.controller.prepare(nextSong)
            runCurrent()

            oldLoad.reply(CastCommandResult(success = false, message = "Old failure"))
            fixture.media.snapshot = CastMediaSnapshot(song.uri, RemoteStreamStatus.Playing)
            oldStatusCallback()
            fixture.media.onStatusUpdated?.invoke()
            advanceTimeBy(500)
            assertEquals(nextSong.id, fixture.controller.state.value.requestedSongId)
            assertEquals(RemoteStreamStatus.Connecting, fixture.controller.state.value.status)

            fixture.media.emit(nextSong.uri, RemoteStreamStatus.Playing)
            assertEquals(RemoteStreamStatus.Playing, fixture.controller.state.value.status)
            assertEquals(2, fixture.media.loads.size)
        }
    }

    @Test
    fun sessionEndDisconnectAndCloseCancelRetryAndIgnoreLateCallbacks() = runTest {
        for (event in listOf("ending", "disconnected", "closed")) {
            fixture().use { fixture ->
                fixture.controller.prepare(song)
                runCurrent()
                val oldLoad = fixture.media.loads.single()
                val oldStatusCallback = fixture.media.onStatusUpdated!!
                oldLoad.reply(transientFailure)
                advanceTimeBy(500)

                when (event) {
                    "ending" -> fixture.connection.endSession()
                    "disconnected" -> fixture.connection.disconnect()
                    "closed" -> fixture.controller.close()
                }
                oldLoad.reply(CastCommandResult(success = false, message = "Late failure"))
                fixture.media.snapshot = CastMediaSnapshot(song.uri, RemoteStreamStatus.Playing)
                oldStatusCallback()
                advanceUntilIdle()

                assertEquals(event, 1, fixture.media.loads.size)
                assertEquals(event, RemoteStreamStatus.Unavailable, fixture.controller.state.value.status)
                assertNull(event, fixture.media.onStatusUpdated)
            }
        }
    }

    @Test
    fun stopEndsReceiverSessionAndCancelsPendingLoadRecovery() = runTest {
        fixture().use { fixture ->
            fixture.controller.prepare(song)
            runCurrent()
            val oldLoad = fixture.media.loads.single()
            oldLoad.reply(transientFailure)
            advanceTimeBy(500)

            fixture.controller.stopAndDisconnect()
            oldLoad.reply(CastCommandResult(success = true))
            advanceUntilIdle()

            assertEquals(1, fixture.connection.endSessionCalls)
            assertEquals(1, fixture.media.loads.size)
            assertEquals(RemoteStreamStatus.Unavailable, fixture.controller.state.value.status)
        }
    }

    @Test
    fun reconnectAdoptsSamePlayingStreamWithoutRestartingIt() = runTest {
        fixture(connected = false).use { fixture ->
            fixture.controller.prepare(song)
            fixture.media.snapshot = CastMediaSnapshot(song.uri, RemoteStreamStatus.Playing)
            fixture.connection.connect()
            advanceUntilIdle()

            assertTrue(fixture.media.loads.isEmpty())
            assertEquals(RemoteStreamStatus.Playing, fixture.controller.state.value.status)
            fixture.controller.pause()
            fixture.controller.play()
            assertEquals(1, fixture.media.pauseCalls)
            assertEquals(1, fixture.media.playCalls)
        }
    }

    @Test
    fun cachedReceiverErrorDoesNotAbortFreshLoadOfSameStream() = runTest {
        fixture().use { fixture ->
            fixture.media.snapshot = CastMediaSnapshot(
                song.uri,
                RemoteStreamStatus.Error,
                "Failure from the previous session"
            )
            fixture.media.automaticLoadResult = CastCommandResult(success = true)
            fixture.controller.prepare(song)
            runCurrent()

            assertEquals(1, fixture.media.loads.size)
            assertEquals(RemoteStreamStatus.Connecting, fixture.controller.state.value.status)
            assertNull(fixture.controller.state.value.errorMessage)
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            advanceUntilIdle()
            assertEquals(RemoteStreamStatus.Playing, fixture.controller.state.value.status)
        }
    }

    @Test
    fun reconnectToBufferingStreamHasFiniteTimeoutWithoutReload() = runTest {
        fixture(connected = false).use { fixture ->
            fixture.controller.prepare(song)
            fixture.media.snapshot = CastMediaSnapshot(song.uri, RemoteStreamStatus.Buffering)
            fixture.connection.connect()
            runCurrent()
            assertEquals(RemoteStreamStatus.Buffering, fixture.controller.state.value.status)

            advanceUntilIdle()

            assertTrue(fixture.media.loads.isEmpty())
            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            assertTrue(fixture.controller.state.value.errorMessage.orEmpty().isNotBlank())
        }
    }

    @Test
    fun bufferingDuringRetryBackoffHasFiniteTimeoutWithoutSecondLoad() = runTest {
        fixture().use { fixture ->
            fixture.media.automaticLoadResult = transientFailure
            fixture.controller.prepare(song)
            runCurrent()
            advanceTimeBy(500)
            fixture.media.emit(song.uri, RemoteStreamStatus.Buffering)
            advanceUntilIdle()

            assertEquals(1, fixture.media.loads.size)
            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            assertTrue(fixture.controller.state.value.errorMessage.orEmpty().isNotBlank())
        }
    }

    @Test
    fun unavailableMediaChannelReportsFailureInsteadOfWaitingForever() = runTest {
        fixture(mediaReady = false).use { fixture ->
            fixture.controller.prepare(song)
            advanceUntilIdle()

            assertTrue(fixture.media.loads.isEmpty())
            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            assertEquals(song.id, fixture.controller.state.value.requestedSongId)
        }
    }

    @Test
    fun disconnectWhileWaitingForMediaChannelDoesNotLoadWhenChannelArrives() = runTest {
        fixture(mediaReady = false).use { fixture ->
            fixture.controller.prepare(song)
            runCurrent()
            fixture.connection.disconnect()
            fixture.connection.media = fixture.media
            advanceUntilIdle()

            assertTrue(fixture.media.loads.isEmpty())
            assertEquals(RemoteStreamStatus.Unavailable, fixture.controller.state.value.status)
        }
    }

    @Test
    fun receiverStopClearsPreviouslyPlayingState() = runTest {
        for (stoppedUri in listOf(song.uri, null)) {
            fixture().use { fixture ->
                fixture.controller.prepare(song)
                runCurrent()
                fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
                fixture.media.emit(stoppedUri, RemoteStreamStatus.Unavailable)
                advanceUntilIdle()

                assertEquals(RemoteStreamStatus.Unavailable, fixture.controller.state.value.status)
                assertEquals(1, fixture.media.loads.size)
            }
        }
    }

    @Test
    fun mediaChannelExceptionIsReportedWithoutCrashingOrRetrying() = runTest {
        fixture().use { fixture ->
            fixture.media.onRequestStatus = { throw IllegalStateException("Channel closed") }
            fixture.controller.prepare(song)
            advanceUntilIdle()

            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            assertEquals(1, fixture.media.loads.size)
            assertTrue(fixture.controller.state.value.errorMessage.orEmpty().isNotBlank())
        }
    }

    @Test
    fun matchingPlayingOrPausedReceiverRequiresAcknowledgementOfTheLocalStop() = runTest {
        for (status in listOf(RemoteStreamStatus.Playing, RemoteStreamStatus.Paused)) {
            fixture(connected = false).use { fixture ->
                fixture.controller.prepare(song)
                fixture.connection.connect()
                runCurrent()
                val gate = fixture.controller.gate
                val generation = gate.state.value.generation
                fixture.media.loads.single().reply(CastCommandResult(success = true))
                fixture.media.emit(song.uri, RemoteStreamStatus.Buffering)
                assertEquals(CastPlaybackGate.Phase.Connecting, gate.state.value.phase)
                assertTrue(gate.state.value.allowExistingLocalFallback)

                fixture.media.emit(song.uri, status)
                assertEquals(CastPlaybackGate.Phase.Remote, gate.state.value.phase)
                assertFalse(gate.state.value.localHandoffComplete)
                assertTrue(gate.acknowledgeLocalStopped(generation))
                fixture.media.emit(song.uri, RemoteStreamStatus.Buffering)
                assertTrue(gate.state.value.localHandoffComplete)
                assertTrue(fixture.controller.state.value.localPlaybackStopped)
                assertEquals(CastPlaybackGate.Phase.Remote, gate.state.value.phase)
            }
        }
    }

    @Test
    fun locallyUnavailableStateDoesNotReleaseTheGateBeforeSessionEnd() = runTest {
        val marker = MemoryCastSessionMarker()
        fixture(connected = false, gate = CastPlaybackGate(marker)).use { fixture ->
            fixture.controller.prepare(song)
            fixture.connection.connect()
            runCurrent()
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            val lateStatus = fixture.media.onStatusUpdated!!
            fixture.controller.stopAndDisconnect()

            assertEquals(RemoteStreamStatus.Unavailable, fixture.controller.state.value.status)
            assertEquals(CastPlaybackGate.Phase.Stopping, fixture.controller.gate.state.value.phase)
            assertTrue(marker.read())
            lateStatus()
            assertEquals(CastPlaybackGate.Phase.Stopping, fixture.controller.gate.state.value.phase)
            fixture.connection.disconnect()
            assertEquals(CastPlaybackGate.Phase.None, fixture.controller.gate.state.value.phase)
            assertFalse(marker.read())
        }
    }

    @Test
    fun restartReconcilesTheSurvivingReceiverWithoutReplacingItsDifferentStream() = runTest {
        val marker = MemoryCastSessionMarker(true)
        fixture(connected = false, gate = CastPlaybackGate(marker)).use { fixture ->
            fixture.controller.prepare(song)
            val survivingUri = "https://example.com/surviving-receiver-stream"
            fixture.media.snapshot = CastMediaSnapshot(survivingUri, RemoteStreamStatus.Paused)
            fixture.connection.connect()
            advanceUntilIdle()

            assertTrue(fixture.media.loads.isEmpty())
            assertEquals(RemoteStreamStatus.Paused, fixture.controller.state.value.status)
            assertEquals(survivingUri, fixture.controller.gate.state.value.requestedUri)
            assertNull(fixture.controller.gate.state.value.requestedSongId)
            assertEquals(CastPlaybackGate.Phase.Remote, fixture.controller.gate.state.value.phase)
            assertFalse(fixture.controller.gate.state.value.allowExistingLocalFallback)
            assertTrue(marker.read())
        }
    }

    @Test
    fun receiverStopAndConnectionLossKeepOwnershipUntilConfirmedSessionTermination() = runTest {
        fixture(connected = false).use { fixture ->
            fixture.controller.prepare(song)
            fixture.connection.connect()
            runCurrent()
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            val gate = fixture.controller.gate
            gate.acknowledgeLocalStopped(gate.state.value.generation)
            fixture.media.emit(null, RemoteStreamStatus.Unavailable)
            assertEquals(CastPlaybackGate.Phase.Uncertain, gate.state.value.phase)
            assertTrue(gate.state.value.blocksPreview)
            assertFalse(gate.state.value.allowExistingLocalFallback)
            fixture.connection.listener?.onConnectionFailed("Connection interrupted")
            assertEquals(CastPlaybackGate.Phase.Uncertain, gate.state.value.phase)
            fixture.controller.close()
            assertTrue(gate.needsReconciliation)
        }
    }

    @Test
    fun castInitializationFailureBlocksOnlyAnUnresolvedPreviousSession() = runTest {
        for (pending in listOf(false, true)) {
            fixture(connected = false, gate = CastPlaybackGate(MemoryCastSessionMarker(pending))).use { fixture ->
                fixture.connection.listener?.onInitializationFailed("Cast unavailable")
                assertEquals(pending, fixture.controller.gate.state.value.blocksLocalStart)
                assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            }
        }
    }

    @Test
    fun failedOwnershipPersistenceDoesNotSendAReceiverLoad() = runTest {
        val gate = CastPlaybackGate(object : CastSessionMarker {
            override fun read() = false
            override fun write(unconfirmed: Boolean) = false
        })
        fixture(connected = false, gate = gate).use { fixture ->
            fixture.controller.prepare(song)
            fixture.connection.connect()
            advanceUntilIdle()
            assertTrue(fixture.media.loads.isEmpty())
            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
            assertTrue(gate.state.value.blocksLocalStart)
        }
    }

    @Test
    fun failedConnectionAttemptReleasesTentativeCastOwnershipForLocalPlayback() = runTest {
        val marker = MemoryCastSessionMarker()
        fixture(connected = false, gate = CastPlaybackGate(marker)).use { fixture ->
            fixture.controller.prepare(song)
            fixture.connection.connect()
            runCurrent()

            assertTrue(fixture.controller.gate.state.value.allowExistingLocalFallback)
            fixture.connection.connected = false
            fixture.connection.listener?.onConnectionFailed("Could not connect to Cast device")

            assertEquals(CastPlaybackGate.Phase.None, fixture.controller.gate.state.value.phase)
            assertFalse(fixture.controller.gate.state.value.blocksLocalStart)
            assertFalse(marker.read())
            assertEquals(RemoteStreamStatus.Error, fixture.controller.state.value.status)
        }
    }

    @Test
    fun connectionFailureAfterReceiverOwnershipRemainsFailClosed() = runTest {
        fixture().use { fixture ->
            fixture.controller.prepare(song)
            runCurrent()
            fixture.media.emit(song.uri, RemoteStreamStatus.Playing)
            val gate = fixture.controller.gate
            gate.acknowledgeLocalStopped(gate.state.value.generation)
            fixture.connection.connected = false
            fixture.connection.listener?.onConnectionFailed("Connection interrupted")

            assertEquals(CastPlaybackGate.Phase.Uncertain, gate.state.value.phase)
            assertTrue(gate.state.value.blocksLocalStart)
            assertFalse(gate.state.value.allowExistingLocalFallback)
        }
    }

    private fun TestScope.fixture(
        connected: Boolean = true,
        mediaReady: Boolean = true,
        gate: CastPlaybackGate = CastPlaybackGate()
    ): Fixture {
        val media = FakeMedia()
        val connection = FakeConnection(connected, if (mediaReady) media else null)
        return Fixture(
            connection,
            media,
            GoogleCastRemoteStreamController(connection, StandardTestDispatcher(testScheduler), gate)
        )
    }

    private data class Fixture(
        val connection: FakeConnection,
        val media: FakeMedia,
        val controller: GoogleCastRemoteStreamController
    ) : AutoCloseable {
        override fun close() = controller.close()
    }

    private class FakeConnection(
        override var connected: Boolean,
        override var media: CastMediaConnection?
    ) : CastConnection {
        override val route = RemoteStreamRoute("speaker", "Test speaker")
        override var volume: Float? = 0.42f
        override var listener: CastConnection.Listener? = null
        val volumeChanges = mutableListOf<Float>()
        override fun setVolume(volume: Float) {
            this.volume = volume
            volumeChanges += volume
            listener?.onVolumeChanged(volume)
        }
        var endSessionCalls = 0

        fun connect() {
            listener?.onConnecting()
            connected = true
            listener?.onConnected()
        }

        fun disconnect() {
            connected = false
            listener?.onDisconnected()
        }

        override fun endSession() {
            endSessionCalls++
            connected = false
            listener?.onEnding()
        }

        override fun close() = Unit
    }

    private class FakeMedia : CastMediaConnection {
        override var snapshot = CastMediaSnapshot()
        override var onStatusUpdated: (() -> Unit)? = null
        val loads = mutableListOf<Load>()
        var automaticLoadResult: CastCommandResult? = null
        var onRequestStatus: (() -> Unit)? = null
        var statusRequests = 0
        var playCalls = 0
        var pauseCalls = 0

        override fun load(song: Song, onResult: (CastCommandResult) -> Unit) {
            loads += Load(song, onResult)
            automaticLoadResult?.let(onResult)
        }

        override fun requestStatus() {
            statusRequests++
            onRequestStatus?.invoke()
        }

        override fun play() {
            playCalls++
        }

        override fun pause() {
            pauseCalls++
        }

        fun emit(uri: String?, status: RemoteStreamStatus) {
            snapshot = CastMediaSnapshot(uri, status)
            onStatusUpdated?.invoke()
        }
    }

    private data class Load(val song: Song, val reply: (CastCommandResult) -> Unit)

    private val transientFailure = CastCommandResult(
        success = false,
        retryable = true,
        message = "Receiver is temporarily unavailable"
    )
}
