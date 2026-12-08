package com.localmusic.player.playback

import org.junit.Assert.*
import org.junit.Test

class PlaybackQueueSnapshotCacheTest {
    @Test fun progressTicksReuseQueueAndTimelineChangesRefreshIt() {
        val cache = PlaybackQueueSnapshotCache()
        var reads = 0
        val first = cache.get(2) { reads++; listOf("one", "two") }
        repeat(100) { assertSame(first, cache.get(2) { error("Progress must not enumerate the queue") }) }
        cache.invalidate()
        assertEquals(listOf("two", "one"), cache.get(2) { reads++; listOf("two", "one") })
        assertEquals(2, reads)
        assertEquals(emptyList<String>(), cache.get(0) { emptyList() })
    }
}
