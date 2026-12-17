package com.localmusic.player.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.localmusic.player.domain.model.Song
import com.localmusic.player.playlist.M3uPlaylist
import com.localmusic.player.ui.theme.Spacing
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
internal fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier.fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(vertical = Spacing.section, horizontal = Spacing.page),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.related, Alignment.CenterVertically)
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        action?.invoke()
    }
}

@Composable
internal fun MusicSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    isSearching: Boolean = false
) {
    val focusManager = LocalFocusManager.current
    val canSubmit = query.isNotBlank() && !isSearching
    fun submit() {
        focusManager.clearFocus()
        if (canSubmit) onSearch?.invoke()
    }
    // Keep selection and composition local while the view model owns the query text.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(query))
    }
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    TextField(
        value = field.copy(text = query),
        onValueChange = {
            field = it
            if (it.text != query) onQueryChange(it.text)
        },
        modifier = modifier.fillMaxWidth().onFocusChanged {
            if (it.isFocused && onSearch != null) {
                field = field.copy(selection = TextRange(0, query.length))
            }
        },
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        leadingIcon = {
            if (onSearch == null) {
                Icon(Icons.Outlined.Search, contentDescription = null)
            } else {
                IconButton(onClick = ::submit, enabled = canSubmit) {
                    Icon(Icons.Outlined.Search, contentDescription = "Search")
                }
            }
        },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = {
                    field = TextFieldValue()
                    onQueryChange("")
                }) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() })
    )
}

@Composable
internal fun CatalogHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.related),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CreatePlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var playlistName by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New playlist") },
        text = {
            OutlinedTextField(
                value = playlistName,
                onValueChange = { playlistName = it },
                singleLine = true,
                label = { Text("Playlist name") }
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            TextButton(
                onClick = { onCreate(playlistName) },
                enabled = playlistName.isNotBlank()
            ) { Text("Create") }
        }
    )
}

