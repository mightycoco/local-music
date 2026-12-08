package com.localmusic.player

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.room.Room
import com.localmusic.player.artwork.ArtworkDiskCache
import com.localmusic.player.artwork.ArtworkPreferences
import com.localmusic.player.artwork.EmbeddedArtworkExtractor
import com.localmusic.player.bluetooth.CarModePreferences
import com.localmusic.player.cast.GoogleCastRemoteStreamController
import com.localmusic.player.data.database.LocalMusicDatabase
import com.localmusic.player.data.mediastore.CompositeMusicScanner
import com.localmusic.player.data.mediastore.MediaStoreMusicScanner
import com.localmusic.player.data.radio.RadioBrowserStationDirectory
import com.localmusic.player.data.repository.RoomMusicRepository
import com.localmusic.player.data.repository.SharedPreferencesLibraryRefreshState
import com.localmusic.player.data.saf.SafFolderMusicScanner
import com.localmusic.player.data.saf.SharedPreferencesSafFolderSourceStore
import com.localmusic.player.data.stream.HttpStreamSourceResolver
import com.localmusic.player.domain.usecase.AddFolderSourceUseCase
import com.localmusic.player.domain.usecase.ImportStreamSourceUseCase
import com.localmusic.player.domain.usecase.GetSongsByUrisUseCase
import com.localmusic.player.domain.usecase.ExportMusicLibraryUseCase
import com.localmusic.player.domain.usecase.ObserveLibraryPageUseCase
import com.localmusic.player.domain.usecase.PreviewRadioStationUseCase
import com.localmusic.player.domain.usecase.RefreshMusicLibraryUseCase
import com.localmusic.player.domain.usecase.RemoveFolderSourceUseCase
import com.localmusic.player.domain.usecase.SaveRadioStationUseCase
import com.localmusic.player.domain.usecase.SearchRadioStationsUseCase
import com.localmusic.player.domain.usecase.SetFavouriteUseCase
import com.localmusic.player.domain.usecase.StartPlaybackUseCase
import com.localmusic.player.domain.usecase.UpdateStreamMetadataUseCase
import com.localmusic.player.playback.Media3PlaybackController
import com.localmusic.player.playback.Media3RadioPreviewController
import com.localmusic.player.playback.PlaybackPreferences
import com.localmusic.player.playlist.RoomPlaylistStore
import com.localmusic.player.playlist.SharedPreferencesPlaylistStore
import com.localmusic.player.settings.LibraryPreferences
import com.localmusic.player.ui.home.LibraryDependencies
import com.localmusic.player.ui.home.RadioDependencies
import com.localmusic.player.ui.home.PlaybackDependencies
import com.localmusic.player.ui.home.ArtworkDependencies
import com.localmusic.player.ui.home.SettingsDependencies
import com.localmusic.player.ui.home.HomeViewModelFactory

/** Process-scoped database, with feature resources constructed only for a new ViewModel. */
@UnstableApi
internal object AppGraph {
    @Volatile private var sharedDatabase: LocalMusicDatabase? = null

    fun database(context: Context): LocalMusicDatabase = sharedDatabase ?: synchronized(this) {
        sharedDatabase ?: createDatabase(context).also { sharedDatabase = it }
    }

    private fun createDatabase(context: Context): LocalMusicDatabase {
        val created =
            Room.databaseBuilder(
                context.applicationContext,
                LocalMusicDatabase::class.java,
                "local-music.db"
            )
                .addMigrations(
                    LocalMusicDatabase.MIGRATION_1_2,
                    LocalMusicDatabase.MIGRATION_2_3,
                    LocalMusicDatabase.MIGRATION_3_4,
                    LocalMusicDatabase.MIGRATION_4_5,
                    LocalMusicDatabase.MIGRATION_5_6,
                    LocalMusicDatabase.MIGRATION_6_7,
                    LocalMusicDatabase.MIGRATION_7_8,
                    LocalMusicDatabase.MIGRATION_8_9
                )
                .build()
        return created
    }

