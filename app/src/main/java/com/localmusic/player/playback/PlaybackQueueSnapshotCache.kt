package com.localmusic.player.playback

/** Timeline changes invalidate queue structure; progress and visualizer ticks reuse it. */
internal class PlaybackQueueSnapshotCache {
    private var cached: List<String>? = null

    fun invalidate() { cached = null }

    fun get(itemCount: Int, readItems: () -> List<String>): List<String> {
        val previous = cached
        if (previous != null && previous.size == itemCount) return previous
        return readItems().toList().also { cached = it }
    }
}