@Composable
internal fun PlaylistChooserDialog(
    playlists: List<M3uPlaylist>,
    onDismiss: () -> Unit,
    onPlaylistSelected: (String) -> Unit,
    onCreatePlaylist: (String) -> Unit
) {
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onCreate = { name ->
                onCreatePlaylist(name.trim())
                showCreatePlaylistDialog = false
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                playlists.filterNot {
                    it.name == M3uPlaylist.QUEUE_NAME ||
                            it.name == M3uPlaylist.ONLINE_FAVOURITES_NAME
                }.forEach { playlist ->
                    TextButton(onClick = { onPlaylistSelected(playlist.name) }) {
                        Text(playlist.name)
                    }
                }
                Button(onClick = { showCreatePlaylistDialog = true }) { Text("New playlist") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun SongList(
    songs: List<Song>,
    artworkBySongId: Map<String, String>,
    nowPlayingSongId: String?,
    isPlaying: Boolean,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier.fillMaxSize(),
    playlists: List<M3uPlaylist>,
    onLoadNextPage: (() -> Unit)? = null,
    actions: SongListActions
) {
    SongList(
        itemCount = songs.size,
        songAt = songs::get,
        artworkSnapshot = { songs },
        keyAt = { index -> songs[index].id },
        isInitialLoad = false,
        artworkBySongId = artworkBySongId,
        nowPlayingSongId = nowPlayingSongId,
        isPlaying = isPlaying,
        listState = listState,
        emptyTitle = "No local songs indexed yet",
        emptyMessage = "Allow audio access to scan MediaStore, or add a folder source.",
        modifier = modifier,
        playlists = playlists,
        actions = actions
    )
}

@Composable
internal fun PagedSongList(
    songs: LazyPagingItems<Song>,
    artworkBySongId: Map<String, String>,
    nowPlayingSongId: String?,
    isPlaying: Boolean,
    listState: LazyListState = rememberLazyListState(),
    emptyTitle: String = "No local songs indexed yet",
    emptyMessage: String = "Allow audio access to scan MediaStore, or add a folder source.",
    modifier: Modifier = Modifier.fillMaxSize(),
    playlists: List<M3uPlaylist>,
    actions: SongListActions
) {
    if (songs.itemCount == 0 && songs.loadState.refresh is LoadState.Error) {
        EmptyState("Couldn’t load songs", "Try loading your music again.", modifier) {
            Button(onClick = songs::retry) { Text("Retry") }
        }
        return
    }
    SongList(
        itemCount = songs.itemCount,
        songAt = { index -> itemAtOrNull(index, songs.itemCount) { songs[it] } },
        artworkSnapshot = { songs.itemSnapshotList },
        keyAt = null,
        isInitialLoad = songs.loadState.refresh is LoadState.Loading,
        artworkBySongId = artworkBySongId,
        nowPlayingSongId = nowPlayingSongId,
        isPlaying = isPlaying,
        listState = listState,
        emptyTitle = emptyTitle,
        emptyMessage = emptyMessage,
        modifier = modifier,
        playlists = playlists,
        actions = actions
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongList(
    songs: List<Song>,
    artworkBySongId: Map<String, String>,
    nowPlayingSongId: String?,
    isPlaying: Boolean,
    listState: LazyListState = rememberLazyListState(),
    emptyTitle: String,
    emptyMessage: String,
    modifier: Modifier = Modifier,
    playlists: List<M3uPlaylist>,
    actions: SongListActions
) {
    SongList(
        itemCount = songs.size,
        songAt = songs::get,
        artworkSnapshot = { songs },
        keyAt = { index -> songs[index].id },
        isInitialLoad = false,
        artworkBySongId = artworkBySongId,
        nowPlayingSongId = nowPlayingSongId,
        isPlaying = isPlaying,
        listState = listState,
        emptyTitle = emptyTitle,
        emptyMessage = emptyMessage,
        modifier = modifier,
        playlists = playlists,
        actions = actions
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongList(
    itemCount: Int,
    songAt: (Int) -> Song?,
    artworkSnapshot: () -> List<Song?>,
    keyAt: ((Int) -> Any)?,
    isInitialLoad: Boolean,
    artworkBySongId: Map<String, String>,
    nowPlayingSongId: String?,
    isPlaying: Boolean,
    listState: LazyListState,
    emptyTitle: String,
    emptyMessage: String,
    modifier: Modifier,
    playlists: List<M3uPlaylist>,
    actions: SongListActions
) {
    val currentArtworkSnapshot by rememberUpdatedState(artworkSnapshot)
    val currentArtworkRequest by rememberUpdatedState(actions.requestArtwork)
    LaunchedEffect(listState) {
        snapshotFlow {
            val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
            // A new Paging generation can shrink before recomposition updates itemCount.
            // Read the bounds and rows from one immutable snapshot, without sending load hints.
            artworkWindowItems(currentArtworkSnapshot(), visible)
        }.distinctUntilChanged().collect { currentArtworkRequest(it) }
    }
    if (isInitialLoad && itemCount == 0) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    if (itemCount == 0) {
        EmptyState(title = emptyTitle, message = emptyMessage, modifier = modifier)
        return
    }

    var selectedSong by remember { mutableStateOf<Song?>(null) }
    var showActionMenu by remember { mutableStateOf(false) }
    var showPlaylistChooser by remember { mutableStateOf(false) }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(bottom = Spacing.section),
        verticalArrangement = Arrangement.spacedBy(Spacing.tight)
    ) {
        if (keyAt == null) {
            items(count = itemCount) { index ->
                SongListItem(
                    songAt(index),
                    artworkBySongId,
                    nowPlayingSongId,
                    isPlaying,
                    actions
                ) { song ->
                    selectedSong = song
                    showActionMenu = true
                }
            }
        } else {
            items(count = itemCount, key = keyAt) { index ->
                SongListItem(
                    songAt(index),
                    artworkBySongId,
                    nowPlayingSongId,
                    isPlaying,
                    actions
                ) { song ->
                    selectedSong = song
                    showActionMenu = true
                }
            }
        }
    }

    if (showActionMenu) {
        selectedSong?.let { song ->
            AlertDialog(
                onDismissRequest = {
                    selectedSong = null
                    showActionMenu = false
                },
                title = { Text(song.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                actions.addToQueue(song)
                                selectedSong = null
                                showActionMenu = false
                            }
                        ) { Text("Add to queue") }
                        TextButton(
                            onClick = {
                                showActionMenu = false
                                showPlaylistChooser = true
                            }
                        ) { Text("Add to playlist") }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            selectedSong = null
                            showActionMenu = false
                        }
                    ) { Text("Cancel") }
                }
            )
        }
    }

    if (showPlaylistChooser) {
        PlaylistChooserDialog(
            playlists = playlists,
            onDismiss = {
                showPlaylistChooser = false
                selectedSong = null
            },
            onPlaylistSelected = { playlistName ->
                selectedSong?.let { song -> actions.addToPlaylist(song, playlistName) }
                selectedSong = null
                showPlaylistChooser = false
            },
            onCreatePlaylist = { name ->
                actions.createPlaylist(name)
                selectedSong?.let { song -> actions.addToPlaylist(song, name) }
                selectedSong = null
                showPlaylistChooser = false
            }
        )
    }
}

// Android can return a literal placeholder for missing MediaStore tags.
internal fun trackSubtitle(artist: String, album: String = ""): String =
    listOf(artist, album)
        .filter { it.isNotBlank() && it != "<unknown>" }
        .joinToString(" · ")
        .ifEmpty { "Unknown artist" }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongListItem(
    song: Song?,
    artworkBySongId: Map<String, String>,
    nowPlayingSongId: String?,
    isPlaying: Boolean,
    actions: SongListActions,
    onShowActions: (Song) -> Unit
) {
    if (song == null) {
        // Paging counts unloaded rows too. Keep their geometry so LazyColumn does
        // not measure thousands of zero-height items while waiting for a page.
        ListItem(
            headlineContent = { Text("Loading…", maxLines = 1) },
            supportingContent = { Text(" ", maxLines = 1) },
            leadingContent = { ArtworkThumbnail(artworkUri = null) }
        )
        return
    }
    val current = song.id == nowPlayingSongId
    ListItem(
        modifier = Modifier.clip(MaterialTheme.shapes.large).combinedClickable(
            onClick = { actions.select(song) },
            onLongClickLabel = "Song actions",
            onLongClick = { onShowActions(song) }
        ),
        colors = musicRowColors(current),
        leadingContent = {
            ArtworkThumbnail(
                artworkUri = artworkBySongId[song.id],
                modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium)
            )
        },
        headlineContent = { PlayingSongTitle(song.title, current, isPlaying) },
        supportingContent = {
            Text(trackSubtitle(song.artist, song.album), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            FavouriteButton(song.isFavourite) { actions.toggleFavourite(song) }
        }
    )
}

@Composable
internal fun FavouriteButton(isFavourite: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = if (isFavourite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (isFavourite) "Remove from favourites" else "Add to favourites",
            tint = if (isFavourite) MaterialTheme.colorScheme.primary else LocalContentColor.current
        )
    }
}

@Composable
internal fun musicRowColors(selected: Boolean) =
    if (selected) {
        val content = MaterialTheme.colorScheme.onSecondaryContainer
        ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            headlineColor = content,
            supportingColor = content,
            leadingIconColor = content,
            trailingIconColor = content
        )
    } else ListItemDefaults.colors()

@Composable
internal fun PlayingSongTitle(
    title: String,
    isCurrent: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.tight)
    ) {
        if (isCurrent) {
            Icon(
                if (isPlaying) Icons.Filled.Equalizer else Icons.Filled.Pause,
                contentDescription = if (isPlaying) "Playing" else "Paused"
            )
        }
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
