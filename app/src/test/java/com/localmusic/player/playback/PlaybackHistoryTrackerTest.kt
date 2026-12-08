package com.localmusic.player.playback

import org.junit.Assert.*
import org.junit.Test

class PlaybackHistoryTrackerTest {
    @Test fun selectionDoesNotCountUntilAudioPlaysAndResumeDoesNotDoubleCount() {
        val tracker = PlaybackHistoryTracker()
        tracker.onTransition("song", newVisit = true)
        assertEquals("song", tracker.onPlaying("song"))
        assertNull(tracker.onPlaying("song"))
        tracker.onTransition("song", newVisit = false)
        assertNull(tracker.onPlaying("song"))
    }

    @Test fun repeatAndReturningToEarlierSongCountNewVisits() {
        val tracker = PlaybackHistoryTracker()
        assertEquals("one", tracker.onPlaying("one"))
        tracker.onTransition("one", newVisit = true)
        assertEquals("one", tracker.onPlaying("one"))
        tracker.onTransition("two", newVisit = false)
        assertEquals("two", tracker.onPlaying("two"))
        tracker.onTransition("one", newVisit = true)
        assertEquals("one", tracker.onPlaying("one"))
    }

    @Test fun clearingQueueResetsVisitAndEmptyIdsNeverCount() {
        val tracker = PlaybackHistoryTracker()
        assertNull(tracker.onPlaying(null))
        assertNull(tracker.onPlaying(""))
        assertEquals("one", tracker.onPlaying("one"))
        tracker.onTransition(null, newVisit = true)
        assertEquals("one", tracker.onPlaying("one"))
    }
}
