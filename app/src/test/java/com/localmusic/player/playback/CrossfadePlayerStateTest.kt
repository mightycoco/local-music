package com.localmusic.player.playback

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossfadePlayerStateTest {
    @Test fun loadingIsNeverReportedForIdleOrEndedPlayers() {
        assertFalse(shouldReportLoading(Player.STATE_IDLE, isLoading = true))
        assertFalse(shouldReportLoading(Player.STATE_ENDED, isLoading = true))
    }

    @Test fun loadingIsPreservedForActivePlaybackStates() {
        assertTrue(shouldReportLoading(Player.STATE_BUFFERING, isLoading = true))
        assertTrue(shouldReportLoading(Player.STATE_READY, isLoading = true))
    }

    @Test fun nonLoadingPlayersRemainNotLoading() {
        assertFalse(shouldReportLoading(Player.STATE_BUFFERING, isLoading = false))
        assertFalse(shouldReportLoading(Player.STATE_READY, isLoading = false))
    }
}
