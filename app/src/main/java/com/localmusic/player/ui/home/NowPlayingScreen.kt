package com.localmusic.player.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.RepeatOn
import androidx.compose.material.icons.filled.RepeatOneOn
import androidx.compose.material.icons.filled.ShuffleOn
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.mediarouter.app.MediaRouteButton
import com.localmusic.player.cast.configureCastButton
import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SongSource
import com.localmusic.player.domain.repository.RepeatMode
import com.localmusic.player.playlist.M3uPlaylist
import com.localmusic.player.ui.theme.Spacing
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NowPlayingContent(
    uiState: HomeUiState,
    playbackPosition: StateFlow<PlaybackPositionState>,
    playbackActions: PlaybackActions,
    songActions: SongActions,
    playlistActions: PlaylistFeatureActions,
    onShowQueue: () -> Unit
) {
    val position by playbackPosition.collectAsStateWithLifecycle()
    val song = uiState.nowPlayingSong
    val durationMillis =
        position.durationMillis.takeIf { it > 0L } ?: song?.durationMillis ?: 0L
    val elapsedMillis = (durationMillis * position.progress).toLong()
    val remainingMillis = (durationMillis - elapsedMillis).coerceAtLeast(0L)
    var showPlaylistChooser by rememberSaveable { mutableStateOf(false) }
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showMoreActions by rememberSaveable { mutableStateOf(false) }
    var isPreviousCoverTransition by rememberSaveable { mutableStateOf(false) }
    if (song == null) {
        EmptyState(
            title = "Nothing playing",
            message = "Choose a song from your library or favourites to start playback.",
            modifier = Modifier.fillMaxSize()
        )
        return
    }

    val layoutState =
        NowPlayingLayoutState(
            song = song,
            artworkUri = uiState.artworkBySongId[song.id],
            artworkBySongId = uiState.artworkBySongId,
            visualizerLevels = position.visualizerLevels,
            playbackQueue = uiState.playbackQueue,
            isPlaying = uiState.isPlaying,
            shuffle = uiState.isShuffleEnabled,
            repeat = uiState.repeatMode,
            playbackProgress = position.progress,
            isVisualizerPreferred = uiState.isVisualizerPreferred,
            elapsedMillis = elapsedMillis,
            remainingMillis = remainingMillis,
            isPreviousCoverTransition = isPreviousCoverTransition,
            remoteStreamState = uiState.remoteStreamState
        )
    val layoutActions =
        NowPlayingLayoutActions(
            playback = playbackActions,
            selectQueueSong = songActions.playQueued,
            toggleFavourite = songActions.toggleFavourite,
            showMoreActions = { showMoreActions = true },
            setPreviousCoverTransition = { isPreviousCoverTransition = it }
        )
    NowPlayingLayout(layoutState, layoutActions)

    if (showMoreActions) {
        ModalBottomSheet(onDismissRequest = { showMoreActions = false }) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = Spacing.section)) {
                ListItem(
                    modifier =
                        Modifier.clickable {
                            showMoreActions = false
                            showPlaylistChooser = true
                        },
                    headlineContent = { Text("Add to playlist") },
                    leadingContent = {
                        Icon(imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = null)
                    }
                )
                ListItem(
                    modifier =
                        Modifier.clickable {
                            playlistActions.nowPlaying.addToQueue()
                            showMoreActions = false
                        },
                    headlineContent = { Text("Add to queue") },
                    leadingContent = {
                        Icon(imageVector = Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = null)
                    }
                )
                ListItem(
                    modifier =
                        Modifier.clickable {
                            showMoreActions = false
                            onShowQueue()
                        },
                    headlineContent = { Text("Show queue") },
                    leadingContent = {
                        Icon(imageVector = Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = null)
                    }
                )
            }
        }
    }

    if (showPlaylistChooser) {
        AlertDialog(
            onDismissRequest = { showPlaylistChooser = false },
            title = { Text("Add to playlist") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                    if (uiState.importedPlaylists.isEmpty()) {
                        Text("Create a playlist to save this song.")
                    } else {
                        uiState.importedPlaylists
                            .filterNot {
                                it.name == M3uPlaylist.ONLINE_FAVOURITES_NAME
                            }
                            .forEach { playlist ->
                                TextButton(
                                    onClick = {
                                        playlistActions.nowPlaying.addToPlaylist(playlist.name)
                                        showPlaylistChooser = false
                                    }
                                ) { Text(playlist.name) }
                            }
                    }
                    Button(
                        onClick = {
                            showPlaylistChooser = false
                            showCreatePlaylistDialog = true
                        }
                    ) { Text("New playlist") }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlaylistChooser = false }) { Text("Cancel") }
            }
        )
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onCreate = { name ->
                playlistActions.catalog.create(name)
                playlistActions.nowPlaying.addToPlaylist(name.trim())
                showCreatePlaylistDialog = false
            }
        )
    }
}

