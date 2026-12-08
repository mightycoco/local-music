package com.localmusic.player.ui.home

/** Frequently changing values observed only by playback surfaces, not the navigation/library. */
data class PlaybackPositionState(
    val progress: Float = 0f,
    val durationMillis: Long = 0L,
    val visualizerLevels: List<Float> = emptyList()
)
