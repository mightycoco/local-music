package com.localmusic.player.cast

import androidx.mediarouter.media.MediaRouter
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import org.junit.Assert.*
import org.junit.Test

class CastPlaybackGateTest {
    private val song = Song("radio", title = "Radio", artist = "", album = "", durationMillis = 0,
        dateAddedEpochSeconds = 0, folderName = "", uri = "https://example.com/live", source = SongSource.STREAM)

    @Test fun explicitStopConfirmsSessionEndEvenWhenSdkReportsNonZeroStatus() {
        assertTrue(isConfirmedCastSessionEnd(terminationRequested = true, errorCode = 15))
        assertTrue(isConfirmedCastSessionEnd(terminationRequested = true, errorCode = 0))
    }

    @Test fun frameworkEndingCallbackAloneDoesNotConfirmAnErroredSessionEnd() {
        // onSessionEnding is also delivered for involuntary termination.
        assertFalse(isConfirmedCastSessionEnd(terminationRequested = false, errorCode = 15))
        assertTrue(isConfirmedCastSessionEnd(terminationRequested = false, errorCode = 0))
    }

    @Test fun onlyMediaRouterStopReasonMarksAnExplicitUserStop() {
        assertTrue(isExplicitCastStopReason(MediaRouter.UNSELECT_REASON_STOPPED))
        assertFalse(isExplicitCastStopReason(MediaRouter.UNSELECT_REASON_DISCONNECTED))
        assertFalse(isExplicitCastStopReason(MediaRouter.UNSELECT_REASON_ROUTE_CHANGED))
        assertFalse(isExplicitCastStopReason(MediaRouter.UNSELECT_REASON_UNKNOWN))
    }

    @Test fun stopIntentIsBoundToTheDeviceWhoseRouteWasUnselected() {
        assertTrue(isMatchingCastStopRoute("receiver-a", "receiver-a"))
        assertFalse(isMatchingCastStopRoute("receiver-b", "receiver-a"))
        assertFalse(isMatchingCastStopRoute(null, "receiver-a"))
    }

    @Test fun lateExplicitStopCompletesOnlyTheSameSessionAfterAnErroredEnd() {
        assertTrue(shouldDisconnectAfterLateExplicitStop(endedWithError = true, sameSession = true))
        assertFalse(shouldDisconnectAfterLateExplicitStop(endedWithError = false, sameSession = true))
        assertFalse(shouldDisconnectAfterLateExplicitStop(endedWithError = true, sameSession = false))
    }

    @Test fun erroredEndCanBeConfirmedByAStopCallbackArrivingAfterInitialization() {
        val pendingStoppedDeviceId = "receiver-a"
        assertTrue(isMatchingCastStopRoute(pendingStoppedDeviceId, "receiver-a"))
        assertFalse(isMatchingCastStopRoute(pendingStoppedDeviceId, "receiver-b"))
    }

    @Test fun connectionKeepsOnlyExistingFallbackUntilMatchingReceiverIsReadyAndStopIsAcknowledged() {
        val marker = MemoryCastSessionMarker()
        val gate = CastPlaybackGate(marker)
        assertFalse(gate.state.value.blocksLocalStart)
        gate.sessionConnecting()
        val generation = gate.requesting(song)

        assertTrue(marker.read())
        assertTrue(gate.state.value.blocksPreview)
        assertTrue(gate.state.value.blocksLocalStart)
        assertTrue(gate.state.value.allowExistingLocalFallback)
        assertFalse(gate.acknowledgeLocalStopped(generation))
        gate.receiverReady(generation, song.id, "https://example.com/old")
        assertEquals(CastPlaybackGate.Phase.Connecting, gate.state.value.phase)

        gate.receiverReady(generation, song.id, song.uri)
        assertEquals(CastPlaybackGate.Phase.Remote, gate.state.value.phase)
        assertFalse(gate.state.value.localHandoffComplete)
        assertFalse(gate.state.value.allowExistingLocalFallback)
        assertTrue(gate.acknowledgeLocalStopped(generation))
        assertTrue(gate.state.value.localHandoffComplete)
    }

