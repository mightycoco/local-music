package com.localmusic.player.cast

import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteHandoffCoordinatorTest {
    private val song =
        Song(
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
    fun pausesOnlyOnceForMatchingPlayingRequest() {
        val coordinator = RemoteHandoffCoordinator()
        val state = matchingState(RemoteStreamStatus.Playing)

        assertTrue(coordinator.shouldPauseLocal(state, song))
        coordinator.markLocalPaused(state)
        assertFalse(coordinator.shouldPauseLocal(state, song))
    }

    @Test
    fun doesNotPauseWhileConnectingOrForStaleRequest() {
        val coordinator = RemoteHandoffCoordinator()

        assertFalse(coordinator.shouldPauseLocal(matchingState(RemoteStreamStatus.Connecting), song))
        assertFalse(
            coordinator.shouldPauseLocal(
                matchingState(RemoteStreamStatus.Playing).copy(requestedUri = "https://example.com/old.mp3"),
                song
            )
        )
    }

    @Test
    fun permitsNewHandoffAfterDisconnect() {
        val coordinator = RemoteHandoffCoordinator()
        val playing = matchingState(RemoteStreamStatus.Playing)
        coordinator.markLocalPaused(playing)

        assertFalse(coordinator.shouldPauseLocal(playing, song))
        assertFalse(coordinator.shouldPauseLocal(RemoteStreamState(), song))
        assertTrue(coordinator.shouldPauseLocal(playing, song))
    }

    @Test
    fun retainsRemotePlaybackDuringBufferingOnlyAfterSuccessfulHandoff() {
        val coordinator = RemoteHandoffCoordinator()
        val buffering = matchingState(RemoteStreamStatus.Buffering)

        assertFalse(coordinator.ownsPlayback(buffering, song))
        assertFalse(coordinator.shouldPauseLocal(buffering, song))

        coordinator.markLocalPaused(matchingState(RemoteStreamStatus.Playing))

        assertTrue(coordinator.ownsPlayback(buffering, song))
        assertFalse(coordinator.shouldPauseLocal(buffering, song))
        assertFalse(coordinator.ownsPlayback(buffering, song.copy(uri = "https://example.com/other.mp3")))
        assertFalse(coordinator.ownsPlayback(buffering, null))
    }

    @Test
    fun releasesRemotePlaybackOwnershipAfterDisconnect() {
        val coordinator = RemoteHandoffCoordinator()
        coordinator.markLocalPaused(matchingState(RemoteStreamStatus.Playing))

        coordinator.shouldPauseLocal(RemoteStreamState(), song)

        assertFalse(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Buffering), song))
        assertFalse(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Connecting), song))
        assertFalse(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Error), song))
    }

    @Test
    fun newConnectionForSameSongRequiresAnotherConfirmedHandoff() {
        val coordinator = RemoteHandoffCoordinator()
        val playing = matchingState(RemoteStreamStatus.Playing)
        coordinator.markLocalPaused(playing)

        coordinator.shouldPauseLocal(matchingState(RemoteStreamStatus.Connecting), song)

        assertFalse(coordinator.ownsPlayback(matchingState(RemoteStreamStatus.Buffering), song))
        assertTrue(coordinator.shouldPauseLocal(playing, song))
    }

    private fun matchingState(status: RemoteStreamStatus) =
        RemoteStreamState(
            status = status,
            requestedSongId = song.id,
            requestedUri = song.uri
        )
}
