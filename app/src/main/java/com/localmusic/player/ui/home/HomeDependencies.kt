package com.localmusic.player.ui.home

import com.localmusic.player.artwork.ArtworkDiskCache
import com.localmusic.player.artwork.ArtworkPreferences
import com.localmusic.player.artwork.EmbeddedArtworkExtractor
import com.localmusic.player.bluetooth.CarModePreferences
import com.localmusic.player.domain.repository.MusicRepository
import com.localmusic.player.domain.repository.PlaybackController
import com.localmusic.player.domain.repository.RadioPreviewController
import com.localmusic.player.domain.repository.RadioStationDirectory
import com.localmusic.player.domain.repository.RemoteStreamController
import com.localmusic.player.domain.usecase.ExportMusicLibraryUseCase
import com.localmusic.player.domain.usecase.ImportStreamSourceUseCase
import com.localmusic.player.domain.usecase.SaveRadioStationUseCase
import com.localmusic.player.playback.PlaybackPreferences
import com.localmusic.player.playlist.PlaylistStore
import com.localmusic.player.settings.LibraryPreferences
import com.localmusic.player.settings.ThemePreferences

/** Explicit feature dependencies supplied by the Android composition root. */
data class LibraryDependencies(
    val repository: MusicRepository,
    val exportMusicLibrary: ExportMusicLibraryUseCase,
    val folderSourceUris: () -> List<String> = { emptyList() }
)

data class RadioDependencies(
    val importStreamSource: ImportStreamSourceUseCase,
    val stationDirectory: RadioStationDirectory,
    val saveRadioStation: SaveRadioStationUseCase,
    val previewController: RadioPreviewController
)

data class PlaybackDependencies(
    val controller: PlaybackController,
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
    val carModePreferences: CarModePreferences? = null,
    val themePreferences: ThemePreferences? = null
)
