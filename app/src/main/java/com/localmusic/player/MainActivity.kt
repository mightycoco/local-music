package com.localmusic.player

import android.os.Bundle
import android.os.StrictMode
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.localmusic.player.ui.home.HomeRoute
import com.localmusic.player.ui.home.HomeViewModel
import com.localmusic.player.ui.theme.LocalMusicTheme

/** Main Android entry point for the local music player. */
@UnstableApi
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder()
                .detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder()
                .detectActivityLeaks().detectLeakedClosableObjects().penaltyLog().build())
        }
        super.onCreate(savedInstanceState)

        val factory = AppGraph.homeFactory(applicationContext)

        setContent {
            val viewModel: HomeViewModel = viewModel(factory = factory)
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val isMiniPlayerVisible =
                uiState.nowPlayingSong != null &&
                        uiState.selectedScreen !=
                        com.localmusic.player.ui.home.HomeScreenDestination.NowPlaying
            DisposableEffect(isMiniPlayerVisible) {
                val insetsController = WindowInsetsControllerCompat(window, window.decorView)
                if (isMiniPlayerVisible) {
                    insetsController.hide(WindowInsetsCompat.Type.statusBars())
                } else {
                    insetsController.show(WindowInsetsCompat.Type.statusBars())
                }
                onDispose {
                    if (isMiniPlayerVisible) {
                        insetsController.show(WindowInsetsCompat.Type.statusBars())
                    }
                }
            }
            LocalMusicTheme(themeMode = uiState.themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) { HomeRoute(viewModel = viewModel, uiState = uiState) }
            }
        }
    }
}
