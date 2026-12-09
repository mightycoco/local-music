package com.localmusic.player.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class CrossfadePolicyTest {
    @Test fun durationIsBoundedByBothHalfTracksAndConfiguredSeconds() {
        assertEquals(30_000L, CrossfadePolicy.windowMillis(100, 240_000, 180_000))
        assertEquals(2_000L, CrossfadePolicy.windowMillis(30, 240_000, 4_000))
        assertEquals(1_000L, CrossfadePolicy.windowMillis(30, 2_000, 240_000))
        assertEquals(0L, CrossfadePolicy.windowMillis(0, 240_000, 180_000))
        assertEquals(0L, CrossfadePolicy.windowMillis(-1, 240_000, 180_000))
    }

    @Test fun provisionalWindowDoesNotRequirePreparingTheIncomingTrack() {
        assertEquals(5_000L, CrossfadePolicy.windowMillis(5, 120_000))
        assertEquals(2_000L, CrossfadePolicy.windowMillis(5, 120_000, 4_000))
        assertEquals(0L, CrossfadePolicy.windowMillis(5, 120_000, -1))
        assertEquals(0L, CrossfadePolicy.windowMillis(5, -1))
    }

    @Test fun elapsedTimeWindowAndRemainingTimeAccountForPlaybackSpeed() {
        assertEquals(15_000L, CrossfadePolicy.windowMillis(30, 60_000, 120_000, 2f))
        assertEquals(10_000L, CrossfadePolicy.remainingMillis(60_000, 40_000, 2f))
        assertEquals(0L, CrossfadePolicy.windowMillis(5, 60_000, speed = Float.NaN))
        assertEquals(0L, CrossfadePolicy.windowMillis(5, 60_000, speed = 0f))
    }

    @Test fun lateReadinessShortensOverlapAndRejectsTinyWindows() {
        assertEquals(700L, CrossfadePolicy.actualOverlapMillis(5_000, 700))
        assertEquals(250L, CrossfadePolicy.actualOverlapMillis(5_000, 250))
        assertEquals(0L, CrossfadePolicy.actualOverlapMillis(5_000, 249))
        assertEquals(0L, CrossfadePolicy.actualOverlapMillis(5_000, -1))
    }

    @Test fun pauseAndSuppressionDoNotConsumeFadeTime() {
        val fade = CrossfadeProgress(1_000)
        assertEquals(0f, fade.advance(0, true), 0f)
        assertEquals(0.25f, fade.advance(250, true), 0f)
        assertEquals(0.25f, fade.advance(250, false), 0f)
        assertEquals(0.25f, fade.advance(20_000, false), 0f)
        assertEquals(0.25f, fade.advance(20_000, true), 0f)
        assertEquals(0.75f, fade.advance(20_500, true), 0f)
        assertEquals(1f, fade.advance(50_000, true), 0f)
    }

    @Test fun backwardsClockCannotReverseFade() {
        val fade = CrossfadeProgress(1_000)
        fade.advance(100, true)
        assertEquals(0.2f, fade.advance(300, true), 0f)
        assertEquals(0.2f, fade.advance(250, true), 0f)
    }
}