    @Test fun delayedAcknowledgementsCannotTransferANewerRequestOrAStoppingSession() {
        val gate = CastPlaybackGate()
        gate.sessionConnecting()
        val old = gate.requesting(song)
        gate.receiverReady(old, song.id, song.uri)
        val nextSong = song.copy(id = "other", uri = "https://example.com/other")
        val next = gate.requesting(nextSong)
        assertFalse(gate.acknowledgeLocalStopped(old))
        gate.receiverReady(old, song.id, song.uri)
        assertEquals(nextSong.id, gate.state.value.requestedSongId)
        assertEquals(CastPlaybackGate.Phase.Connecting, gate.state.value.phase)
        gate.receiverReady(next, nextSong.id, nextSong.uri)
        gate.stopping()
        assertFalse(gate.acknowledgeLocalStopped(next))
        gate.receiverReady(next, nextSong.id, nextSong.uri)
        assertEquals(CastPlaybackGate.Phase.Stopping, gate.state.value.phase)
    }

    @Test fun onlyConfirmedTerminationClearsTheDurableMarker() {
        val marker = MemoryCastSessionMarker()
        val gate = CastPlaybackGate(marker)
        gate.sessionConnecting()
        gate.stopping()
        gate.uncertain("End callback has not arrived")
        assertTrue(marker.read())
        assertTrue(gate.state.value.blocksPreview)
        assertEquals(CastPlaybackGate.Phase.Stopping, gate.state.value.phase)

        val restarted = CastPlaybackGate(marker)
        assertEquals(CastPlaybackGate.Phase.Uncertain, restarted.state.value.phase)
        assertTrue(restarted.needsReconciliation)
        assertFalse(restarted.state.value.allowExistingLocalFallback)
        restarted.sessionEnded()
        assertFalse(marker.read())
        assertFalse(restarted.state.value.blocksPreview)
    }

    @Test fun failuresKeepAnExistingFallbackOnlyBeforeReceiverOwnership() {
        val gate = CastPlaybackGate()
        gate.sessionConnecting()
        val generation = gate.requesting(song)
        gate.uncertain("Load failed")
        assertTrue(gate.state.value.allowExistingLocalFallback)
        assertTrue(gate.state.value.blocksLocalStart)
        gate.receiverReady(generation, song.id, song.uri)
        gate.acknowledgeLocalStopped(generation)
        gate.uncertain("Receiver disconnected")
        assertFalse(gate.state.value.allowExistingLocalFallback)
        assertTrue(gate.state.value.blocksLocalStart)
    }

    @Test fun pendingLocalHandoffIsRequiredOnlyOnceAndOnlyAfterReceiverReady() {
        val gate = CastPlaybackGate()
        assertFalse(gate.state.value.requiresLocalHandoff)
        gate.sessionConnecting()
        val generation = gate.requesting(song)
        assertFalse(gate.state.value.requiresLocalHandoff)
        gate.receiverReady(generation, song.id, song.uri)
        assertTrue(gate.state.value.requiresLocalHandoff)
        assertTrue(gate.acknowledgeLocalStopped(generation))
        assertFalse(gate.state.value.requiresLocalHandoff)
        gate.sessionEnded()
        assertFalse(gate.state.value.requiresLocalHandoff)
    }

    @Test fun failedLocalStopCannotBeOverriddenByRepeatedReceiverStatus() {
        val gate = CastPlaybackGate()
        gate.sessionConnecting()
        val generation = gate.requesting(song)
        gate.receiverReady(generation, song.id, song.uri)
        assertTrue(gate.localStopFailed(generation, "Main player did not stop"))
        assertFalse(gate.state.value.requiresLocalHandoff)
        gate.receiverReady(generation, song.id, song.uri)
        assertFalse(gate.state.value.requiresLocalHandoff)
        assertFalse(gate.acknowledgeLocalStopped(generation))
        assertEquals(CastPlaybackGate.Phase.Uncertain, gate.state.value.phase)
        assertTrue(gate.state.value.handoffFailed)
        assertFalse(gate.state.value.allowExistingLocalFallback)
        assertEquals("Main player did not stop", gate.state.value.errorMessage)
    }

    @Test fun failedDurableWritesDoNotReleaseLocalSuppression() {
        val gate = CastPlaybackGate(object : CastSessionMarker {
            override fun read() = true
            override fun write(unconfirmed: Boolean) = false
        })
        gate.sessionEnded()
        assertTrue(gate.state.value.blocksLocalStart)
        assertTrue(gate.needsReconciliation)
        assertNotNull(gate.state.value.errorMessage)
    }
}
