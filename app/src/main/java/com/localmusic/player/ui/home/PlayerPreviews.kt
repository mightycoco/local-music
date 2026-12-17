package com.localmusic.player.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.repository.RepeatMode
import com.localmusic.player.ui.theme.LocalMusicTheme
import com.localmusic.player.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow

private val previewTrack = Song(
    id = "1",
    title = "A Long Way Back to the Harbour (Live at the Apollo)",
    album = "Night Sailings",
    artist = "Tidal Echoes",
    durationMillis = 244_000L,
    dateAddedEpochSeconds = 0L,
    folderName = "Music",
    uri = "content://media/external/audio/media/1",
    isFavourite = true
)

private val previewPlayback = PlaybackActions(
    playPause = {},
    next = {},
    previous = {},
    seekTo = {},
    toggleShuffle = {},
    cycleRepeatMode = {},
    setVisualizerEnabled = {}
)

@Preview(name = "Now playing · narrow", widthDp = 320, heightDp = 500)
@Preview(name = "Now playing · large text", widthDp = 360, heightDp = 640, fontScale = 2f)
@Preview(name = "Now playing · landscape", widthDp = 720, heightDp = 280)
@Preview(name = "Now playing · tablet", widthDp = 960, heightDp = 680,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NowPlayingPreview() {
    LocalMusicTheme {
        Surface {
            Box(Modifier.padding(horizontal = Spacing.page)) {
                NowPlayingLayout(
                    state = NowPlayingLayoutState(
                        song = previewTrack,
                        artworkUri = null,
                        artworkBySongId = emptyMap(),
                        visualizerLevels = listOf(0.4f, 0.65f, 0.8f, 0.54f, 0.76f, 0.23f, 0.91f, 0.25f, 0.4f),
                        playbackQueue = listOf(
                            previewTrack,
                            previewTrack.copy(id = "2", title = "First Light", isFavourite = false),
                            previewTrack.copy(id = "3", title = "Longshore", isFavourite = false)
                        ),
                        isPlaying = true,
                        shuffle = true,
                        repeat = RepeatMode.One,
                        playbackProgress = 0.25f,
                        isVisualizerPreferred = true,
                        elapsedMillis = 61_000L,
                        remainingMillis = 183_000L,
                        isPreviousCoverTransition = false,
                        remoteStreamState = RemoteStreamState()
                    ),
                    actions = NowPlayingLayoutActions(previewPlayback, {}, {}, {}, {})
                )
            }
        }
    }
}

@Preview(name = "Mini player · narrow", widthDp = 320, fontScale = 2f)
@Preview(name = "Mini player · tablet", widthDp = 840,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MiniPlayerPreview() {
    LocalMusicTheme {
        MiniPlayer(
            song = previewTrack,
            artworkUri = null,
            isPlaying = false,
            playbackPosition = MutableStateFlow(PlaybackPositionState(progress = 0.25f)),
            isCarMode = false,
            onOpenNowPlaying = {},
            playbackActions = previewPlayback
        )
    }
}
