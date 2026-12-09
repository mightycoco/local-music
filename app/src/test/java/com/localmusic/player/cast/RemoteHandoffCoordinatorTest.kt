package com.localmusic.player.cast

import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteHandoffCoordinatorTest {
    private val song = Song(
        id = "station", uri = "https://example.com/live.mp3", title = "Station", artist = "Example",
        album = "", durationMillis = 0, dateAddedEpochSeconds = 0, folderName = "Online streams",
        source = SongSource.STREAM
    )

    @Test fun matchingPlayingAndPausedReceiverOwnPlayback() {
        val coordinator = RemoteHandoffCoordinator()
        assertTrue(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Playing), song))
        assertTrue(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Paused), song))
    }

    @Test fun initialBufferingIsNotACompletedHandoff() {
        val coordinator = RemoteHandoffCoordinator()
        assertFalse(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Connecting), song))
        assertFalse(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Buffering), song))
    }

    @Test fun newUiOwnerRecognizesAcknowledgedServiceHandoffDuringReceiverBuffering() {
        val coordinator = RemoteHandoffCoordinator()
        val buffering = matchingState(RemoteStreamStatus.Buffering).copy(localPlaybackStopped = true)
        assertTrue(coordinator.ownsPlayback(buffering, song))
        assertFalse(coordinator.ownsPlayback(buffering, song.copy(uri = "https://example.com/other")))
        assertFalse(coordinator.ownsPlayback(buffering, song.copy(id = "other")))
        assertFalse(coordinator.ownsPlayback(buffering, null))
    }

    @Test fun reconnectingSameSongCannotReuseAnOlderHandoff() {
        val coordinator = RemoteHandoffCoordinator()
        assertTrue(coordinator.ownsPlayback(
            matchingState(RemoteStreamStatus.Buffering).copy(localPlaybackStopped = true), song
        ))
        assertFalse(coordinator.ownsPlayback(RemoteStreamState(), song))
        assertFalse(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Connecting), song))
        assertFalse(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Buffering), song))
    }

    @Test fun terminalReceiverStatesNeverOwnPlaybackEvenAfterLocalStop() {
        val coordinator = RemoteHandoffCoordinator()
        for (status in listOf(RemoteStreamStatus.Unavailable, RemoteStreamStatus.Error, RemoteStreamStatus.Connecting)) {
            assertFalse(coordinator.ownsPlayback(matchingState(status).copy(localPlaybackStopped = true), song))
        }
    }

    private fun matchingState(status: RemoteStreamStatus) = RemoteStreamState(
        status = status, requestedSongId = song.id, requestedUri = song.uri
    )
}
