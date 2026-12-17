package com.localmusic.player.ui.home

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localmusic.player.playlist.M3uPlaylist
import com.localmusic.player.ui.theme.Spacing
import com.localmusic.player.ui.theme.UiAnimationTimings
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
internal fun PlaylistContent(
    uiState: HomeUiState,
    catalogActions: PlaylistCatalogActions,
    documentActions: PlaylistDocumentActions,
    onOpenPlaylistEditor: (M3uPlaylist) -> Unit
) {
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var playlistToRename by remember { mutableStateOf<M3uPlaylist?>(null) }
    var playlistToDuplicate by remember { mutableStateOf<M3uPlaylist?>(null) }
    var playlistToDelete by remember { mutableStateOf<M3uPlaylist?>(null) }
    val visiblePlaylists = uiState.importedPlaylists.filterNot { it.name == M3uPlaylist.ONLINE_FAVOURITES_NAME }
    val listState = rememberLazyListState()
    val expanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = documentActions.import) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null)
                    Spacer(Modifier.size(Spacing.related))
                    Text("Import M3U")
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = documentActions.exportLibrary) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = "Export library as M3U")
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 56.dp + Spacing.page + Spacing.page),
                verticalArrangement = Arrangement.spacedBy(Spacing.tight)
            ) {
                items(visiblePlaylists, key = { it.name }) { playlist ->
                    val isQueue = playlist.name == M3uPlaylist.QUEUE_NAME
                    val count = playlist.entries.size
                    var showActions by remember { mutableStateOf(false) }
                    ListItem(
                        modifier = Modifier.clip(MaterialTheme.shapes.large)
                            .clickable { onOpenPlaylistEditor(playlist) },
                        headlineContent = { Text(playlist.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(if (count == 1) "1 entry" else "$count entries") },
                        leadingContent = {
                            Box(
                                Modifier.size(48.dp).background(
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                    MaterialTheme.shapes.medium
                                ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (isQueue) Icons.AutoMirrored.Outlined.QueueMusic else Icons.Outlined.LibraryMusic,
                                    contentDescription = null
                                )
                            }
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!isQueue) {
                                    IconButton(
                                        onClick = { catalogActions.enqueue(playlist) },
                                        enabled = count > 0
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Outlined.PlaylistAdd,
                                            contentDescription = "Add playlist to queue"
                                        )
                                    }
                                }
                                Box {
                                    IconButton(onClick = { showActions = true }) {
                                        Icon(Icons.Outlined.MoreVert, contentDescription = "Playlist actions")
                                    }
                                    DropdownMenu(
                                        expanded = showActions,
                                        onDismissRequest = { showActions = false }
                                    ) {
                                        if (!isQueue) {
                                            DropdownMenuItem(
                                                text = { Text("Play") },
                                                enabled = count > 0,
                                                onClick = {
                                                    catalogActions.play(playlist)
                                                    showActions = false
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Rename") },
                                                onClick = {
                                                    playlistToRename = playlist
                                                    showActions = false
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Duplicate") },
                                                onClick = {
                                                    playlistToDuplicate = playlist
                                                    showActions = false
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Export") },
                                                onClick = {
                                                    documentActions.exportPlaylist(playlist)
                                                    showActions = false
                                                }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text(if (isQueue) "Clear" else "Delete") },
                                            enabled = !isQueue || count > 0,
                                            onClick = {
                                                playlistToDelete = playlist
                                                showActions = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
                if (visiblePlaylists.none { it.name != M3uPlaylist.QUEUE_NAME }) {
                    item {
                        EmptyState(
                            title = "No playlists yet",
                            message = "Create a playlist or import an M3U file.",
                            scrollable = false
                        )
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { showCreatePlaylistDialog = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = Spacing.page),
            expanded = expanded,
            icon = {
                Icon(Icons.Outlined.Add, contentDescription = if (expanded) null else "New playlist")
            },
            text = { Text("New playlist") }
        )
    }

    playlistToDelete?.let { playlist ->
        val isQueue = playlist.name == M3uPlaylist.QUEUE_NAME
        ConfirmPlaylistActionDialog(
            title = if (isQueue) "Clear queue?" else "Delete ${playlist.name}?",
            message = if (isQueue) "This removes every entry from the queue."
                else "Your music files will stay on this device.",
            confirmLabel = if (isQueue) "Clear" else "Delete",
            onDismiss = { playlistToDelete = null },
            onConfirm = {
                if (isQueue) catalogActions.clearQueue() else catalogActions.delete(playlist)
                playlistToDelete = null
            }
        )
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onCreate = { name ->
                catalogActions.create(name)
                showCreatePlaylistDialog = false
            }
        )
    }

    playlistToRename?.let { playlist ->
        PlaylistNameDialog(
            title = "Rename playlist",
            initialName = playlist.name,
            confirmLabel = "Rename",
            onDismiss = { playlistToRename = null },
            onConfirm = { name ->
                catalogActions.rename(playlist, name)
                playlistToRename = null
            }
        )
    }

    playlistToDuplicate?.let { playlist ->
        PlaylistNameDialog(
            title = "Duplicate playlist",
            initialName = "${playlist.name} copy",
            confirmLabel = "Duplicate",
            onDismiss = { playlistToDuplicate = null },
            onConfirm = { name ->
                catalogActions.duplicate(playlist, name)
                playlistToDuplicate = null
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlaylistEditorContent(
    playlist: M3uPlaylist,
    favouriteUris: Set<String>,
    artworkByUri: Map<String, String>,
    onBack: () -> Unit,
    catalogActions: PlaylistCatalogActions,
    editorActions: PlaylistEditorActions
) {
    var showClearConfirmation by remember { mutableStateOf(false) }
    var showAddStreamDialog by rememberSaveable { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var entryToRemove by remember { mutableStateOf<Int?>(null) }
    var draggedEntryUri by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    val typography = MaterialTheme.typography
    val playlistRowHeight = with(LocalDensity.current) {
        maxOf(64.dp, typography.bodyLarge.lineHeight.toDp() + typography.bodyMedium.lineHeight.toDp() + Spacing.page)
    }
    val playlistRowSpacing = Spacing.tight
    val rowPitchPx = with(LocalDensity.current) { (playlistRowHeight + playlistRowSpacing).toPx() }
    val currentPlaylist by rememberUpdatedState(playlist)
    val currentOnMoveEntry by rememberUpdatedState(editorActions.moveEntry)
    val listState = rememberLazyListState()
    val requestArtwork by rememberUpdatedState(editorActions.requestArtwork)
    LaunchedEffect(listState, playlist.name) {
        snapshotFlow {
            val rows = listState.layoutInfo.visibleItemsInfo
            val start = rows.firstOrNull()?.index ?: 0
            val end = rows.lastOrNull()?.index ?: 0
            (start..(end + 8).coerceAtMost(currentPlaylist.entries.lastIndex))
                .mapNotNull { currentPlaylist.entries.getOrNull(it)?.uri }
        }.distinctUntilChanged().collect { requestArtwork(it) }
    }


    Column(modifier = Modifier.fillMaxSize()) {
        CatalogHeader(playlist.name, onBack)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.related),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { catalogActions.play(playlist) },
                enabled = playlist.entries.isNotEmpty()
            ) {
                Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.size(Spacing.tight))
                Text("Play")
            }
            Box {
                IconButton(
                    onClick = { showAddMenu = true },
                    enabled = playlist.name != M3uPlaylist.QUEUE_NAME,
                    modifier = Modifier.semantics { contentDescription = "Add to playlist" }
                ) { Icon(Icons.Outlined.Add, contentDescription = null) }
                DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Add stream") },
                        onClick = {
                            showAddMenu = false
                            showAddStreamDialog = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Add radio station") },
                        onClick = {
                            showAddMenu = false
                            editorActions.openRadioBrowser()
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = { showClearConfirmation = true },
                enabled = playlist.entries.isNotEmpty(),
                modifier = Modifier.semantics { contentDescription = "Clear playlist" }
            ) {
                Icon(imageVector = Icons.Outlined.DeleteOutline, contentDescription = null)
            }
        }

        if (playlist.entries.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(
                    title = "No entries",
                    message = if (playlist.name == M3uPlaylist.QUEUE_NAME) "Play a song or add it to the queue."
                        else "Add a stream here or press and hold a song in your library."
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = Spacing.related),
                verticalArrangement = Arrangement.spacedBy(playlistRowSpacing)
            ) {
                items(playlist.entries.size, key = { index -> playlist.entries[index].uri }) { index ->
                    val entry = playlist.entries[index]
                    var previousIndex by remember { mutableIntStateOf(index) }
                    val isDragged = entry.uri == draggedEntryUri
                    val placementOffset by
                    animateIntAsState(
                        targetValue =
                            if (isDragged || previousIndex == index) 0
                            else (previousIndex - index) * rowPitchPx.roundToInt(),
                        animationSpec =
                            tween(UiAnimationTimings.PLAYLIST_REORDER_MILLIS),
                        label = "playlist-entry-placement"
                    )
                    LaunchedEffect(index) { previousIndex = index }
                    Row(
                        modifier =
                            Modifier.fillMaxWidth()
                                .height(playlistRowHeight)
                                .graphicsLayer {
                                    translationY = if (isDragged) dragOffset else placementOffset.toFloat()
                                }
                                .clip(MaterialTheme.shapes.large)
                                .semantics {
                                    customActions = buildList {
                                        if (index > 0) add(CustomAccessibilityAction("Move up") {
                                            editorActions.moveEntry(playlist, index, -1)
                                            true
                                        })
                                        if (index < playlist.entries.lastIndex) add(CustomAccessibilityAction("Move down") {
                                            editorActions.moveEntry(playlist, index, 1)
                                            true
                                        })
                                    }
                                }
                                .combinedClickable(
                                    onLongClickLabel = "Entry actions",
                                    onClick = { editorActions.playEntry(playlist, entry) },
                                    onLongClick = { entryToRemove = index }
                                )
                                .padding(start = Spacing.page),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtworkThumbnail(
                            artworkUri = artworkByUri[entry.uri],
                            modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium)
                        )
                        Spacer(modifier = Modifier.size(Spacing.page))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = typography.bodyLarge)
                            Text(
                                trackSubtitle(entry.artist),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FavouriteButton(entry.uri in favouriteUris) { editorActions.toggleEntryFavourite(entry) }
                        Box(
                            modifier =
                                Modifier.size(48.dp).pointerInput(entry.uri, rowPitchPx) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            if (currentPlaylist.entries.none {
                                                    it.uri == entry.uri
                                                }
                                            )
                                                return@detectVerticalDragGestures
                                            draggedEntryUri = entry.uri
                                            dragOffset = 0f
                                        },
                                        onVerticalDrag = { change, amount ->
                                            change.consume()
                                            dragOffset += amount
                                            val draggedUri =
                                                draggedEntryUri
                                                    ?: return@detectVerticalDragGestures
                                            val currentIndex =
                                                currentPlaylist.entries
                                                    .indexOfFirst {
                                                        it.uri == draggedUri
                                                    }
                                            if (currentIndex < 0) {
                                                return@detectVerticalDragGestures
                                            }
                                            if (dragOffset > rowPitchPx / 2f &&
                                                currentIndex <
                                                currentPlaylist
                                                    .entries
                                                    .lastIndex
                                            ) {
                                                currentOnMoveEntry(
                                                    currentPlaylist,
                                                    currentIndex,
                                                    1
                                                )
                                                dragOffset -= rowPitchPx
                                            } else if (dragOffset < -rowPitchPx / 2f &&
                                                currentIndex > 0
                                            ) {
                                                currentOnMoveEntry(
                                                    currentPlaylist,
                                                    currentIndex,
                                                    -1
                                                )
                                                dragOffset += rowPitchPx
                                            }
                                        },
                                        onDragEnd = {
                                            draggedEntryUri = null
                                            dragOffset = 0f
                                        },
                                        onDragCancel = {
                                            draggedEntryUri = null
                                            dragOffset = 0f
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DragHandle,
                                contentDescription = "Reorder"
                            )
                        }
                        DropdownMenu(
                            expanded = entryToRemove == index,
                            onDismissRequest = { entryToRemove = null }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Remove from playlist") },
                                onClick = {
                                    editorActions.removeEntry(playlist, index)
                                    entryToRemove = null
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Cancel") },
                                onClick = { entryToRemove = null }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirmation) {
        ConfirmPlaylistActionDialog(
            title = "Clear ${playlist.name}?",
            message = "This removes every song from this list.",
            confirmLabel = "Clear",
            onDismiss = { showClearConfirmation = false },
            onConfirm = {
                editorActions.clear(playlist)
                showClearConfirmation = false
            }
        )
    }
    if (showAddStreamDialog) {
        AddStreamDialog(
            onDismiss = { showAddStreamDialog = false },
            onConfirm = { streamUrl ->
                editorActions.addStream(playlist, streamUrl)
                showAddStreamDialog = false
            }
        )
    }
}

@Composable
private fun AddStreamDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var streamUrl by rememberSaveable { mutableStateOf("") }
    val normalizedUrl = streamUrl.trim()
    val isHttpUrl =
        normalizedUrl.startsWith("http://", ignoreCase = true) ||
                normalizedUrl.startsWith("https://", ignoreCase = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add stream") },
        text = {
            OutlinedTextField(
                value = streamUrl,
                onValueChange = { streamUrl = it },
                singleLine = true,
                label = { Text("HTTP(S) stream or M3U URL") }
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            TextButton(onClick = { onConfirm(normalizedUrl) }, enabled = isHttpUrl) {
                Text("Add")
            }
        }
    )
}

@Composable
private fun ConfirmPlaylistActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } }
    )
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var playlistName by rememberSaveable(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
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
                onClick = { onConfirm(playlistName) },
                enabled = playlistName.isNotBlank()
            ) { Text(confirmLabel) }
        }
    )
}