    fun homeFactory(context: Context): ViewModelProvider.Factory {
        val application = context.applicationContext
        return object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                createHomeFactory(application).create(modelClass)
        }
    }

    private fun createHomeFactory(applicationContext: Context): HomeViewModelFactory {
        val database = database(applicationContext)
        val contentResolver = applicationContext.contentResolver
        val filesDir = applicationContext.filesDir
        val safFolderSourceStore =
            SharedPreferencesSafFolderSourceStore(
                applicationContext.getSharedPreferences("local-music-sources", Context.MODE_PRIVATE)
            )
        val repository =
            RoomMusicRepository(
                songDao = database.songDao(),
                musicScanner =
                    CompositeMusicScanner(
                        listOf(
                            MediaStoreMusicScanner(contentResolver, applicationContext = applicationContext),
                            SafFolderMusicScanner(
                                applicationContext,
                                safFolderSourceStore
                            )
                        )
                    ),
                safFolderSourceStore = safFolderSourceStore,
                refreshState = SharedPreferencesLibraryRefreshState(
                    applicationContext.getSharedPreferences("local-music-refresh", Context.MODE_PRIVATE)
                ),
                persistSafFolderPermission = { folderUri ->
                    contentResolver.takePersistableUriPermission(
                        android.net.Uri.parse(folderUri),
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            )
        val artworkCache = ArtworkDiskCache(filesDir)
        return HomeViewModelFactory(
            library = LibraryDependencies(
                observeLibraryPage = ObserveLibraryPageUseCase(repository),
                getSongsByUris = GetSongsByUrisUseCase(repository),
                exportMusicLibrary = ExportMusicLibraryUseCase(repository),
                refreshMusicLibrary = RefreshMusicLibraryUseCase(repository),
                addFolderSource = AddFolderSourceUseCase(repository),
                removeFolderSource = RemoveFolderSourceUseCase(repository),
                setFavourite = SetFavouriteUseCase(repository),
                folderSourceUris = safFolderSourceStore::folders
            ),
            radio = RadioDependencies(
                importStreamSource = ImportStreamSourceUseCase(HttpStreamSourceResolver(), repository),
                searchRadioStations = SearchRadioStationsUseCase(RadioBrowserStationDirectory()),
                saveRadioStation = SaveRadioStationUseCase(repository),
                updateStreamMetadata = UpdateStreamMetadataUseCase(repository),
                previewRadioStationUseCase = PreviewRadioStationUseCase(
                    Media3RadioPreviewController(applicationContext)
                )
            ),
            playback = PlaybackDependencies(
                startPlayback = StartPlaybackUseCase(Media3PlaybackController(applicationContext)),
                playlistStore = RoomPlaylistStore(
                    database.playlistDao(),
                    SharedPreferencesPlaylistStore(
                        applicationContext.getSharedPreferences("local-music-playlists", Context.MODE_PRIVATE)
                    )
                ),
                playbackPreferences = PlaybackPreferences(
                    applicationContext.getSharedPreferences("local-music-playback", Context.MODE_PRIVATE)
                )
            ),
            artwork = ArtworkDependencies(
                artworkExtractor = EmbeddedArtworkExtractor(applicationContext, artworkCache),
                artworkCache = artworkCache,
                artworkPreferences = ArtworkPreferences(
                    applicationContext.getSharedPreferences("local-music-artwork", Context.MODE_PRIVATE)
                )
            ),
            settings = SettingsDependencies(
                libraryPreferences = LibraryPreferences(
                    applicationContext.getSharedPreferences("local-music-library", Context.MODE_PRIVATE)
                ),
                carModePreferences = CarModePreferences(
                    applicationContext.getSharedPreferences("local-music-car-mode", Context.MODE_PRIVATE)
                )
            ),
            createRemoteStreamController = { GoogleCastRemoteStreamController(applicationContext) }
        )
    }
}
