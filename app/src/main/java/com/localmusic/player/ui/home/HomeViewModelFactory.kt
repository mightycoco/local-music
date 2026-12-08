package com.localmusic.player.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.localmusic.player.domain.repository.RemoteStreamController

/** Creates feature resources once for the retained ViewModel, including async Cast ownership. */
class HomeViewModelFactory(
    private val library: LibraryDependencies,
    private val radio: RadioDependencies,
    private val playback: PlaybackDependencies,
    private val artwork: ArtworkDependencies = ArtworkDependencies(),
    private val settings: SettingsDependencies = SettingsDependencies(),
    private val createRemoteStreamController: () -> RemoteStreamController? = { null }
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(HomeViewModel::class.java))
        return HomeViewModel(
            library = library,
            radio = radio,
            playback = playback.copy(
                remoteStreamController = playback.remoteStreamController ?: createRemoteStreamController()
            ),
            artwork = artwork,
            settings = settings
        ) as T
    }
}
