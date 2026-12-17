package com.localmusic.player.ui.home

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.localmusic.player.domain.model.LibraryFacet
import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.domain.model.Song
import com.localmusic.player.playlist.M3uPlaylist
import com.localmusic.player.playlist.toM3uEntry
import com.localmusic.player.ui.theme.LocalMusicTheme
import com.localmusic.player.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
private fun CatalogPreview(content: @Composable () -> Unit) {
    LocalMusicTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = Spacing.page)) { content() }
        }
    }
}

private fun catalogSongs() = listOf(
    "From the Station to the Sea (Live acoustic version)",
    "Open Windows",
    "Summer at the Lake",
    "New Moon"
).mapIndexed { index, title ->
    Song(
        id = index.toString(),
        title = title,
        artist = "Avery Park",
        album = "First Light",
        durationMillis = 211000,
        dateAddedEpochSeconds = 0,
        folderName = "Music",
        uri = "content://media/external/audio/media/$index",
        isFavourite = index == 1
    )
}

@Preview(name = "Narrow library", widthDp = 320, heightDp = 580)
@Preview(name = "Large text", widthDp = 360, heightDp = 700, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Expanded library", widthDp = 960, heightDp = 640)
@Composable
private fun LibraryPreview() = CatalogPreview {
    val songs = remember { catalogSongs() }
    val pages = remember { MutableStateFlow(PagingData.from(songs)) }
    LibraryContent(
        uiState = HomeUiState(
            selectedFilter = LibraryFilter.Artists,
            selectedBrowseValue = "Avery Park",
            libraryFacets = listOf(
                LibraryFacet("Avery Park", 4),
                LibraryFacet("Chicago Chamber Ensemble", 12),
                LibraryFacet("Mina", 1)
            ),
            nowPlayingSong = songs.first(),
            isPlaying = true
        ),
        songs = pages.collectAsLazyPagingItems(),
        listState = rememberLazyListState(),
        libraryActions = LibraryActions({}, {}, {}, {}, {}, {}),
        songActions = SongActions({}, {}, {}, {}, { _, _ -> }, {}, {}),
        createPlaylist = {}
    )
}

@Preview(name = "Playlists", widthDp = 320, heightDp = 536, fontScale = 2f)
@Composable
private fun PlaylistsPreview() = CatalogPreview {
    val entries = catalogSongs().map(Song::toM3uEntry)
    PlaylistContent(
        uiState = HomeUiState(
            importedPlaylists = listOf(
                M3uPlaylist(M3uPlaylist.QUEUE_NAME, entries),
                M3uPlaylist("Early morning instrumental favourites", entries)
            )
        ),
        catalogActions = PlaylistCatalogActions({}, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}),
        documentActions = PlaylistDocumentActions({}, {}, {}),
        onOpenPlaylistEditor = {}
    )
}

@Preview(name = "Radio preview", widthDp = 360, heightDp = 600, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RadioPreview() = CatalogPreview {
    val stations = listOf(
        RadioStation("1", "North Coast Jazz Radio", "https://example.com/1", null),
        RadioStation("2", "Jazz from the South", "https://example.com/2", null)
    )
    RadioStationScreen(
        uiState = HomeUiState(
            radioSearchQuery = "Jazz",
            radioStations = stations,
            previewRadioStation = stations.first()
        ),
        onBack = {},
        actions = RadioActions({}, {}, {}, {}, { _, _ -> }),
        onAddToCurrentPlaylist = {},
        createPlaylist = {}
    )
}