@Immutable
internal data class NowPlayingLayoutState(
    val song: Song,
    val artworkUri: String?,
    val artworkBySongId: Map<String, String>,
    val visualizerLevels: List<Float>,
    val playbackQueue: List<Song>,
    val isPlaying: Boolean,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    val playbackProgress: Float,
    val isVisualizerPreferred: Boolean,
    val elapsedMillis: Long,
    val remainingMillis: Long,
    val isPreviousCoverTransition: Boolean,
    val remoteStreamState: RemoteStreamState
)

@Immutable
internal data class NowPlayingLayoutActions(
    val playback: PlaybackActions,
    val selectQueueSong: (Song) -> Unit,
    val toggleFavourite: (Song) -> Unit,
    val showMoreActions: () -> Unit,
    val setPreviousCoverTransition: (Boolean) -> Unit
)

@Composable
internal fun NowPlayingLayout(state: NowPlayingLayoutState, actions: NowPlayingLayoutActions) {
    val playlistState = rememberLazyListState()
    val isPlaylistDragged by playlistState.interactionSource.collectIsDraggedAsState()
    val isPlaylistAtTop by remember {
        derivedStateOf {
            playlistState.firstVisibleItemIndex == 0 &&
                    playlistState.firstVisibleItemScrollOffset == 0
        }
    }
    var hasUserScrolledPlaylist by remember { mutableStateOf(false) }

    LaunchedEffect(isPlaylistAtTop, isPlaylistDragged) {
        when {
            isPlaylistAtTop -> hasUserScrolledPlaylist = false
            isPlaylistDragged -> hasUserScrolledPlaylist = true
        }
    }
    // Keep scroll position when resizing panes or updating favourite metadata.
    val songIds = remember(state.playbackQueue) { state.playbackQueue.map(Song::id) }
    LaunchedEffect(state.song.id, songIds) {
        val index = songIds.indexOf(state.song.id)
        if (index >= 0) playlistState.scrollToItem(index)
    }
    val queue = @Composable { modifier: Modifier ->
        CurrentPlaylist(
            songs = state.playbackQueue,
            artworkBySongId = state.artworkBySongId,
            nowPlayingSongId = state.song.id,
            isPlaying = state.isPlaying,
            onSongSelected = actions.selectQueueSong,
            onFavouriteToggle = actions.toggleFavourite,
            listState = playlistState,
            modifier = modifier
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = Spacing.related)) {
        val wide = maxWidth >= 600.dp || (maxWidth >= 500.dp && maxWidth > maxHeight)
        val short = maxHeight < 440.dp
        val textAllowance = 120.dp * (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)
        // Give the queue a bounded viewport even when large fonts require page scrolling.
        val minHeight = (if (wide && short) 264.dp else 452.dp) + textAllowance
        val viewport = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .height(maxOf(maxHeight, minHeight))
        if (wide) {
            Row(viewport, horizontalArrangement = Arrangement.spacedBy(Spacing.page)) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.related)
                ) {
                    NowPlayingArtwork(state, actions, Modifier.fillMaxWidth().weight(1f))
                    TrackDetails(state.song, actions)
                    if (!short) NowPlayingPlaybackControls(state, actions)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.related)
                ) {
                    if (short) NowPlayingPlaybackControls(state, actions)
                    queue(Modifier.weight(1f))
                }
            }
        } else {
            val coverWeight by animateFloatAsState(
                targetValue = if (hasUserScrolledPlaylist) 0.3f else 0.6f,
                label = "Artwork share"
            )
            Column(viewport, verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                NowPlayingArtwork(state, actions, Modifier.fillMaxWidth().weight(coverWeight))
                TrackDetails(state.song, actions)
                NowPlayingPlaybackControls(state, actions)
                queue(Modifier.weight(1f - coverWeight))
            }
        }
    }
}

@Composable
private fun TrackDetails(song: Song, actions: NowPlayingLayoutActions) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = trackSubtitle(song.artist, song.album),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        FavouriteButton(song.isFavourite) { actions.toggleFavourite(song) }
        if (song.source == SongSource.STREAM &&
            android.net.Uri.parse(song.uri).scheme?.lowercase() in setOf("http", "https")
        ) {
            AndroidView(
                factory = { context ->
                    MediaRouteButton(context).also { button ->
                        configureCastButton(context, button)
                        button.contentDescription = "Stream to device"
                    }
                },
                modifier = Modifier.size(48.dp)
            )
        }
        IconButton(onClick = actions.showMoreActions) {
            Icon(imageVector = Icons.Outlined.MoreVert, contentDescription = "More actions")
        }
    }
}

@Composable
private fun NowPlayingArtwork(
    state: NowPlayingLayoutState,
    actions: NowPlayingLayoutActions,
    modifier: Modifier = Modifier
) {
    AnimatedNowPlayingArtwork(
        song = state.song,
        artworkUri = state.artworkUri,
        visualizerLevels = state.visualizerLevels,
        isPlaying = state.isPlaying,
        preferVisualizer = state.isVisualizerPreferred,
        isPreviousTransition = state.isPreviousCoverTransition,
        onPrevious = {
            actions.setPreviousCoverTransition(true)
            actions.playback.previous()
        },
        onNext = {
            actions.setPreviousCoverTransition(false)
            actions.playback.next()
        },
        onVisualizerEnabledChange = actions.playback.setVisualizerEnabled,
        remoteStreamState = state.remoteStreamState,
        modifier = modifier.clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainer)
    )
}

