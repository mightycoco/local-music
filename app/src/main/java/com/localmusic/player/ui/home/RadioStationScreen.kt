package com.localmusic.player.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.ui.theme.Spacing

@Composable
internal fun RadioStationScreen(
    uiState: HomeUiState,
    onBack: () -> Unit,
    actions: RadioActions,
    onAddToCurrentPlaylist: (RadioStation) -> Unit,
    createPlaylist: (String) -> Unit
) {
    var stationToAddToNewPlaylist by remember { mutableStateOf<RadioStation?>(null) }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(Spacing.related)
    ) {
        CatalogHeader(title = "Radio stations", onBack = onBack)
        MusicSearchField(
            query = uiState.radioSearchQuery,
            onQueryChange = actions.updateQuery,
            hint = "Search stations",
            onSearch = actions.search,
            isSearching = uiState.isRadioSearchLoading
        )
        uiState.previewRadioStation?.let { station ->
            ListItem(
                modifier = Modifier.clip(MaterialTheme.shapes.large),
                colors = musicRowColors(selected = true),
                overlineContent = { Text("Previewing") },
                headlineContent = { Text(station.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = {
                    FilledIconButton(onClick = actions.stopPreview) {
                        Icon(Icons.Filled.Stop, contentDescription = "Stop preview")
                    }
                }
            )
        }
        uiState.radioPreviewError?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth()
            )
        }
        when {
            uiState.isRadioSearchLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.semantics { contentDescription = "Searching stations" })
            }

            uiState.radioSearchError != null -> EmptyState(
                title = "Search unavailable",
                message = uiState.radioSearchError,
                modifier = Modifier.fillMaxSize()
            ) {
                Button(onClick = actions.search, enabled = uiState.radioSearchQuery.isNotBlank()) {
                    Text("Retry")
                }
            }

            uiState.hasSearchedRadioStations && uiState.radioStations.isEmpty() -> EmptyState(
                title = "No stations found",
                message = "Try another station name or genre.",
                modifier = Modifier.fillMaxSize()
            )

            uiState.radioStations.isEmpty() -> EmptyState(
                title = "Find a radio station",
                message = "Search the Radio Browser directory, then tap a station to preview it.",
                modifier = Modifier.fillMaxSize()
            )

            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(uiState.radioStations, key = RadioStation::id) { station ->
                    RadioStationRow(
                        station = station,
                        onPreview = actions.preview,
                        onAddToCurrentPlaylist = { onAddToCurrentPlaylist(station) },
                        onAddToNewPlaylist = { stationToAddToNewPlaylist = station }
                    )
                }
            }
        }
    }
    stationToAddToNewPlaylist?.let { station ->
        CreatePlaylistDialog(
            onDismiss = { stationToAddToNewPlaylist = null },
            onCreate = { playlistName ->
                createPlaylist(playlistName)
                actions.addToPlaylist(station, playlistName.trim())
                stationToAddToNewPlaylist = null
            }
        )
    }
}

@Composable
private fun RadioStationRow(
    station: RadioStation,
    onPreview: (RadioStation) -> Unit,
    onAddToCurrentPlaylist: () -> Unit,
    onAddToNewPlaylist: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clip(MaterialTheme.shapes.large)
            .clickable(onClickLabel = "Preview station") { onPreview(station) },
        leadingContent = {
            val painter = rememberAsyncImagePainter(station.faviconUrl)
            Box(
                modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (painter.state is AsyncImagePainter.State.Success) {
                    Image(painter, contentDescription = null, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Outlined.Radio, contentDescription = null)
                }
            }
        },
        headlineContent = { Text(station.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier.semantics {
                        contentDescription = "Station actions"
                    }
                ) {
                    Icon(imageVector = Icons.Outlined.MoreVert, contentDescription = null)
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Add to playlist") },
                        onClick = {
                            showMenu = false
                            onAddToCurrentPlaylist()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to new playlist") },
                        onClick = {
                            showMenu = false
                            onAddToNewPlaylist()
                        }
                    )
                }
            }
        }
    )
}
