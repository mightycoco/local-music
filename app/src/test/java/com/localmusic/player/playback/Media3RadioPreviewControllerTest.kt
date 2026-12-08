package com.localmusic.player.playback

import com.localmusic.player.domain.model.RadioStation
import org.junit.Assert.*
import org.junit.Test

class Media3RadioPreviewControllerTest {
    private val station = RadioStation("one", "One", "https://example.com/one.mp3", null)

    @Test fun constructionAndUnusedStopOrCloseDoNotCreateAPlayer() {
        var created = 0
        val controller = Media3RadioPreviewController { created++; FakePreviewPlayer() }
        controller.stop()
        controller.close()
        controller.close()
        assertEquals(0, created)
    }

    @Test fun stopThenPreviewAnotherStationReusesALivePlayer() {
        var created = 0
        val player = FakePreviewPlayer()
        val controller = Media3RadioPreviewController { created++; player }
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

    private class FakePreviewPlayer : RadioPreviewPlayer {
        override var onError: ((Throwable) -> Unit)? = null
        val played = mutableListOf<RadioStation>()
        var releases = 0
        override fun play(station: RadioStation) { check(releases == 0); played += station }
        override fun stop() { check(releases == 0) }
        override fun release() { releases++ }
    }
}
