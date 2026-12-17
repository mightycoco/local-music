package com.localmusic.player.ui.home

import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localmusic.player.artwork.ArtworkCoordinator
import com.localmusic.player.bluetooth.CarAudioDevice
import com.localmusic.player.cast.RemoteHandoffCoordinator
import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.LibraryFacet
import com.localmusic.player.domain.model.LibraryQuery
import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.domain.model.RemoteStreamState
import com.localmusic.player.domain.model.RemoteStreamStatus
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.model.SortOrder
import com.localmusic.player.domain.repository.RepeatMode
import com.localmusic.player.playback.CrossfadeSettings
import com.localmusic.player.playlist.M3uPlaylist
import com.localmusic.player.playlist.M3uPlaylistCodec
import com.localmusic.player.playlist.M3uPlaylistEntry
import com.localmusic.player.playlist.PlaylistMutationWriter
import com.localmusic.player.playlist.toM3uEntry
import com.localmusic.player.playlist.withQueueFirst
import com.localmusic.player.ui.theme.AppThemeMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** ViewModel for library browsing, filtering, sorting, and search state. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeViewModel(
    library: LibraryDependencies,
    radio: RadioDependencies,
    playback: PlaybackDependencies,
    artwork: ArtworkDependencies = ArtworkDependencies(),
    settings: SettingsDependencies = SettingsDependencies(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val musicRepository = library.repository
    private val exportMusicLibrary = library.exportMusicLibrary
    private val folderSourceUris = library.folderSourceUris
    private val importStreamSource = radio.importStreamSource
    private val stationDirectory = radio.stationDirectory
    private val saveRadioStation = radio.saveRadioStation
    private val previewController = radio.previewController
    private val playbackController = playback.controller
    private val playlistStore = playback.playlistStore
    private val playbackPreferences = playback.playbackPreferences
    private val remoteStreamController = playback.remoteStreamController
    private val artworkExtractor = artwork.artworkExtractor
    private val artworkCache = artwork.artworkCache
    private val artworkPreferences = artwork.artworkPreferences
    private val libraryPreferences = settings.libraryPreferences
    private val carModePreferences = settings.carModePreferences

    private data class LibrarySelection(val filter: LibraryFilter, val browseValue: String? = null)

    private data class LibraryDefaults(val filter: LibraryFilter, val sortOrder: SortOrder)

    private val defaults = MutableStateFlow(
        LibraryDefaults(
            libraryPreferences?.defaultFilter() ?: LibraryFilter.AllSongs,
            libraryPreferences?.defaultSortOrder() ?: SortOrder.NewestAdded
        )
    )
    // A filter and its selected facet must change together: All Songs cannot
    // receive a query containing the previous artist/album/folder selection.
    private val librarySelection = MutableStateFlow(LibrarySelection(defaults.value.filter))
    private val sortOrder = MutableStateFlow(defaults.value.sortOrder)
    private val searchQuery = MutableStateFlow("")
    private val loadedLibrarySongs = MutableStateFlow<List<Song>>(emptyList())
    private val radioSearchQuery = MutableStateFlow("")
    private val radioStations = MutableStateFlow<List<RadioStation>>(emptyList())
    private val isRadioSearchLoading = MutableStateFlow(false)
    private val radioSearchError = MutableStateFlow<String?>(null)
    private val hasSearchedRadioStations = MutableStateFlow(false)
    private val selectedScreen = MutableStateFlow(HomeScreenDestination.Home)
    private val nowPlayingSongId = MutableStateFlow<String?>(null)
    private val playbackQueueSongIds = MutableStateFlow<List<String>>(emptyList())
    private val playbackSongsById = MutableStateFlow<Map<String, Song>>(emptyMap())
    private val isPlaying = MutableStateFlow(false)
    private val playbackProgress = MutableStateFlow(0f)
    private val playbackDurationMillis = MutableStateFlow(0L)
    private val visualizerLevels = MutableStateFlow<List<Float>>(emptyList())
    private val isShuffleEnabled = MutableStateFlow(false)
    private val repeatMode = MutableStateFlow(RepeatMode.Off)
    private val remoteStreamState = MutableStateFlow(RemoteStreamState())
    private val themePreferences = settings.themePreferences
    private val themeMode = MutableStateFlow(themePreferences?.mode() ?: AppThemeMode.FollowSystem)
    private val dynamicColorEnabled = MutableStateFlow(themePreferences?.dynamicColorEnabled() ?: false)
    private val importedPlaylists = MutableStateFlow<List<M3uPlaylist>>(emptyList())
    private val playlistSongs = MutableStateFlow<List<Song>>(emptyList())
    private val sourceFolderUris = MutableStateFlow(folderSourceUris())
    private val artworkBySongId = MutableStateFlow<Map<String, String>>(emptyMap())
    private val artworkCacheSizeBytes = MutableStateFlow(0L)
    private val isExternalArtworkDownloadEnabled =
        MutableStateFlow(artworkPreferences?.isExternalArtworkDownloadEnabled() ?: false)
    private val isVisualizerPreferred =
        MutableStateFlow(artworkPreferences?.isVisualizerPreferred() ?: false)
    private val crossfadeSettings = MutableStateFlow(playbackPreferences?.crossfadeSettings() ?: CrossfadeSettings())
    private val isCarAudioDetected = MutableStateFlow(false)
    private val isCarModeManuallyEnabled =
        MutableStateFlow(carModePreferences?.isManuallyEnabled() ?: false)
    private val isKeepDisplayOnEnabled =
        MutableStateFlow(carModePreferences?.isKeepDisplayOnEnabled() ?: true)
    private val connectedCarAudioDevices = MutableStateFlow<List<CarAudioDevice>>(emptyList())
    private val markedCarDeviceIds =
        MutableStateFlow(carModePreferences?.markedCarDeviceIds().orEmpty())
    private val isRefreshing = MutableStateFlow(false)
    private val refreshError = MutableStateFlow<String?>(null)
    private val playlistCodec = M3uPlaylistCodec()
    private val operationErrors = CoroutineExceptionHandler { _, error ->
        refreshError.value = error.message ?: "The operation could not be completed. Try again."
    }
    private val playlistWriter = PlaylistMutationWriter(viewModelScope, playlistStore, ioDispatcher) { error ->
        refreshError.value = error.message ?: "Could not save playlist changes"
    }
    private var playlistsLoaded = false
    private val changedPlaylistNames = mutableSetOf<String>()
    private var hasRequestedInitialRefresh = false
    private var queueMutationGeneration = 0L
    private var libraryNavigationGeneration = 0L
    private val libraryNavigationMutex = Mutex()
    private var hasObservedActiveQueue = false
    private var pendingPlaybackSongId: String? = null
    private val remoteHandoffCoordinator = RemoteHandoffCoordinator()
    private val artworkCoordinator = ArtworkCoordinator(
        viewModelScope,
        local = { artworkExtractor?.localArtworkFor(it)?.toString() },
        remote = { artworkExtractor?.downloadArtworkFor(it)?.toString() },
        allowRemote = { isExternalArtworkDownloadEnabled.value },
        dispatcher = ioDispatcher
    )


    init {
        viewModelScope.launch(operationErrors) {
            playbackPreferences?.observeCrossfadeSettings()?.collect { crossfadeSettings.value = it }
        }
        viewModelScope.launch(operationErrors) {
            playbackQueueSongIds.collectLatest { ids ->
                val missing = ids.filterNot(playbackSongsById.value::containsKey)
                if (missing.isNotEmpty()) {
                    operationResult { musicRepository.songsByIds(missing) }.onSuccess { songs ->
                        playbackSongsById.update { existing -> existing + songs.associateBy(Song::id) }
                    }.onFailure(::reportOperationError)
                }
            }
        }
        viewModelScope.launch(operationErrors) {
            artworkCoordinator.artwork.collect { artworkBySongId.value = it }
        }
        viewModelScope.launch(operationErrors) {
            combine(nowPlayingSongId, playbackSongsById) { id, songs -> songs[id] }
                .distinctUntilChanged().collect { song ->
                    song?.let { artworkCoordinator.request(listOf(it)) }
                }
        }
        viewModelScope.launch(operationErrors + ioDispatcher) {
            artworkCacheSizeBytes.value = artworkCache?.sizeBytes() ?: 0L
        }
        viewModelScope.launch(operationErrors) {
            val restorationGeneration = queueMutationGeneration
            val storedPlaylists = playlistWriter.load()
            importedPlaylists.value = (storedPlaylists.filterNot { it.name in changedPlaylistNames } +
                importedPlaylists.value).distinctBy(M3uPlaylist::name).withQueueFirst()
            playlistsLoaded = true
            changedPlaylistNames.clear()
            ensureQueuePlaylist()
            restorePersistedQueue(importedPlaylists.value, restorationGeneration)
        }
        viewModelScope.launch(operationErrors) {
            playbackController.observePlayback().collect { playback ->
                val pendingSongId = pendingPlaybackSongId
                if (!shouldApplyPlaybackSnapshot(
                        pendingSongId = pendingSongId,
                        observedSongId = playback.songId,
                        observedQueueSongIds = playback.queueSongIds
                    )
                ) return@collect
                if (pendingSongId != null) pendingPlaybackSongId = null
                if (playback.queueSongIds.isNotEmpty()) hasObservedActiveQueue = true
                nowPlayingSongId.value = playback.songId
                playbackQueueSongIds.value = playback.queueSongIds
                playbackSongsById.value[playback.songId]?.takeIf { it.uri != playbackPreferences?.lastPlayedSongUri() }?.let { song ->
                    playbackPreferences?.setLastPlayedSongUri(song.uri)
                }
                updateRemoteStreamMetadata(playback)
                isPlaying.value = playback.isPlaying
                playbackProgress.value = playback.progress
                playbackDurationMillis.value = playback.durationMillis
                visualizerLevels.value = playback.visualizerLevels
                isShuffleEnabled.value = playback.isShuffleEnabled
                repeatMode.value = playback.repeatMode
                playback.errorMessage?.let { refreshError.value = "Playback failed: $it" }
            }
        }
        viewModelScope.launch(operationErrors) {
            combine(nowPlayingSongId, playbackSongsById) { songId, songsById -> songsById[songId] }
                .collect { song -> remoteStreamController?.prepare(song) }
        }
        viewModelScope.launch(operationErrors) {
            remoteStreamController?.state?.collect { remoteState ->
                remoteStreamState.value = remoteState
                // The service publishes the acknowledged stop of both main engines.
            }
        }
    }

    private val selectionState =
        combine(librarySelection, sortOrder, searchQuery, selectedScreen, defaults) {
                selection, order, query, screen, saved ->
            HomeUiState(
                defaultFilter = saved.filter,
                defaultSortOrder = saved.sortOrder,
                selectedFilter = selection.filter,
                selectedBrowseValue = selection.browseValue,
                sortOrder = order,
                searchQuery = query,
                selectedScreen = screen
            )
        }
            .combine(sourceFolderUris) { state, folderUris ->
                state.copy(folderSourceUris = folderUris)
            }

    private val appearanceState =
        combine(
            themeMode, dynamicColorEnabled, isExternalArtworkDownloadEnabled, isVisualizerPreferred,
            ::AppearanceState
        )

    private val carModeState =
        combine(
            isCarAudioDetected,
            isCarModeManuallyEnabled,
            isKeepDisplayOnEnabled,
            connectedCarAudioDevices,
            markedCarDeviceIds
        ) { carAudioDetected, manuallyEnabled, keepDisplayOnEnabled, connectedDevices, markedDeviceIds ->
            CarModeState(
                isEnabled = carAudioDetected || manuallyEnabled,
                isCarAudioConnected = carAudioDetected,
                isManuallyEnabled = manuallyEnabled,
                isKeepDisplayOnEnabled = keepDisplayOnEnabled,
                connectedDevices = connectedDevices,
                markedDeviceIds = markedDeviceIds
            )
        }

    private val statusState =
        combine(importedPlaylists, carModeState, appearanceState, isRefreshing, refreshError) { playlists,
                                                                                                carMode,
                                                                                                appearance,
                                                                                                refreshing,
                                                                                                error ->
            HomeUiState(
                importedPlaylists = playlists,
                isCarMode = carMode.isEnabled,
                isCarAudioConnected = carMode.isCarAudioConnected,
                isCarModeManuallyEnabled = carMode.isManuallyEnabled,
                isKeepDisplayOnEnabled = carMode.isKeepDisplayOnEnabled,
                connectedCarAudioDevices = carMode.connectedDevices,
                markedCarDeviceIds = carMode.markedDeviceIds,
                themeMode = appearance.themeMode,
                dynamicColorEnabled = appearance.dynamicColorEnabled,
                isExternalArtworkDownloadEnabled =
                    appearance.isExternalArtworkDownloadEnabled,
                isVisualizerPreferred = appearance.isVisualizerPreferred,
                isRefreshing = refreshing,
                refreshError = error
            )
        }
            .combine(artworkCacheSizeBytes) { state, cacheSizeBytes ->
                state.copy(artworkCacheSizeBytes = cacheSizeBytes)
            }
            .combine(crossfadeSettings) { state, crossfade ->
                state.copy(isCrossfadeEnabled = crossfade.enabled, crossfadeDurationSeconds = crossfade.durationSeconds)
            }

    private val radioBrowserState =
        combine(
            radioSearchQuery, radioStations, isRadioSearchLoading, radioSearchError,
            hasSearchedRadioStations
        ) { query,
            stations,
            loading,
            error,
            hasSearched ->
            HomeUiState(
                radioSearchQuery = query,
                radioStations = stations,
                isRadioSearchLoading = loading,
                radioSearchError = error,
                hasSearchedRadioStations = hasSearched
            )
        }
            .combine(previewController.previewStation) { state, previewStation ->
                state.copy(previewRadioStation = previewStation)
            }
            .combine(previewController.previewError) { state, previewError ->
                state.copy(radioPreviewError = previewError)
            }

    private val playbackModeState =
        combine(isShuffleEnabled, repeatMode) { shuffleEnabled, selectedRepeatMode ->
            PlaybackModeState(
                isShuffleEnabled = shuffleEnabled,
                repeatMode = selectedRepeatMode
            )
        }

    val playbackPosition: StateFlow<PlaybackPositionState> =
        combine(playbackProgress, playbackDurationMillis, visualizerLevels) { progress, duration, levels ->
            PlaybackPositionState(progress, duration, levels)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackPositionState())

    private val controlsState =
        combine(selectionState, statusState, radioBrowserState) { selection, status, radio ->
            selection.copy(
                importedPlaylists = status.importedPlaylists,
                isCarMode = status.isCarMode,
                isCarAudioConnected = status.isCarAudioConnected,
                isKeepDisplayOnEnabled = status.isKeepDisplayOnEnabled,
                artworkCacheSizeBytes = status.artworkCacheSizeBytes,
                isCarModeManuallyEnabled = status.isCarModeManuallyEnabled,
                connectedCarAudioDevices = status.connectedCarAudioDevices,
                markedCarDeviceIds = status.markedCarDeviceIds,
                themeMode = status.themeMode,
                dynamicColorEnabled = status.dynamicColorEnabled,
                isExternalArtworkDownloadEnabled = status.isExternalArtworkDownloadEnabled,
                isVisualizerPreferred = status.isVisualizerPreferred,
                isCrossfadeEnabled = status.isCrossfadeEnabled,
                crossfadeDurationSeconds = status.crossfadeDurationSeconds,
                isRefreshing = status.isRefreshing,
                refreshError = status.refreshError,
                radioSearchQuery = radio.radioSearchQuery,
                radioStations = radio.radioStations,
                isRadioSearchLoading = radio.isRadioSearchLoading,
                radioSearchError = radio.radioSearchError,
                hasSearchedRadioStations = radio.hasSearchedRadioStations,
                previewRadioStation = radio.previewRadioStation,
                radioPreviewError = radio.radioPreviewError
            )
        }

    private fun libraryQueryFor(
        selection: LibrarySelection,
        order: SortOrder,
        query: String,
        screen: HomeScreenDestination
    ): LibraryQuery = LibraryQuery(
        filter = if (screen == HomeScreenDestination.Favourites) LibraryFilter.Favourites else selection.filter,
        browseValue = if (screen == HomeScreenDestination.Favourites) null else selection.browseValue,
        sortOrder = order,
        searchQuery = query
    )

    private fun currentLibraryQuery(): LibraryQuery =
        libraryQueryFor(librarySelection.value, sortOrder.value, searchQuery.value, selectedScreen.value)

    private val libraryQuery =
        combine(librarySelection, sortOrder, searchQuery, selectedScreen, ::libraryQueryFor)
            .distinctUntilChanged()

    val libraryPagingData: Flow<PagingData<Song>> =
        libraryQuery.flatMapLatest(musicRepository::pageLibrary).cachedIn(viewModelScope)

    private val libraryFacets: Flow<List<LibraryFacet>> =
        // Wide layouts keep the facet list alongside the selected songs. Selecting a row
        // should only replace the detail query, without restarting the facet observer.
        libraryQuery.map { it.copy(browseValue = null) }.distinctUntilChanged().flatMapLatest { query ->
            if (query.filter.supportsFacets()) {
                musicRepository.observeLibraryFacets(query)
            } else {
                flowOf(emptyList())
            }
        }

    private val libraryControlsState =
        combine(controlsState, libraryFacets) { state, facets ->
            state.copy(libraryFacets = facets)
        }

    private data class QueueProjection(val nowPlaying: Song?, val songs: List<Song>)

    private val queueProjection = combine(
        loadedLibrarySongs, playbackSongsById, nowPlayingSongId, playbackQueueSongIds
    ) { loaded, active, songId, queueIds ->
        val byId = loaded.associateBy(Song::id) + active
        QueueProjection(byId[songId], resolvePlaybackQueue(queueIds, byId))
    }.flowOn(computationDispatcher).distinctUntilChanged()

    private val playlistArtworkState = combine(playlistSongs, artworkBySongId) { songs, artwork ->
        playlistArtworkByUri(songs, artwork)
    }.flowOn(computationDispatcher).distinctUntilChanged()

    private val libraryContentState = combine(
        loadedLibrarySongs, libraryControlsState, artworkBySongId, playlistSongs
    ) { songs, controls, artwork, visiblePlaylistSongs ->
        controls.copy(
            songs = songs,
            favouriteSongs = if (controls.selectedScreen == HomeScreenDestination.Favourites) songs else emptyList(),
            favouriteUris = (songs + visiblePlaylistSongs).filter(Song::isFavourite).mapTo(mutableSetOf(), Song::uri),
            artworkBySongId = artwork
        )
    }.flowOn(computationDispatcher)

    val uiState: StateFlow<HomeUiState> = combine(
        libraryContentState, queueProjection, playlistArtworkState, isPlaying, playbackModeState
    ) { state, queue, playlistArtwork, playing, mode ->
        state.copy(
            nowPlayingSong = queue.nowPlaying,
            playbackQueue = queue.songs,
            isPlaying = queue.nowPlaying != null && playing,
            isShuffleEnabled = mode.isShuffleEnabled,
            repeatMode = mode.repeatMode,
            playlistArtworkByUri = playlistArtwork
        )
    }.combine(remoteStreamState) { state, remote ->
        val ownsPlayback = remoteHandoffCoordinator.ownsPlayback(remote, state.nowPlayingSong)
        state.copy(
            isPlaying = if (ownsPlayback) remote.status != RemoteStreamStatus.Paused else state.isPlaying,
            remoteStreamState = remote
        )
    }.catch { error ->
        reportOperationError(error)
        emit(HomeUiState(refreshError = error.message ?: "Could not load the library"))
    }.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000),
        HomeUiState(themeMode = themeMode.value, dynamicColorEnabled = dynamicColorEnabled.value)
    )

    fun selectFilter(filter: LibraryFilter) {
        libraryNavigationGeneration++
        librarySelection.value = LibrarySelection(filter)
    }

    fun selectBrowseValue(value: String?) {
        libraryNavigationGeneration++
        librarySelection.update { selection ->
            selection.copy(browseValue = value.takeIf { selection.filter.supportsFacets() })
        }
    }

    fun selectSortOrder(order: SortOrder) {
        libraryNavigationGeneration++
        sortOrder.value = order
    }

    fun setDefaultFilter(filter: LibraryFilter) {
        libraryPreferences?.setDefaultFilter(filter)
        defaults.update { it.copy(filter = filter) }
        selectFilter(filter)
    }

    fun setDefaultSortOrder(order: SortOrder) {
        libraryPreferences?.setDefaultSortOrder(order)
        defaults.update { it.copy(sortOrder = order) }
        selectSortOrder(order)
    }

    fun setCrossfadeEnabled(enabled: Boolean) {
        crossfadeSettings.update { it.copy(enabled = enabled) }
        playbackPreferences?.setCrossfadeEnabled(enabled)
    }

    fun setCrossfadeDurationSeconds(seconds: Int) {
        crossfadeSettings.update { it.copy(durationSeconds = seconds).validated() }
        playbackPreferences?.setCrossfadeDurationSeconds(seconds)
    }

    fun updateSearchQuery(query: String) {
        libraryNavigationGeneration++
        searchQuery.value = query
    }

    fun updateLoadedLibrarySongs(songs: List<Song>) {
        loadedLibrarySongs.value = songs
    }

    fun updateRadioSearchQuery(query: String) {
        radioSearchQuery.value = query
    }

    fun openRadioBrowser() {
        selectScreen(HomeScreenDestination.RadioBrowser)
    }

    fun searchRadioStations() {
        val query = radioSearchQuery.value.trim()
        if (query.isEmpty() || isRadioSearchLoading.value) return

        viewModelScope.launch(operationErrors) {
            isRadioSearchLoading.value = true
            radioSearchError.value = null
            hasSearchedRadioStations.value = true
            operationResult { stationDirectory.search(query) }
                .onSuccess { stations -> radioStations.value = stations }
                .onFailure { error ->
                    radioStations.value = emptyList()
                    radioSearchError.value = error.message ?: "Radio search failed"
                }
            isRadioSearchLoading.value = false
        }
    }

    fun selectScreen(destination: HomeScreenDestination) {
        if (selectedScreen.value != destination) libraryNavigationGeneration++
        if (selectedScreen.value == HomeScreenDestination.RadioBrowser && destination != HomeScreenDestination.RadioBrowser) {
            stopRadioPreview()
        }
        selectedScreen.value = destination
        if (destination != HomeScreenDestination.NowPlaying) {
            playbackController.setVisualizerEnabled(false)
        }
    }

    fun refreshLibraryOnce() {
        if (hasRequestedInitialRefresh) return
        hasRequestedInitialRefresh = true
        refreshLibrary(force = false)
    }

    fun refreshLibrary(force: Boolean = true) {
        if (isRefreshing.value) return

        viewModelScope.launch(operationErrors) {
            isRefreshing.value = true
            refreshError.value = null
            operationResult { musicRepository.refreshLibrary(force) }.onFailure { error ->
                refreshError.value = error.message ?: "Library refresh failed"
            }
            isRefreshing.value = false
        }
    }

    fun addFolderSource(folderUri: String) {
        viewModelScope.launch(operationErrors) {
            isRefreshing.value = true
            refreshError.value = null
            operationResult { musicRepository.addFolderSource(folderUri) }
                .onSuccess { sourceFolderUris.value = folderSourceUris() }
                .onFailure { error ->
                    refreshError.value = error.message ?: "Folder import failed"
                }
            isRefreshing.value = false
        }
    }

    fun removeFolderSource(folderUri: String) {
        viewModelScope.launch(operationErrors) {
            isRefreshing.value = true
            refreshError.value = null
            operationResult { musicRepository.removeFolderSource(folderUri) }
                .onSuccess { sourceFolderUris.value = folderSourceUris() }
                .onFailure { error ->
                    refreshError.value = error.message ?: "Folder removal failed"
                }
            isRefreshing.value = false
        }
    }

    fun toggleFavourite(song: Song) {
        viewModelScope.launch(operationErrors) {
            val isFavourite = !song.isFavourite
            operationResult { musicRepository.setFavourite(song.id, isFavourite) }
                .onSuccess {
                    playlistSongs.value = playlistSongs.value.map {
                        if (it.id == song.id) it.copy(isFavourite = isFavourite) else it
                    }
                    playbackSongsById.value =
                        playbackSongsById.value.mapValues { (_, playbackSong) ->
                            if (playbackSong.id == song.id) playbackSong.copy(isFavourite = isFavourite)
                            else playbackSong
                        }
                }
                .onFailure { error ->
                    refreshError.value = error.message ?: "Favourite update failed"
                }
        }
    }

    fun togglePlaylistEntryFavourite(entry: M3uPlaylistEntry) {
        viewModelScope.launch(operationErrors) {
            musicRepository.songsByUris(listOf(entry.uri)).firstOrNull()?.let(::toggleFavourite)
        }
    }

    fun playSong(song: Song) {
        libraryNavigationGeneration++
        selectLibrarySong(song, startPlayback = true)
    }

    private fun selectLibrarySong(song: Song, startPlayback: Boolean) {
        val queue =
            importedPlaylists.value.firstOrNull { it.name == M3uPlaylist.QUEUE_NAME }
                ?: M3uPlaylist(name = M3uPlaylist.QUEUE_NAME, entries = emptyList())
        val isAlreadyQueued = queue.entries.any { it.uri == song.uri }
        val updatedQueue =
            if (isAlreadyQueued) queue
            else queue.copy(entries = queue.entries + song.toM3uEntry())

        queueMutationGeneration++
        refreshError.value = null
        if (!isAlreadyQueued) savePlaylist(updatedQueue)
        playbackPreferences?.setLastPlayedSongUri(song.uri)
        pendingPlaybackSongId = song.id
        nowPlayingSongId.value = song.id
        if (song.id !in playbackQueueSongIds.value) {
            playbackQueueSongIds.value = playbackQueueSongIds.value + song.id
        }
        playbackSongsById.value = playbackSongsById.value + (song.id to song)
        if (startPlayback) isPlaying.value = true
        playbackProgress.value = 0f
        playbackDurationMillis.value = 0L
        operationResult { playbackController.enqueueAndSelect(song, startPlayback) }.onFailure { error ->
            pendingPlaybackSongId = null
            isPlaying.value = false
            refreshError.value = error.message ?: "Playback failed"
        }
    }

    fun playFavourites(song: Song) {
        val favourites = uiState.value.favouriteSongs
        if (song !in favourites) return

        savePlaylist(
            M3uPlaylist(
                name = M3uPlaylist.QUEUE_NAME,
                entries = favourites.map(Song::toM3uEntry)
            )
        )
        playSongs(queue = favourites, startSong = song)
    }

    fun playQueuedSong(song: Song) {
        val queue = uiState.value.playbackQueue
        if (song !in queue) return

        playSongs(queue = queue, startSong = song)
    }

    fun playPlaylist(playlist: M3uPlaylist) {
        viewModelScope.launch(operationErrors) {
            val songsByUri = musicRepository.songsByUris(playlist.entries.map(M3uPlaylistEntry::uri)).associateBy(Song::uri)
            val playlistSongs = playlist.entries.mapNotNull { entry -> songsByUri[entry.uri] }
            val firstSong = playlistSongs.firstOrNull()
            if (firstSong == null) {
                refreshError.value = "No playable songs found in ${playlist.name}"
                return@launch
            }
            savePlaylist(M3uPlaylist(name = M3uPlaylist.QUEUE_NAME, entries = playlist.entries))
            playSongs(queue = playlistSongs, startSong = firstSong)
        }
    }

    fun playPlaylistEntry(playlist: M3uPlaylist, entry: M3uPlaylistEntry) {
        viewModelScope.launch(operationErrors) {
            val songsByUri = musicRepository.songsByUris(playlist.entries.map(M3uPlaylistEntry::uri)).associateBy(Song::uri)
            val playlistSongs = playlist.entries.mapNotNull { playlistEntry -> songsByUri[playlistEntry.uri] }
            val selectedSong = songsByUri[entry.uri]
            if (selectedSong == null || playlistSongs.isEmpty()) {
                refreshError.value = "No playable song found for ${entry.title}"
                return@launch
            }
            savePlaylist(M3uPlaylist(name = M3uPlaylist.QUEUE_NAME, entries = playlist.entries))
            playSongs(queue = playlistSongs, startSong = selectedSong)
        }
    }

    private fun playSongs(queue: List<Song>, startSong: Song) {
        libraryNavigationGeneration++
        val replacementQueue = resolveReplacementQueue(queue, startSong)
        queueMutationGeneration++
        refreshError.value = null
        savePlaylist(
            M3uPlaylist(
                name = M3uPlaylist.QUEUE_NAME,
                entries = replacementQueue.map(Song::toM3uEntry)
            )
        )
        playbackPreferences?.setLastPlayedSongUri(startSong.uri)
        pendingPlaybackSongId = startSong.id
        nowPlayingSongId.value = startSong.id
        playbackQueueSongIds.value = replacementQueue.map(Song::id)
        playbackSongsById.value = replacementQueue.associateBy(Song::id)
        isPlaying.value = true
        playbackProgress.value = 0f
        playbackDurationMillis.value = 0L
        selectedScreen.value = HomeScreenDestination.NowPlaying

        viewModelScope.launch(operationErrors + computationDispatcher) {
            operationResult { playbackController.play(replacementQueue, startSong.id) }.onFailure { error ->
                withContext(Dispatchers.Main) {
                    pendingPlaybackSongId = null
                    isPlaying.value = false
                    refreshError.value = error.message ?: "Playback failed"
                }
            }
        }
    }

    fun togglePlayback() {
        libraryNavigationGeneration++
        if (nowPlayingSongId.value == null) return
        val remoteState = remoteStreamState.value
        if (remoteStateMatchesCurrentSong(remoteState)) {
            operationResult {
                if (remoteState.status != RemoteStreamStatus.Paused) {
                    remoteStreamController?.pause()
                } else {
                    remoteStreamController?.play()
                }
            }.onFailure { error ->
                refreshError.value = error.message ?: "Cast playback control failed"
            }
            return
        }
        operationResult { if (isPlaying.value) playbackController.pause() else playbackController.resume() }
            .onSuccess { isPlaying.value = !isPlaying.value }
            .onFailure { error ->
                refreshError.value = error.message ?: "Playback control failed"
            }
    }

    fun skipToNext() {
        if (navigateLibrary(forward = true)) return
        libraryNavigationGeneration++
        if (remoteStateMatchesCurrentSong(remoteStreamState.value)) return
        runCatching(playbackController::skipToNext).onFailure { error ->
            refreshError.value = error.message ?: "Next track failed"
        }
    }

    fun skipToPrevious() {
        if (navigateLibrary(forward = false)) return
        libraryNavigationGeneration++
        if (remoteStateMatchesCurrentSong(remoteStreamState.value)) return
        runCatching(playbackController::skipToPrevious).onFailure { error ->
            refreshError.value = error.message ?: "Previous track failed"
        }
    }

    /** Browse transport follows the full storage-backed result, not the loaded Paging window. */
    private fun navigateLibrary(forward: Boolean): Boolean {
        val screen = selectedScreen.value
        if (screen != HomeScreenDestination.Home && screen != HomeScreenDestination.Favourites) return false
        if (remoteStateMatchesCurrentSong(remoteStreamState.value)) return true
        val query = currentLibraryQuery()
        // A facet overview shows artists/albums/etc., not a navigable list of songs.
        if (query.filter.supportsFacets() && query.browseValue == null) return true
        val generation = libraryNavigationGeneration
        viewModelScope.launch(operationErrors) {
            // Rapid Next/Previous presses advance in order, while a changed view or explicit
            // playback intent invalidates outstanding lookups before they can start audio.
            libraryNavigationMutex.withLock {
                if (generation != libraryNavigationGeneration) return@withLock
                val anchorId = nowPlayingSongId.value
                val result = operationResult {
                    withContext(ioDispatcher) {
                        musicRepository.adjacentLibrarySong(query, anchorId, forward)
                    }
                }
                if (generation != libraryNavigationGeneration || selectedScreen.value != screen ||
                    currentLibraryQuery() != query || nowPlayingSongId.value != anchorId ||
                    remoteStateMatchesCurrentSong(remoteStreamState.value)) return@withLock
                result.onSuccess { song -> song?.let { selectLibrarySong(it, startPlayback = false) } }
                    .onFailure { error ->
                        refreshError.value = error.message ?: if (forward) "Next track failed" else "Previous track failed"
                    }
            }
        }
        return true
    }

    fun updatePlaybackProgress(progress: Float) {
        libraryNavigationGeneration++
        if (remoteStateMatchesCurrentSong(remoteStreamState.value)) return
        val coercedProgress = progress.coerceIn(0f, 1f)
        operationResult { playbackController.seekTo(coercedProgress) }
            .onSuccess { playbackProgress.value = coercedProgress }
            .onFailure { error -> refreshError.value = error.message ?: "Seek failed" }
    }

    fun setVisualizerEnabled(enabled: Boolean) {
        operationResult { playbackController.setVisualizerEnabled(enabled) }.onFailure { error ->
            refreshError.value = error.message ?: "Visualizer update failed"
        }
    }

    fun setVisualizerPreferred(preferred: Boolean) {
        artworkPreferences?.setVisualizerPreferred(preferred)
        isVisualizerPreferred.value = preferred
    }

    fun toggleShuffle() {
        if (remoteStateMatchesCurrentSong(remoteStreamState.value)) return
        operationResult { playbackController.setShuffleEnabled(!isShuffleEnabled.value) }.onFailure { error
            ->
            refreshError.value = error.message ?: "Shuffle update failed"
        }
    }

    fun cycleRepeatMode() {
        if (remoteStateMatchesCurrentSong(remoteStreamState.value)) return
        val nextMode =
            when (repeatMode.value) {
                RepeatMode.Off -> RepeatMode.All
                RepeatMode.All -> RepeatMode.One
                RepeatMode.One -> RepeatMode.Off
            }
        operationResult { playbackController.setRepeatMode(nextMode) }.onFailure { error ->
            refreshError.value = error.message ?: "Repeat update failed"
        }
    }

    fun selectThemeMode(mode: AppThemeMode) {
        themePreferences?.setMode(mode)
        themeMode.value = mode
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        themePreferences?.setDynamicColorEnabled(enabled)
        dynamicColorEnabled.value = enabled
    }

    fun setExternalArtworkDownloadEnabled(enabled: Boolean) {
        artworkPreferences?.setExternalArtworkDownloadEnabled(enabled)
        isExternalArtworkDownloadEnabled.value = enabled
    }

    fun clearArtworkCache() {
        viewModelScope.launch(operationErrors) {
            operationResult {
                withContext(ioDispatcher) {
                    artworkCache?.clear()
                    artworkCache?.sizeBytes() ?: 0L
                }
            }
                .onSuccess { cacheSizeBytes ->
                    artworkBySongId.value = emptyMap()
                    artworkCoordinator.reset()
                    artworkCacheSizeBytes.value = cacheSizeBytes
                }
                .onFailure { error ->
                    refreshError.value = error.message ?: "Artwork cache clear failed"
                }
        }
    }

    fun requestArtwork(songs: List<Song>) = artworkCoordinator.request(songs)

    fun requestPlaylistArtwork(uris: List<String>) {
        viewModelScope.launch(operationErrors) {
            val songs = musicRepository.songsByUris(uris.take(64))
            playlistSongs.value = songs
            artworkCoordinator.request(songs)
        }
    }

    fun importPlaylist(name: String, content: String) {
        viewModelScope.launch(operationErrors) {
            val playlist = withContext(computationDispatcher) { playlistCodec.parse(name, content) }
            savePlaylist(playlist)
        }
    }

    override fun onCleared() {
        playbackController.setVisualizerEnabled(false)
        remoteStreamController?.close()
        playbackController.close()
        previewController.close()
        super.onCleared()
    }

    private fun remoteStateMatchesCurrentSong(state: RemoteStreamState): Boolean {
        return remoteHandoffCoordinator.ownsPlayback(state, playbackSongsById.value[nowPlayingSongId.value])
    }

    fun deletePlaylist(playlist: M3uPlaylist) {
        if (playlist.name == M3uPlaylist.QUEUE_NAME) return
        importedPlaylists.value = importedPlaylists.value.filterNot { it.name == playlist.name }
        if (!playlistsLoaded) changedPlaylistNames += playlist.name
        playlistWriter.delete(playlist.name)
    }

    fun createPlaylist(name: String) {
        val normalizedName = name.trim()
        if (normalizedName.isEmpty()) return

        val playlist = M3uPlaylist(name = normalizedName, entries = emptyList())
        savePlaylist(playlist)
    }

    fun renamePlaylist(playlist: M3uPlaylist, newName: String) {
        if (playlist.name == M3uPlaylist.QUEUE_NAME) return
        val normalizedName = newName.trim()
        if (normalizedName.isEmpty() || normalizedName == playlist.name) return

        val renamedPlaylist = playlist.copy(name = normalizedName)
        importedPlaylists.value =
            (importedPlaylists.value.filterNot {
                it.name == playlist.name || it.name == normalizedName
            } + renamedPlaylist)
                .withQueueFirst()
        if (!playlistsLoaded) changedPlaylistNames += setOf(playlist.name, normalizedName)
        playlistWriter.rename(playlist.name, renamedPlaylist)
    }

    fun duplicatePlaylist(playlist: M3uPlaylist, name: String) {
        if (playlist.name == M3uPlaylist.QUEUE_NAME) return
        val normalizedName = name.trim()
        if (normalizedName.isEmpty()) return

        val duplicate = playlist.copy(name = normalizedName)
        savePlaylist(duplicate)
    }

    fun removePlaylistEntry(playlist: M3uPlaylist, entryIndex: Int) {
        updatePlaylistEntries(playlist, entryIndex) { entries ->
            entries.filterIndexed { index, _ -> index != entryIndex }
        }
    }

    fun clearPlaylist(playlist: M3uPlaylist) {
        updatePlaylistEntries(playlist, 0) { emptyList() }
    }

    fun addStreamToPlaylist(playlist: M3uPlaylist, streamUrl: String) {
        if (playlist.name == M3uPlaylist.QUEUE_NAME) return
        viewModelScope.launch(operationErrors) {
            operationResult { importStreamSource(streamUrl) }
                .onSuccess { stations ->
                    val currentPlaylist =
                        importedPlaylists.value.firstOrNull { it.name == playlist.name } ?: return@onSuccess
                    val newEntries =
                        stations.map(Song::toM3uEntry).filter { station ->
                            currentPlaylist.entries.none { it.uri == station.uri }
                        }
                    savePlaylist(currentPlaylist.copy(entries = currentPlaylist.entries + newEntries))
                }
                .onFailure { error ->
                    refreshError.value = error.message ?: "Stream import failed"
                }
        }
    }

    fun playRadioStation(station: RadioStation) {
        viewModelScope.launch(operationErrors) {
            operationResult { saveRadioStation(station) }
                .onSuccess { song ->
                    val existingQueue =
                        importedPlaylists.value.firstOrNull {
                            it.name == M3uPlaylist.QUEUE_NAME
                        } ?: M3uPlaylist(name = M3uPlaylist.QUEUE_NAME, entries = emptyList())
                    val updatedQueue =
                        if (existingQueue.entries.any { it.uri == song.uri }) existingQueue
                        else existingQueue.copy(entries = existingQueue.entries + song.toM3uEntry())
                    savePlaylist(
                        updatedQueue
                    )
                    val songsByUri =
                        musicRepository.songsByUris(updatedQueue.entries.map(M3uPlaylistEntry::uri)).associateBy(Song::uri) +
                                (song.uri to song)
                    val queueSongs = updatedQueue.entries.mapNotNull { entry -> songsByUri[entry.uri] }
                    playSongs(queue = queueSongs, startSong = song)
                }
                .onFailure { error ->
                    refreshError.value = error.message ?: "Unable to save radio station"
                }
        }
    }

    fun previewRadioStation(station: RadioStation) {
        libraryNavigationGeneration++
        queueMutationGeneration++
        previewController.play(station)
    }

    fun stopRadioPreview() {
        previewController.stop()
    }

    fun onHostStopped(isChangingConfigurations: Boolean) {
        if (!isChangingConfigurations) stopRadioPreview()
    }

    fun addRadioStationToPlaylist(station: RadioStation, playlistName: String) {
        viewModelScope.launch(operationErrors) {
            operationResult { saveRadioStation(station) }
                .onSuccess { song -> addSongToPlaylistInternal(song, playlistName) }
                .onFailure { error ->
                    refreshError.value = error.message ?: "Unable to save radio station"
                }
        }
        previewController.stop()
    }

    fun movePlaylistEntry(playlist: M3uPlaylist, entryIndex: Int, offset: Int) {
        updatePlaylistEntries(playlist, entryIndex) { entries ->
            val targetIndex = entryIndex + offset
            if (targetIndex !in entries.indices) return@updatePlaylistEntries entries

            entries.toMutableList().also { mutableEntries ->
                val entry = mutableEntries.removeAt(entryIndex)
                mutableEntries.add(targetIndex, entry)
            }
        }
    }

    fun addNowPlayingToPlaylist(name: String) {
        val song = uiState.value.nowPlayingSong ?: return
        addSongToPlaylist(song, name)
    }

    fun addNowPlayingToQueue() {
        uiState.value.nowPlayingSong?.let(::addSongToQueue)
    }

    fun addSongToPlaylist(song: Song, name: String) {
        addSongToPlaylistInternal(song, name)
    }

    fun addSongToQueue(song: Song) {
        queueMutationGeneration++
        viewModelScope.launch(operationErrors) {
            val queue =
                importedPlaylists.value.firstOrNull { it.name == M3uPlaylist.QUEUE_NAME }
                    ?: M3uPlaylist(name = M3uPlaylist.QUEUE_NAME, entries = emptyList())
            if (queue.entries.any { it.uri == song.uri }) return@launch
            val updatedQueue = queue.copy(entries = queue.entries + song.toM3uEntry())
            savePlaylist(updatedQueue)
            playbackSongsById.value = playbackSongsById.value + (song.id to song)
            playbackQueueSongIds.value = playbackQueueSongIds.value + song.id
            playbackController.enqueue(song)
        }
    }

    fun enqueuePlaylist(playlist: M3uPlaylist) {
        queueMutationGeneration++
        viewModelScope.launch(operationErrors) {
            val queue =
                importedPlaylists.value.firstOrNull { it.name == M3uPlaylist.QUEUE_NAME } ?: return@launch
            val allUris = (queue.entries + playlist.entries).map(M3uPlaylistEntry::uri)
            val songsByUri = musicRepository.songsByUris(allUris).associateBy(Song::uri)
            val songsToEnqueue =
                resolvePlaylistEntriesToEnqueue(queue.entries, playlist.entries, songsByUri)
            val updatedQueue = queue.copy(entries = queue.entries + songsToEnqueue.map(Song::toM3uEntry))
            if (songsToEnqueue.isNotEmpty()) savePlaylist(updatedQueue)
            val queueSongs = updatedQueue.entries.mapNotNull { entry -> songsByUri[entry.uri] }
            if (queueSongs.isEmpty()) {
                refreshError.value = "No playable songs found in ${playlist.name}"
                return@launch
            }
            playbackSongsById.value = queueSongs.associateBy(Song::id)
            playbackQueueSongIds.value = queueSongs.map(Song::id)
            playbackController.synchronizeQueue(queueSongs, nowPlayingSongId.value)
        }
    }

    fun clearQueue() {
        libraryNavigationGeneration++
        queueMutationGeneration++
        pendingPlaybackSongId = null
        playbackPreferences?.setLastPlayedSongUri(null)
        savePlaylist(M3uPlaylist(name = M3uPlaylist.QUEUE_NAME, entries = emptyList()))
        operationResult { playbackController.clearQueue() }.onFailure { error ->
            refreshError.value = error.message ?: "Queue clear failed"
        }
    }

    private fun ensureQueuePlaylist() {
        if (importedPlaylists.value.none { it.name == M3uPlaylist.QUEUE_NAME }) {
            savePlaylist(M3uPlaylist(name = M3uPlaylist.QUEUE_NAME, entries = emptyList()))
        }
    }

    private suspend fun restorePersistedQueue(playlists: List<M3uPlaylist>, restorationGeneration: Long) {
        val queue = playlists.firstOrNull { it.name == M3uPlaylist.QUEUE_NAME } ?: return
        val songsByUri = musicRepository.songsByUris(queue.entries.map(M3uPlaylistEntry::uri)).associateBy(Song::uri)
        val restoration =
            resolvePersistedQueue(
                queueEntries = queue.entries,
                songsByUri = songsByUri,
                lastPlayedSongUri = playbackPreferences?.lastPlayedSongUri()
            ) ?: return

        withContext(Dispatchers.Main) {
            if (queueMutationGeneration != restorationGeneration || hasObservedActiveQueue) return@withContext
            nowPlayingSongId.value = restoration.startSong.id
            playbackQueueSongIds.value = restoration.songs.map(Song::id)
            playbackSongsById.value = restoration.songs.associateBy(Song::id)
            isPlaying.value = false
            selectedScreen.value = HomeScreenDestination.NowPlaying
            playbackController.restoreQueue(restoration.songs, restoration.startSong.id)
        }
    }

    private suspend fun synchronizeActiveQueue(
        queue: M3uPlaylist,
        additionalSongs: List<Song> = emptyList()
    ) {
        val songsByUri =
            musicRepository.songsByUris(queue.entries.map(M3uPlaylistEntry::uri)).associateBy(Song::uri) +
                    additionalSongs.associateBy(Song::uri)
        val queueSongs = queue.entries.mapNotNull { entry -> songsByUri[entry.uri] }
        playbackSongsById.value = queueSongs.associateBy(Song::id)
        playbackQueueSongIds.value = queueSongs.map(Song::id)
        playbackController.synchronizeQueue(queueSongs, nowPlayingSongId.value)
    }

    private fun addSongToPlaylistInternal(song: Song, name: String): Boolean {
        val playlist = importedPlaylists.value.firstOrNull { it.name == name } ?: return false
        val entry = song.toM3uEntry()
        if (playlist.entries.any { it.uri == entry.uri }) return false
        val updatedPlaylist = playlist.copy(entries = playlist.entries + entry)
        savePlaylist(updatedPlaylist)
        return true
    }

    private fun updatePlaylistEntries(
        playlist: M3uPlaylist,
        entryIndex: Int,
        transform:
            (List<com.localmusic.player.playlist.M3uPlaylistEntry>) -> List<
                com.localmusic.player.playlist.M3uPlaylistEntry>
    ) {
        if (playlist.name == M3uPlaylist.QUEUE_NAME || entryIndex !in playlist.entries.indices)
            return
        val currentPlaylist =
            importedPlaylists.value.firstOrNull { it.name == playlist.name } ?: return
        savePlaylist(currentPlaylist.copy(entries = transform(currentPlaylist.entries)))
    }

    private fun savePlaylist(playlist: M3uPlaylist) {
        importedPlaylists.value =
            (importedPlaylists.value.filterNot { it.name == playlist.name } + playlist)
                .withQueueFirst()
        if (!playlistsLoaded) changedPlaylistNames += playlist.name
        playlistWriter.save(playlist)
    }

    fun reportOperationError(error: Throwable) {
        if (error is CancellationException) throw error
        refreshError.value = error.message ?: "The operation could not be completed. Try again."
    }

    suspend fun writeLibraryPlaylist(output: Appendable) = withContext(ioDispatcher) {
        exportMusicLibrary(output)
    }

    private fun updateRemoteStreamMetadata(playback: com.localmusic.player.domain.repository.PlaybackSnapshot) {
        val songId = playback.songId ?: return
        val activeSong = playbackSongsById.value[songId] ?: return
        if (activeSong.source != com.localmusic.player.domain.model.SongSource.STREAM) return

        val updatedTitle = playback.title?.trim().takeUnless { it.isNullOrEmpty() } ?: activeSong.title
        val updatedArtist = playback.artist?.trim().takeUnless { it.isNullOrEmpty() } ?: activeSong.artist
        if (updatedTitle == activeSong.title && updatedArtist == activeSong.artist) return

        playbackSongsById.value =
            playbackSongsById.value +
                    (songId to activeSong.copy(title = updatedTitle, artist = updatedArtist))
        viewModelScope.launch(operationErrors) {
            musicRepository.updateStreamMetadata(songId, updatedTitle, updatedArtist)
        }
    }

    fun updateCarMode(enabled: Boolean) {
        isCarAudioDetected.value = enabled
    }

    fun updateConnectedCarAudioDevices(devices: List<CarAudioDevice>) {
        connectedCarAudioDevices.value = devices
        refreshCarAudioDetection()
    }

    fun setCarDeviceMarked(deviceId: String, marked: Boolean) {
        carModePreferences?.setCarDeviceMarked(deviceId, marked)
        markedCarDeviceIds.value = carModePreferences?.markedCarDeviceIds().orEmpty()
        refreshCarAudioDetection()
    }

    private fun refreshCarAudioDetection() {
        isCarAudioDetected.value =
            connectedCarAudioDevices.value.any { device ->
                device.isLikelyCarDevice || device.id in markedCarDeviceIds.value
            }
    }

    fun setCarModeManuallyEnabled(enabled: Boolean) {
        carModePreferences?.setManuallyEnabled(enabled)
        isCarModeManuallyEnabled.value = enabled
    }

    fun setKeepDisplayOnEnabled(enabled: Boolean) {
        carModePreferences?.setKeepDisplayOnEnabled(enabled)
        isKeepDisplayOnEnabled.value = enabled
    }

    private fun LibraryFilter.supportsFacets(): Boolean =
        this == LibraryFilter.Artists ||
                this == LibraryFilter.Albums ||
                this == LibraryFilter.Genres ||
                this == LibraryFilter.Folders
}