@Composable
private fun NowPlayingPlaybackControls(state: NowPlayingLayoutState, actions: NowPlayingLayoutActions) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        CastPlaybackStatus(state.remoteStreamState)
        if (state.song.source != SongSource.STREAM) {
            PlaybackSlider(
                songId = state.song.id,
                progress = state.playbackProgress,
                onSeek = actions.playback.seekTo,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.related),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    formatPlaybackTime(state.elapsedMillis),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "-${formatPlaybackTime(state.remainingMillis)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        BoxWithConstraints(Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
            val width = maxWidth
            val compact = width < 280.dp
            val playSize = if (compact) 48.dp else 64.dp
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (width >= 240.dp) ShuffleButton(state.shuffle, actions.playback.toggleShuffle)
                    TransportButtons(
                        isPlaying = state.isPlaying,
                        onPrevious = {
                            actions.setPreviousCoverTransition(true)
                            actions.playback.previous()
                        },
                        onPlayPause = actions.playback.playPause,
                        onNext = {
                            actions.setPreviousCoverTransition(false)
                            actions.playback.next()
                        },
                        playSize = playSize,
                        expandedPlayWidth = if (compact) playSize else 80.dp,
                        skipSize = if (width >= 320.dp) 56.dp else 48.dp,
                        tonalSkipButtons = true
                    )
                    if (width >= 240.dp) RepeatButton(state.repeat, actions.playback.cycleRepeatMode)
                }
                if (width < 240.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ShuffleButton(state.shuffle, actions.playback.toggleShuffle)
                        RepeatButton(state.repeat, actions.playback.cycleRepeatMode)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShuffleButton(enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { stateDescription = if (enabled) "On" else "Off" }
    ) {
        Icon(
            imageVector = if (enabled) Icons.Filled.ShuffleOn else Icons.Outlined.Shuffle,
            contentDescription = "Shuffle",
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RepeatButton(mode: RepeatMode, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { stateDescription = mode.label }) {
        Icon(
            imageVector = when (mode) {
                RepeatMode.One -> Icons.Filled.RepeatOneOn
                RepeatMode.All -> Icons.Filled.RepeatOn
                RepeatMode.Off -> Icons.Outlined.Repeat
            },
            contentDescription = "Repeat",
            tint = if (mode != RepeatMode.Off) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CastPlaybackStatus(state: RemoteStreamState) {
    val status = when (state.status) {
        RemoteStreamStatus.Unavailable -> return
        RemoteStreamStatus.Connecting -> "Connecting…"
        RemoteStreamStatus.Buffering -> "Buffering…"
        RemoteStreamStatus.Playing -> "Casting"
        RemoteStreamStatus.Paused -> "Cast paused"
        RemoteStreamStatus.Error -> state.errorMessage ?: "Could not cast this stream"
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small
    ) {
        Text(
            text = listOfNotNull(state.route?.name, status).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = if (state.status == RemoteStreamStatus.Error) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(horizontal = Spacing.page, vertical = Spacing.tight)
        )
    }
}

@Composable
private fun CurrentPlaylist(
    songs: List<Song>,
    artworkBySongId: Map<String, String>,
    nowPlayingSongId: String,
    isPlaying: Boolean,
    onSongSelected: (Song) -> Unit,
    onFavouriteToggle: (Song) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
        if (songs.isEmpty()) {
            Text("The active playlist is empty.", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("Queue", style = MaterialTheme.typography.titleMedium)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = Spacing.page),
                verticalArrangement = Arrangement.spacedBy(Spacing.tight)
            ) {
                items(items = songs, key = { it.id }) { queueSong ->
                    val current = queueSong.id == nowPlayingSongId
                    ListItem(
                        colors = musicRowColors(current),
                        modifier = Modifier.clip(MaterialTheme.shapes.large)
                            .clickable { onSongSelected(queueSong) },
                        leadingContent = {
                            ArtworkThumbnail(
                                artworkUri = artworkBySongId[queueSong.id],
                                modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium)
                            )
                        },
                        headlineContent = {
                            PlayingSongTitle(
                                title = queueSong.title,
                                isCurrent = current,
                                isPlaying = isPlaying
                            )
                        },
                        supportingContent = {
                            Text(
                                text = trackSubtitle(queueSong.artist, queueSong.album),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        trailingContent = {
                            FavouriteButton(queueSong.isFavourite) { onFavouriteToggle(queueSong) }
                        }
                    )
                }
            }
        }
    }
}

private fun formatPlaybackTime(durationMillis: Long): String {
    val totalSeconds = (durationMillis / 1_000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}

private val RepeatMode.label: String
    get() =
        when (this) {
            RepeatMode.Off -> "Off"
            RepeatMode.One -> "One"
            RepeatMode.All -> "All"
        }
