package com.localmusic.player.playback

/** Counts a media-item visit when audio first plays, never on buffering or pause/resume. */
internal class PlaybackHistoryTracker {
    private var selectedId: String? = null
    private var recorded = false

    fun onTransition(songId: String?, newVisit: Boolean) {
        if (selectedId != songId || newVisit) {
            selectedId = songId
            recorded = false
        }
    }

    fun onPlaying(songId: String?): String? {
        onTransition(songId, newVisit = false)
        if (songId.isNullOrBlank() || recorded) return null
        recorded = true
        return songId
    }
}
