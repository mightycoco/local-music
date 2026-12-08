package com.localmusic.player.ui.home

import com.localmusic.player.artwork.ArtworkDiskCache
import com.localmusic.player.artwork.ArtworkPreferences
import com.localmusic.player.artwork.EmbeddedArtworkExtractor
import com.localmusic.player.bluetooth.CarModePreferences
import com.localmusic.player.domain.repository.RemoteStreamController
import com.localmusic.player.domain.usecase.AddFolderSourceUseCase
import com.localmusic.player.domain.usecase.ExportMusicLibraryUseCase
import com.localmusic.player.domain.usecase.GetSongsByUrisUseCase
import com.localmusic.player.domain.usecase.ImportStreamSourceUseCase
import com.localmusic.player.domain.usecase.ObserveLibraryPageUseCase
import com.localmusic.player.domain.usecase.PreviewRadioStationUseCase
import com.localmusic.player.domain.usecase.RefreshMusicLibraryUseCase
import com.localmusic.player.domain.usecase.RemoveFolderSourceUseCase
import com.localmusic.player.domain.usecase.SaveRadioStationUseCase
import com.localmusic.player.domain.usecase.SearchRadioStationsUseCase
import com.localmusic.player.domain.usecase.SetFavouriteUseCase
import com.localmusic.player.domain.usecase.StartPlaybackUseCase
import com.localmusic.player.domain.usecase.UpdateStreamMetadataUseCase
import com.localmusic.player.playback.PlaybackPreferences
import com.localmusic.player.playlist.PlaylistStore
import com.localmusic.player.settings.LibraryPreferences

/** Explicit feature dependencies supplied by the Android composition root. */
data class LibraryDependencies(
    val observeLibraryPage: ObserveLibraryPageUseCase,
    val getSongsByUris: GetSongsByUrisUseCase,
    val exportMusicLibrary: ExportMusicLibraryUseCase,
    val refreshMusicLibrary: RefreshMusicLibraryUseCase,
    val addFolderSource: AddFolderSourceUseCase,
    val removeFolderSource: RemoveFolderSourceUseCase,
    val setFavourite: SetFavouriteUseCase,
    val folderSourceUris: () -> List<String> = { emptyList() }
)

data class RadioDependencies(
    val importStreamSource: ImportStreamSourceUseCase,
    val searchRadioStations: SearchRadioStationsUseCase,
    val saveRadioStation: SaveRadioStationUseCase,
    val updateStreamMetadata: UpdateStreamMetadataUseCase,
    val previewRadioStationUseCase: PreviewRadioStationUseCase
)

data class PlaybackDependencies(
    val startPlayback: StartPlaybackUseCase,
    val playlistStore: PlaylistStore? = null,
    val playbackPreferences: PlaybackPreferences? = null,
    val remoteStreamController: RemoteStreamController? = null
)

data class ArtworkDependencies(
    val artworkExtractor: EmbeddedArtworkExtractor? = null,
    val artworkCache: ArtworkDiskCache? = null,
    val artworkPreferences: ArtworkPreferences? = null
)

data class SettingsDependencies(
    val libraryPreferences: LibraryPreferences? = null,
    val carModePreferences: CarModePreferences? = null
)
