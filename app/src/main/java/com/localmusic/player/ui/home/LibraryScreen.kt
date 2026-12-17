package com.localmusic.player.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.localmusic.player.domain.model.LibraryFacet
import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SortOrder
import com.localmusic.player.ui.theme.Spacing

private val browsableFilters =
    setOf(
        LibraryFilter.Artists,
        LibraryFilter.Albums,
        LibraryFilter.Genres,
        LibraryFilter.Folders
    )

@Composable
internal fun LibraryContent(
    uiState: HomeUiState,
    songs: LazyPagingItems<Song>,
    listState: LazyListState,
    libraryActions: LibraryActions,
    songActions: SongActions,
    createPlaylist: (String) -> Unit
) {
    LibrarySearch(uiState, libraryActions)
    FilterRow(uiState, libraryActions)
    val filter = uiState.selectedFilter
    val selection = uiState.selectedBrowseValue
    val facetState = key(filter) { rememberLazyListState() }
    BackHandler(enabled = selection != null && uiState.selectedScreen == HomeScreenDestination.Home) {
        libraryActions.selectBrowseValue(null)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val browse = filter in browsableFilters
        val dualPane = browse && maxWidth >= 700.dp
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.page)) {
            if (browse && (dualPane || selection == null)) {
                BrowseFacetList(
                    filter = filter,
                    facets = uiState.libraryFacets,
                    selectedValue = selection,
                    listState = facetState,
                    onBrowseValueSelected = libraryActions.selectBrowseValue,
                    modifier = if (dualPane) Modifier.fillMaxWidth(0.38f) else Modifier.fillMaxSize()
                )
            }
            if (dualPane && selection == null) {
                if (uiState.libraryFacets.isNotEmpty()) {
                    EmptyState(
                        title = "Choose from ${filter.label.lowercase()}",
                        message = "Select an item to see its songs here.",
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            } else if (!browse || selection != null) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (selection != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { libraryActions.selectBrowseValue(null) }) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Back to ${filter.label}"
                                )
                            }
                            Text(
                                selection,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    LibrarySongs(
                        uiState, songs, listState,
                        songActions.forList(createPlaylist = createPlaylist),
                        libraryActions.addFolderSource
                    )
                }
            }
        }
    }
}

@Composable
private fun LibrarySongs(
    uiState: HomeUiState,
    songs: LazyPagingItems<Song>,
    listState: LazyListState,
    songListActions: SongListActions,
    onAddFolder: () -> Unit
) {
    val filter = uiState.selectedFilter
    val searching = uiState.searchQuery.isNotBlank()
    val allSongs = filter == LibraryFilter.AllSongs
    if (songs.itemCount == 0 && songs.loadState.refresh is LoadState.NotLoading &&
        !searching && allSongs && !uiState.isRefreshing
    ) {
        EmptyState(
            title = "No songs yet",
            message = "Allow audio access or add a folder to find your music.",
            modifier = Modifier.fillMaxSize()
        ) {
            Button(onClick = onAddFolder) { Text("Add folder") }
        }
    } else {
        PagedSongList(
            songs = songs,
            artworkBySongId = uiState.artworkBySongId,
            nowPlayingSongId = uiState.nowPlayingSong?.id,
            isPlaying = uiState.isPlaying,
            listState = listState,
            playlists = uiState.importedPlaylists,
            emptyTitle = when {
                uiState.isRefreshing -> "Finding music…"
                searching -> "No matches"
                filter == LibraryFilter.Favourites -> "No favourites yet"
                else -> "No songs here"
            },
            emptyMessage = when {
                uiState.isRefreshing -> "Songs will appear as your library updates."
                searching -> "Try a different search or clear the search field."
                filter == LibraryFilter.Favourites -> "Tap the heart by a song to save it here."
                else -> "Choose another filter or refresh your library."
            },
            actions = songListActions
        )
    }
}

@Composable
internal fun LibrarySearch(uiState: HomeUiState, actions: LibraryActions) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.tight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.tight)
    ) {
        MusicSearchField(
            query = uiState.searchQuery,
            onQueryChange = actions.updateSearch,
            hint = "Search music",
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = actions.refresh, enabled = !uiState.isRefreshing) {
            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh library")
        }
    }
}

@Composable
private fun FilterRow(uiState: HomeUiState, actions: LibraryActions) {
    val selected = uiState.selectedFilter
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.ordinal)
    LaunchedEffect(selected) {
        val visible = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected.ordinal }
        if (visible == null || visible.offset < 0 || visible.offset + visible.size > state.layoutInfo.viewportEndOffset) {
            state.scrollToItem(selected.ordinal)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.tight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.tight)
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            state = state,
            horizontalArrangement = Arrangement.spacedBy(Spacing.related)
        ) {
            items(LibraryFilter.entries, key = { it.name }) { filter ->
                val checked = filter == selected
                FilterChip(
                    selected = checked,
                    onClick = { actions.selectFilter(filter) },
                    label = { Text(filter.label) },
                    leadingIcon = if (checked) {
                        {
                            Icon(
                                Icons.Outlined.Check,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize)
                            )
                        }
                    } else null
                )
            }
        }
        SortOrderDropdown(uiState.sortOrder, actions.selectSortOrder)
    }
}

@Composable
private fun SortOrderDropdown(selectedSortOrder: SortOrder, onSortSelected: (SortOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sort by ${selectedSortOrder.label}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SortOrder.entries.forEach { sortOrder ->
                DropdownMenuItem(
                    text = { Text(sortOrder.label) },
                    trailingIcon = {
                        if (sortOrder == selectedSortOrder) Icon(Icons.Outlined.Check, contentDescription = "Selected")
                    },
                    onClick = {
                        onSortSelected(sortOrder)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun BrowseFacetList(
    filter: LibraryFilter,
    facets: List<LibraryFacet>,
    selectedValue: String?,
    listState: LazyListState,
    onBrowseValueSelected: (String) -> Unit,
    modifier: Modifier
) {
    if (facets.isEmpty()) {
        EmptyState(
            title = "No ${filter.label.lowercase()} found",
            message = "Try another search or choose a different filter.",
            modifier = modifier
        )
        return
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(bottom = Spacing.section),
        verticalArrangement = Arrangement.spacedBy(Spacing.tight)
    ) {
        // SQLite NOCASE only folds ASCII. Unicode case variants can be distinct facets.
        items(facets, key = { it.value }) { facet ->
            val selected = facet.value == selectedValue
            ListItem(
                modifier = Modifier.clip(MaterialTheme.shapes.large)
                    .clickable { onBrowseValueSelected(facet.value) },
                colors = musicRowColors(selected),
                headlineContent = { Text(facet.value, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(if (facet.songCount == 1) "1 song" else "${facet.songCount} songs")
                },
                trailingContent = {
                    if (selected) Icon(Icons.Outlined.Check, contentDescription = "Selected")
                    else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            )
        }
    }
}
