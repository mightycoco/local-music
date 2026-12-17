package com.localmusic.player.ui.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import com.localmusic.player.ui.theme.Spacing
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun MiniPlayer(
    song: Song,
    artworkUri: String?,
    isPlaying: Boolean,
    playbackPosition: StateFlow<PlaybackPositionState>,
    isCarMode: Boolean,
    onOpenNowPlaying: () -> Unit,
    playbackActions: PlaybackActions
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Spacing.page)) {
            val seekable = song.source != SongSource.STREAM
            val short = maxHeight < 480.dp
            val inlineSeek = seekable && maxWidth >= (if (short && !isCarMode) 480.dp else 600.dp)
            val largeText = LocalDensity.current.fontScale > 1.3f
            // Let the label use a full row on narrow screens and at large font scales.
            val stack = if (isCarMode) !short || maxWidth < 448.dp
                else maxWidth < 300.dp || (largeText && maxWidth < 420.dp)
            val controlSize = if (isCarMode) 80.dp else 48.dp
            val controls = @Composable {
                TransportButtons(
                    isPlaying = isPlaying,
                    onPrevious = playbackActions.previous,
                    onPlayPause = playbackActions.playPause,
                    onNext = playbackActions.next,
                    playSize = controlSize,
                    skipSize = controlSize
                )
            }
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(
                        top = Spacing.related,
                        bottom = if (stack || (seekable && !inlineSeek)) 0.dp else Spacing.related
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.related)
                ) {
                    Row(
                        modifier = Modifier.weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(onClickLabel = "Open Now Playing", onClick = onOpenNowPlaying),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.related)
                    ) {
                        ArtworkThumbnail(
                            artworkUri = artworkUri,
                            modifier = Modifier.size(controlSize).clip(MaterialTheme.shapes.medium)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                maxLines = if (isCarMode && stack && !short) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                style = if (isCarMode) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = trackSubtitle(song.artist, song.album),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = if (isCarMode) MaterialTheme.typography.bodyLarge
                                    else MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    if (inlineSeek) {
                        MiniPlayerSlider(song, playbackPosition, playbackActions, Modifier.weight(1f))
                    }
                    if (!stack) controls()
                }
                if (stack) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.related),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (seekable && !isCarMode) {
                            MiniPlayerSlider(song, playbackPosition, playbackActions, Modifier.weight(1f))
                        }
                        controls()
                    }
                }
                if (seekable && !inlineSeek && (!stack || isCarMode)) {
                    MiniPlayerSlider(song, playbackPosition, playbackActions, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerSlider(
    song: Song,
    position: StateFlow<PlaybackPositionState>,
    actions: PlaybackActions,
    modifier: Modifier
) {
    val playback by position.collectAsStateWithLifecycle()
    PlaybackSlider(song.id, playback.progress, actions.seekTo, modifier)
}

/** Position updates continue during a gesture. Only release commits the user's seek. */
@Composable
internal fun PlaybackSlider(
    songId: String,
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var draggingTo by remember(songId) { mutableStateOf<Float?>(null) }
    Slider(
        value = (draggingTo ?: progress).coerceIn(0f, 1f),
        onValueChange = { draggingTo = it },
        onValueChangeFinished = {
            draggingTo?.let(onSeek)
            draggingTo = null
        },
        modifier = modifier.semantics { contentDescription = "Playback position" }
    )
}

@Composable
internal fun TransportButtons(
    isPlaying: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    playSize: Dp,
    skipSize: Dp,
    expandedPlayWidth: Dp = playSize,
    tonalSkipButtons: Boolean = false
) {
    val width by animateDpAsState(
        targetValue = if (isPlaying) playSize else expandedPlayWidth,
        label = "Play button width"
    )
    SkipButton(onPrevious, skipSize, tonalSkipButtons, previous = true)
    Box(Modifier.size(expandedPlayWidth, playSize), contentAlignment = Alignment.Center) {
        FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(width, playSize)) {
            Icon(
                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                modifier = Modifier.size(playSize * 0.55f)
            )
        }
    }
    SkipButton(onNext, skipSize, tonalSkipButtons, previous = false)
}

@Composable
private fun SkipButton(onClick: () -> Unit, size: Dp, tonal: Boolean, previous: Boolean) {
    val icon = @Composable {
        Icon(
            imageVector = if (previous) Icons.Filled.SkipPrevious else Icons.Filled.SkipNext,
            contentDescription = if (previous) "Previous" else "Next",
            modifier = Modifier.size(size / 2)
        )
    }
    if (tonal) {
        FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(size)) { icon() }
    } else {
        IconButton(onClick = onClick, modifier = Modifier.size(size)) { icon() }
    }
}
