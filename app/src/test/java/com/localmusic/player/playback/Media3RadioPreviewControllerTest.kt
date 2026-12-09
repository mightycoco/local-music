package com.localmusic.player.playback

import com.localmusic.player.domain.model.RadioStation
import org.junit.Assert.*
import org.junit.Test

class Media3RadioPreviewControllerTest {
    private val station = RadioStation("one", "One", "https://example.com/one.mp3", null)

    @Test fun constructionAndUnusedStopOrCloseDoNotCreateAPlayer() {
        var created = 0
        val controller = RadioPreviewEngine { created++; FakePreviewPlayer() }
        controller.stop()
        controller.close()
        controller.close()
        assertEquals(0, created)
    }

    @Test fun stopThenPreviewAnotherStationReusesALivePlayer() {
        var created = 0
        val player = FakePreviewPlayer()
        val controller = RadioPreviewEngine { created++; player }
        controller.play(station)
        controller.stop()
        assertNull(controller.previewStation.value)
        val next = station.copy(id = "two", name = "Two")
        controller.play(next)
        assertEquals(1, created)
        assertEquals(listOf(station, next), player.played)
        assertEquals(0, player.releases)
        assertEquals(next, controller.previewStation.value)
        controller.close()
        controller.close()
        controller.play(station)
        assertEquals(1, player.releases)
        assertEquals(2, player.played.size)
        assertNull(player.onError)
    }

    @Test fun failedStopStillReleasesTheEngineAndRejectsOwnershipTransfer() {
        val player = FakePreviewPlayer().apply { stopFailure = IllegalStateException("Stop failed") }
        val controller = RadioPreviewEngine { player }
        controller.play(station)

        assertFalse(controller.stopForTransfer())
        assertEquals(1, player.releases)
        assertEquals("Stop failed", controller.previewError.value)
        assertNull(controller.previewStation.value)
        assertNull(player.onError)
        controller.close()
        assertEquals(1, player.releases)
    }

    @Test fun releaseErrorCallbackRemainsAttachedUntilTransferCompletes() {
        val player = FakePreviewPlayer().apply { releaseError = IllegalStateException("Release timed out") }
        val controller = RadioPreviewEngine { player }
        controller.play(station)

        assertFalse(controller.stopForTransfer())
        assertTrue(player.hadErrorListenerDuringRelease)
        assertEquals("Release timed out", controller.previewError.value)
        assertNull(controller.previewStation.value)
        assertNull(player.onError)
    }

    @Test fun disposalAttemptsReleaseAfterStopFailureAndStaysIdempotent() {
        val player = FakePreviewPlayer().apply {
            stopFailure = IllegalStateException("Stop failed")
            releaseFailure = IllegalStateException("Release failed")
        }
        val controller = RadioPreviewEngine { player }
        controller.play(station)

        controller.close()
        controller.close()

        assertEquals(1, player.releases)
        assertTrue(player.hadErrorListenerDuringRelease)
        assertNull(player.onError)
        assertNull(controller.previewStation.value)
    }

    private class FakePreviewPlayer : RadioPreviewPlayer {
        override var onError: ((Throwable) -> Unit)? = null
        val played = mutableListOf<RadioStation>()
        var releases = 0
        var stopFailure: Exception? = null
        var releaseFailure: Exception? = null
        var releaseError: Exception? = null
        var hadErrorListenerDuringRelease = false
        override fun play(station: RadioStation) { check(releases == 0); played += station }
        override fun stop() { check(releases == 0); stopFailure?.let { throw it } }
        override fun release() {
            releases++
            hadErrorListenerDuringRelease = onError != null
            releaseError?.let { onError?.invoke(it) }
            releaseFailure?.let { throw it }
        }
    }
}
