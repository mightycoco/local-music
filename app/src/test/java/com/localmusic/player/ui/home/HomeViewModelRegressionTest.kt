package com.localmusic.player.ui.home

import androidx.lifecycle.ViewModelStore
import androidx.paging.PagingData
import com.localmusic.player.domain.model.*
import com.localmusic.player.domain.repository.*
import com.localmusic.player.domain.usecase.*
import com.localmusic.player.playback.CrossfadeSettings
import com.localmusic.player.playback.PlaybackPreferences
import com.localmusic.player.playlist.*
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelRegressionTest {
    private val dispatcher = StandardTestDispatcher()
    private val stores = mutableListOf<ViewModelStore>()

    @Before fun mainDispatcher() = Dispatchers.setMain(dispatcher)
    @After fun cleanup() { stores.forEach(ViewModelStore::clear); Dispatchers.resetMain() }

    @Test fun browsingDoesNotChangeTheDefaultsShownInSettings() = runTest(dispatcher) {
        val model = fixture().model
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        model.setDefaultFilter(LibraryFilter.Albums)
        model.setDefaultSortOrder(SortOrder.Artist)
        model.selectFilter(LibraryFilter.AllSongs)
        model.selectSortOrder(SortOrder.NewestAdded)
        model.selectScreen(HomeScreenDestination.Settings)
        advanceUntilIdle()
        val state = model.uiState.value
        assertEquals(LibraryFilter.Albums, state.defaultFilter)
        assertEquals(SortOrder.Artist, state.defaultSortOrder)
        assertEquals(LibraryFilter.AllSongs, state.selectedFilter)
        assertEquals(SortOrder.NewestAdded, state.sortOrder)
    }

    @Test fun startupReadFailureIsRecoverableUiState() = runTest(dispatcher) {
        val fixture = fixture(store = FakePlaylistStore().apply { loadFailure = IOException("Storage unavailable") })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        assertEquals("Storage unavailable", fixture.model.uiState.value.refreshError)
        fixture.model.createPlaylist("New playlist")
        advanceUntilIdle()
        assertTrue(fixture.model.uiState.value.importedPlaylists.any { it.name == "New playlist" })
        assertTrue(fixture.playlists.values.containsKey("New playlist"))
    }

    @Test fun failedQueueRestorationDoesNotCrashViewModel() = runTest(dispatcher) {
        val fixture = fixture(store = FakePlaylistStore(listOf(queue())), playback = FakePlayback().apply {
            restorationFailure = IOException("Player unavailable")
        })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        assertEquals("Player unavailable", fixture.model.uiState.value.refreshError)
        fixture.model.selectScreen(HomeScreenDestination.Settings)
        advanceUntilIdle()
        assertEquals(HomeScreenDestination.Settings, fixture.model.uiState.value.selectedScreen)
    }

    @Test fun addStationStopsPreviewAndOwnerDisposalClosesItExactlyOnce() = runTest(dispatcher) {
        val fixture = fixture(store = FakePlaylistStore(listOf(M3uPlaylist("Radio", emptyList()))))
        advanceUntilIdle()
        val station = RadioStation("station", "Radio", "https://example.com/live.mp3", null)
        fixture.model.previewRadioStation(station)
        fixture.model.addRadioStationToPlaylist(station, "Radio")
        advanceUntilIdle()
        assertEquals(1, fixture.preview.stops)
        assertEquals(0, fixture.preview.closes)
        fixture.model.previewRadioStation(station.copy(id = "another"))
        assertEquals(2, fixture.preview.plays)
        fixture.owner.clear()
        assertEquals(1, fixture.preview.closes)
        assertEquals(1, fixture.playback.closes)
    }

    @Test fun previewStopsOnRadioBrowserExitAndBackgroundButSurvivesRotation() = runTest(dispatcher) {
        val fixture = fixture()
        val station = RadioStation("station", "Radio", "https://example.com/live.mp3", null)
        fixture.model.openRadioBrowser()
        fixture.model.previewRadioStation(station)
        fixture.model.onHostStopped(isChangingConfigurations = true)
        assertEquals(station, fixture.preview.previewStation.value)
        assertEquals(0, fixture.preview.stops)
        fixture.model.selectScreen(HomeScreenDestination.RadioBrowser)
        assertEquals(0, fixture.preview.stops)
        fixture.model.selectScreen(HomeScreenDestination.Playlists)
        assertNull(fixture.preview.previewStation.value)
        assertEquals(1, fixture.preview.stops)
        fixture.model.openRadioBrowser()
        fixture.model.previewRadioStation(station)
        fixture.model.onHostStopped(isChangingConfigurations = false)
        assertNull(fixture.preview.previewStation.value)
        assertEquals(2, fixture.preview.stops)
    }

    @Test fun crossfadeSettingsPersistAndObserveExternalChanges() = runTest(dispatcher) {
        val storage = FakeSharedPreferences()
        val preferences = PlaybackPreferences(storage)
        val fixture = fixture(preferences = preferences)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        assertFalse(fixture.model.uiState.value.isCrossfadeEnabled)
        assertEquals(5, fixture.model.uiState.value.crossfadeDurationSeconds)
        fixture.model.setCrossfadeEnabled(true)
        fixture.model.setCrossfadeDurationSeconds(100)
        advanceUntilIdle()
        assertEquals(CrossfadeSettings(true, 30), preferences.crossfadeSettings())
        assertEquals(30, fixture.model.uiState.value.crossfadeDurationSeconds)
        fixture.model.setCrossfadeEnabled(false)
        advanceUntilIdle()
        assertEquals(CrossfadeSettings(false, 30), preferences.crossfadeSettings())
        PlaybackPreferences(storage).setCrossfadeSettings(CrossfadeSettings(true, 1))
        advanceUntilIdle()
        assertTrue(fixture.model.uiState.value.isCrossfadeEnabled)
        assertEquals(1, fixture.model.uiState.value.crossfadeDurationSeconds)
        fixture.owner.clear()
        runCurrent()
        assertEquals(0, storage.listenerCount)
    }

    @Test fun changesMadeWhileInitialReadWaitsSurviveLoading() = runTest(dispatcher) {
        val old = M3uPlaylist("Old", emptyList())
        val stored = FakePlaylistStore(listOf(old)).apply { loadGate = CompletableDeferred() }
        val fixture = fixture(store = stored)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        runCurrent()
        fixture.model.createPlaylist("New")
        fixture.model.deletePlaylist(old)
        runCurrent()
        stored.loadGate!!.complete(Unit)
        advanceUntilIdle()
        val names = fixture.model.uiState.value.importedPlaylists.map { it.name }
        assertTrue("New" in names)
        assertFalse("Old" in names)
        assertTrue(stored.values.containsKey("New"))
        assertFalse(stored.values.containsKey("Old"))
    }

    @Test fun progressAndVisualizerTicksDoNotRebuildStructuralUiState() = runTest(dispatcher) {
        val fixture = fixture()
        val structural = mutableListOf<HomeUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect(structural::add) }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.playbackPosition.collect {} }
        advanceUntilIdle()
        val baseline = structural.size
        repeat(10) { tick ->
            fixture.playback.snapshots.value = PlaybackSnapshot(positionMillis = (tick + 1) * 100L,
                durationMillis = 10_000, visualizerLevels = listOf(tick / 10f))
            advanceUntilIdle()
        }
        assertEquals(baseline, structural.size)
        assertEquals(0.1f, fixture.model.playbackPosition.value.progress)
    }

    @Test fun activeServiceQueueHydratesOffscreenSongsWithoutRestoration() = runTest(dispatcher) {
        val offscreen = song().copy(id = "offscreen", title = "Already playing", uri = "content://music/offscreen")
        val playback = FakePlayback().apply {
            snapshots.value = PlaybackSnapshot(songId = offscreen.id, queueSongIds = listOf(offscreen.id), isPlaying = true)
        }
        val fixture = fixture(store = FakePlaylistStore(listOf(queue())), playback = playback,
            repository = FakeRepository(listOf(offscreen)))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(offscreen, fixture.model.uiState.value.nowPlayingSong)
        assertEquals(listOf(offscreen), fixture.model.uiState.value.playbackQueue)
        assertTrue(fixture.model.uiState.value.isPlaying)
        assertEquals(0, playback.restorations)
    }

    @Test fun settingsNavigationRetainsLoadedPagingSnapshot() = runTest(dispatcher) {
        val fixture = fixture()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        val loaded = listOf(song())
        fixture.model.updateLoadedLibrarySongs(loaded)
        advanceUntilIdle()
        fixture.model.selectScreen(HomeScreenDestination.Settings)
        advanceUntilIdle()
        fixture.model.selectScreen(HomeScreenDestination.Home)
        advanceUntilIdle()
        assertEquals(loaded, fixture.model.uiState.value.songs)
    }

    @Test fun automaticRefreshRunsOnceAndManualRefreshForcesRescan() = runTest(dispatcher) {
        val repository = FakeRepository()
        val fixture = fixture(repository = repository)
        fixture.model.refreshLibraryOnce()
        advanceUntilIdle()
        fixture.model.refreshLibraryOnce()
        advanceUntilIdle()
        fixture.model.refreshLibrary()
        advanceUntilIdle()

        assertEquals(listOf(false, true), repository.refreshes)
    }

    @Test fun switchingFromArtistDetailsToAllSongsClearsTheFacetQuery() = runTest(dispatcher) {
        val repository = FakeRepository()
        val artists = listOf(LibraryFacet("Selected artist", 3), LibraryFacet("Other artist", 1))
        repository.facets.value = artists
        val fixture = fixture(repository = repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.libraryPagingData.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        fixture.model.selectFilter(LibraryFilter.Artists)
        advanceUntilIdle()
        fixture.model.selectBrowseValue("Selected artist")
        advanceUntilIdle()
        assertEquals("Selected artist", repository.pageQueries.last().browseValue)
        // The list remains visible beside the detail pane on expanded windows.
        assertEquals(artists, fixture.model.uiState.value.libraryFacets)
        assertNull(repository.facetQueries.single().browseValue)

        repository.pageQueries.clear()
        fixture.model.selectFilter(LibraryFilter.AllSongs)
        advanceUntilIdle()

        assertTrue(repository.pageQueries.isNotEmpty())
        assertTrue(repository.pageQueries.all { it.filter == LibraryFilter.AllSongs && it.browseValue == null })
        assertEquals(LibraryFilter.AllSongs, fixture.model.uiState.value.selectedFilter)
        assertNull(fixture.model.uiState.value.selectedBrowseValue)
        assertTrue(fixture.model.uiState.value.libraryFacets.isEmpty())
    }

    @Test fun lateFacetClickCannotRestoreAnArtistSelectionOnAllSongs() = runTest(dispatcher) {
        val repository = FakeRepository()
        val fixture = fixture(repository = repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.libraryPagingData.collect {} }
        fixture.model.selectFilter(LibraryFilter.Artists)
        fixture.model.selectBrowseValue("Previous artist")
        advanceUntilIdle()
        fixture.model.selectFilter(LibraryFilter.AllSongs)
        advanceUntilIdle()

        // A callback from the previous facet composition must not create an
        // AllSongs request containing a browse value, even after the switch.
        fixture.model.selectBrowseValue("Previous artist")
        advanceUntilIdle()
        assertEquals(LibraryFilter.AllSongs, repository.pageQueries.last().filter)
        assertNull(repository.pageQueries.last().browseValue)
    }

    @Test fun selectingHomeSongKeepsTheViewAndPreservesTheActiveQueue() = runTest(dispatcher) {
        val songs = listOf(namedSong("existing"), namedSong("selected"))
        val playback = FakePlayback().apply {
            snapshots.value = PlaybackSnapshot(songId = songs[0].id, queueSongIds = listOf(songs[0].id), isPlaying = true)
        }
        val fixture = fixture(playback = playback, repository = FakeRepository(songs))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()

        fixture.model.playSong(songs[1])
        advanceUntilIdle()

        assertEquals(HomeScreenDestination.Home, fixture.model.uiState.value.selectedScreen)
        assertEquals(songs[1].id, fixture.model.uiState.value.nowPlayingSong?.id)
        assertEquals(songs.map(Song::id), fixture.model.uiState.value.playbackQueue.map(Song::id))
        assertEquals(listOf(songs[1] to true), playback.selections)
    }

    @Test fun homeTransportUsesTheCurrentQueryBeyondTheLoadedPage() = runTest(dispatcher) {
        val songs = (1..3).map { namedSong("song-$it") }
        val repository = FakeRepository(songs)
        val fixture = fixture(repository = repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        fixture.model.updateLoadedLibrarySongs(listOf(songs.first()))
        fixture.model.selectFilter(LibraryFilter.Artists)
        fixture.model.selectBrowseValue("Selected artist")
        fixture.model.selectSortOrder(SortOrder.Name)
        fixture.model.updateSearchQuery("mix")
        fixture.model.playSong(songs[1])
        advanceUntilIdle()

        fixture.model.skipToNext()
        advanceUntilIdle()
        assertEquals(songs[2].id, fixture.model.uiState.value.nowPlayingSong?.id)
        fixture.model.skipToPrevious()
        advanceUntilIdle()

        val query = LibraryQuery(LibraryFilter.Artists, "Selected artist", SortOrder.Name, "mix")
        assertEquals(listOf(Triple(query, songs[1].id, true), Triple(query, songs[2].id, false)), repository.adjacentRequests)
        assertEquals(songs[1].id, fixture.model.uiState.value.nowPlayingSong?.id)
        assertEquals(HomeScreenDestination.Home, fixture.model.uiState.value.selectedScreen)
        assertEquals(0, fixture.playback.nextSkips + fixture.playback.previousSkips)
        assertEquals(listOf(true, false, false), fixture.playback.selections.map { it.second })
    }

    @Test fun rapidHomeNavigationAdvancesInOrderAndStopsAtTheListBoundary() = runTest(dispatcher) {
        val songs = (1..3).map { namedSong("song-$it") }
        val repository = FakeRepository(songs)
        val fixture = fixture(repository = repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        fixture.model.playSong(songs.first())
        fixture.model.skipToNext()
        fixture.model.skipToNext()
        fixture.model.skipToNext()
        advanceUntilIdle()

        assertEquals(songs.map(Song::id), fixture.playback.selections.map { it.first.id })
        assertEquals(songs.map(Song::id), repository.adjacentRequests.map { it.second })
        assertEquals(songs.last().id, fixture.model.uiState.value.nowPlayingSong?.id)
    }

    @Test fun nowPlayingTransportUsesTheActiveQueueInsteadOfTheLibraryQuery() = runTest(dispatcher) {
        val songs = (1..3).map { namedSong("song-$it") }
        val activeQueue = listOf(songs[2], songs[0], songs[1])
        val repository = FakeRepository(songs)
        val playback = FakePlayback().apply {
            snapshots.value = PlaybackSnapshot(songId = activeQueue.first().id,
                queueSongIds = activeQueue.map(Song::id), isPlaying = true)
        }
        val fixture = fixture(playback = playback, repository = repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        fixture.model.selectScreen(HomeScreenDestination.NowPlaying)
        fixture.model.skipToNext()
        advanceUntilIdle()
        assertEquals(activeQueue[1].id, fixture.model.uiState.value.nowPlayingSong?.id)
        fixture.model.skipToPrevious()
        advanceUntilIdle()
        assertEquals(activeQueue[0].id, fixture.model.uiState.value.nowPlayingSong?.id)
        assertEquals(1, playback.nextSkips)
        assertEquals(1, playback.previousSkips)
        assertTrue(repository.adjacentRequests.isEmpty())
    }

    @Test fun homeNavigationPreservesPausedPlayback() = runTest(dispatcher) {
        val songs = listOf(namedSong("first"), namedSong("next"))
        val playback = FakePlayback().apply {
            snapshots.value = PlaybackSnapshot(songId = songs.first().id, queueSongIds = listOf(songs.first().id))
        }
        val fixture = fixture(playback = playback, repository = FakeRepository(songs))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.model.uiState.collect {} }
        advanceUntilIdle()
        fixture.model.skipToNext()
        advanceUntilIdle()
        assertEquals(listOf(songs[1] to false), playback.selections)
        assertEquals(songs[1].id, fixture.model.uiState.value.nowPlayingSong?.id)
        assertFalse(fixture.model.uiState.value.isPlaying)
    }

    @Test fun viewChangeDiscardsAnOutstandingLibraryNavigation() = runTest(dispatcher) {
        val songs = listOf(namedSong("first"), namedSong("next"))
        val repository = FakeRepository(songs).apply { adjacentGate = CompletableDeferred() }
        val fixture = fixture(repository = repository)
        advanceUntilIdle()
        fixture.model.playSong(songs.first())
        fixture.model.skipToNext()
        runCurrent()
        assertEquals(1, repository.adjacentRequests.size)
        fixture.model.selectScreen(HomeScreenDestination.NowPlaying)
        // Returning before the lookup finishes must not revive the old view's operation.
        fixture.model.selectScreen(HomeScreenDestination.Home)
        repository.adjacentGate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(songs.first() to true), fixture.playback.selections)
    }

    @Test fun queryChangeDiscardsOutstandingAndQueuedLibraryNavigation() = runTest(dispatcher) {
        val songs = (1..3).map { namedSong("song-$it") }
        val repository = FakeRepository(songs).apply { adjacentGate = CompletableDeferred() }
        val fixture = fixture(repository = repository)
        advanceUntilIdle()
        fixture.model.playSong(songs.first())
        fixture.model.skipToNext()
        fixture.model.skipToNext()
        runCurrent()
        fixture.model.selectSortOrder(SortOrder.Artist)
        repository.adjacentGate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, repository.adjacentRequests.size)
        assertEquals(listOf(songs.first() to true), fixture.playback.selections)
    }

    @Test fun explicitSelectionWinsOverAnOlderLibraryLookup() = runTest(dispatcher) {
        val songs = (1..3).map { namedSong("song-$it") }
        val repository = FakeRepository(songs).apply { adjacentGate = CompletableDeferred() }
        val fixture = fixture(repository = repository)
        advanceUntilIdle()
        fixture.model.playSong(songs.first())
        fixture.model.skipToNext()
        runCurrent()
        fixture.model.playSong(songs.last())
        repository.adjacentGate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(songs.first() to true, songs.last() to true), fixture.playback.selections)
    }

    @Test fun facetOverviewDoesNotNavigateAnInvisibleSongList() = runTest(dispatcher) {
        val repository = FakeRepository(listOf(song()))
        val fixture = fixture(repository = repository)
        advanceUntilIdle()
        fixture.model.playSong(song())
        fixture.model.selectFilter(LibraryFilter.Artists)
        fixture.model.skipToNext()
        fixture.model.skipToPrevious()
        advanceUntilIdle()
        assertTrue(repository.adjacentRequests.isEmpty())
        assertEquals(0, fixture.playback.nextSkips + fixture.playback.previousSkips)
    }

    private fun fixture(store: FakePlaylistStore = FakePlaylistStore(), playback: FakePlayback = FakePlayback(),
        repository: FakeRepository = FakeRepository(), preferences: PlaybackPreferences? = null): Fixture {
        val preview = FakePreview()
        val model = HomeViewModel(
            library = LibraryDependencies(
                repository = repository,
                exportMusicLibrary = ExportMusicLibraryUseCase(repository)
            ),
            radio = RadioDependencies(
                importStreamSource = ImportStreamSourceUseCase(object : StreamSourceResolver {
                    override suspend fun resolve(sourceUrl: String) = emptyList<StreamStation>()
                }, repository),
                stationDirectory = object : RadioStationDirectory {
                    override suspend fun search(query: String) = emptyList<RadioStation>()
                },
                saveRadioStation = SaveRadioStationUseCase(repository),
                previewController = preview
            ),
            playback = PlaybackDependencies(controller = playback, playlistStore = store, playbackPreferences = preferences),
            ioDispatcher = dispatcher,
            computationDispatcher = dispatcher
        )
        val owner = ViewModelStore().also { it.put("home", model); stores += it }
        return Fixture(model, owner, store, playback, preview)
    }

    private data class Fixture(val model: HomeViewModel, val owner: ViewModelStore,
        val playlists: FakePlaylistStore, val playback: FakePlayback, val preview: FakePreview)

    private class FakePlaylistStore(initial: List<M3uPlaylist> = emptyList()) : PlaylistStore {
        val values = initial.associateByTo(linkedMapOf()) { it.name }
        var loadFailure: Exception? = null
        var loadGate: CompletableDeferred<Unit>? = null
        override suspend fun playlists(): List<M3uPlaylist> {
            val snapshot = values.values.toList()
            loadGate?.await()
            loadFailure?.let { throw it }
            return snapshot
        }
        override suspend fun save(playlist: M3uPlaylist) { values[playlist.name] = playlist }
        override suspend fun delete(name: String) { values.remove(name) }
    }

    private class FakePreview : RadioPreviewController {
        override val previewStation = MutableStateFlow<RadioStation?>(null)
        override val previewError = MutableStateFlow<String?>(null)
        var plays = 0; var stops = 0; var closes = 0
        override fun play(station: RadioStation) { check(closes == 0); plays++; previewStation.value = station }
        override fun stop() { stops++; previewStation.value = null }
        override fun close() { closes++; previewStation.value = null }
    }

    private class FakePlayback : PlaybackController {
        val snapshots = MutableStateFlow(PlaybackSnapshot())
        var restorationFailure: Exception? = null
        var closes = 0
        var restorations = 0
        var nextSkips = 0
        var previousSkips = 0
        val selections = mutableListOf<Pair<Song, Boolean>>()
        override fun observePlayback() = snapshots
        override fun play(songs: List<Song>, startSongId: String) = Unit
        override fun restoreQueue(songs: List<Song>, startSongId: String) { restorations++; restorationFailure?.let { throw it } }
        override fun synchronizeQueue(songs: List<Song>, currentSongId: String?) = Unit
        override fun enqueue(song: Song) = Unit
        override fun enqueueAndSelect(song: Song, startPlayback: Boolean) {
            selections += song to startPlayback
            snapshots.value = snapshots.value.copy(songId = song.id,
                queueSongIds = (snapshots.value.queueSongIds + song.id).distinct(),
                isPlaying = startPlayback || snapshots.value.isPlaying)
        }
        override fun clearQueue() = Unit
        override fun resume() = Unit
        override fun pause() = Unit
        override fun skipToNext() { nextSkips++; skip(1) }
        override fun skipToPrevious() { previousSkips++; skip(-1) }
        private fun skip(delta: Int) {
            val current = snapshots.value
            current.queueSongIds.getOrNull(current.queueSongIds.indexOf(current.songId) + delta)?.let { id ->
                snapshots.value = current.copy(songId = id)
            }
        }
        override fun seekTo(progress: Float) = Unit
        override fun setShuffleEnabled(enabled: Boolean) = Unit
        override fun setRepeatMode(mode: RepeatMode) = Unit
        override fun setVisualizerEnabled(enabled: Boolean) = Unit
        override fun close() { closes++ }
    }

    private class FakeRepository(private val catalog: List<Song> = emptyList()) : MusicRepository {
        val pageQueries = mutableListOf<LibraryQuery>()
        val facetQueries = mutableListOf<LibraryQuery>()
        val facets = MutableStateFlow<List<LibraryFacet>>(emptyList())
        val refreshes = mutableListOf<Boolean>()
        val adjacentRequests = mutableListOf<Triple<LibraryQuery, String?, Boolean>>()
        var adjacentGate: CompletableDeferred<Unit>? = null
        override fun pageLibrary(query: LibraryQuery): Flow<PagingData<Song>> {
            pageQueries += query
            return flowOf(PagingData.empty<Song>())
        }
        override fun observeLibraryFacets(query: LibraryQuery): Flow<List<LibraryFacet>> {
            facetQueries += query
            return facets
        }
        override suspend fun adjacentLibrarySong(query: LibraryQuery, currentSongId: String?, forward: Boolean): Song? {
            adjacentRequests += Triple(query, currentSongId, forward)
            adjacentGate?.await()
            val index = catalog.indexOfFirst { it.id == currentSongId }
            return if (index < 0) {
                if (forward) catalog.firstOrNull() else catalog.lastOrNull()
            } else catalog.getOrNull(index + if (forward) 1 else -1)
        }
        override suspend fun songsByUris(uris: List<String>) = uris.map { song().copy(uri = it) }
        override suspend fun songsByIds(ids: List<String>) = ids.map { id -> catalog.firstOrNull { it.id == id } ?: song().copy(id = id) }
        override suspend fun refreshLibrary(force: Boolean) { refreshes += force }
        override suspend fun forEachSongBatch(consume: suspend (List<Song>) -> Unit) = Unit
        override suspend fun recordPlayback(songId: String, playedAtEpochMillis: Long) = Unit
        override suspend fun addFolderSource(folderUri: String) = Unit
        override suspend fun removeFolderSource(folderUri: String) = Unit
        override suspend fun setFavourite(songId: String, isFavourite: Boolean) = Unit
        override suspend fun upsertStreamStations(stations: List<StreamStation>) = stations.map { song().copy(uri = it.uri) }
        override suspend fun updateStreamMetadata(songId: String, title: String, artist: String) = Unit
    }

    companion object {
        private fun namedSong(id: String) = song().copy(id = id, title = id, uri = "content://music/$id")
        private fun song() = Song("song", title = "Song", artist = "Artist", album = "Album",
            durationMillis = 1000, dateAddedEpochSeconds = 1, folderName = "Music", uri = "content://music/song")
        private fun queue() = M3uPlaylist(M3uPlaylist.QUEUE_NAME, listOf(song().toM3uEntry()))
    }
}
