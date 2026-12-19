package com.localmusic.player.ui.home

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.localmusic.player.bluetooth.CarAudioDevice
import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.SortOrder
import com.localmusic.player.ui.theme.LocalMusicTheme
import com.localmusic.player.ui.theme.Spacing

private val previewActions = SettingsFeatureActions(
    folders = FolderActions(add = {}, remove = {}),
    appearance = AppearanceActions(
        selectTheme = {},
        setDynamicColorEnabled = {},
        clearArtworkCache = {},
        setExternalArtworkDownloadEnabled = {},
        setVisualizerPreferred = {}
    ),
    diagnostics = DiagnosticsActions(
        isEnabled = { false },
        hasLog = { true },
        fileInfo = { "Saved log · 24 KB" },
        setEnabled = {},
        open = {},
        clear = { true }
    ),
    preferences = PreferenceActions(
        setCrossfadeEnabled = {},
        setCrossfadeDurationSeconds = {},
        setDefaultFilter = {},
        setDefaultSortOrder = {},
        setCarModeManuallyEnabled = {},
        setKeepDisplayOnEnabled = {},
        setCarDeviceMarked = { _, _ -> }
    )
)

@Preview(name = "Compact", widthDp = 320, heightDp = 720)
@Preview(name = "Dark", widthDp = 390, heightDp = 920, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Expanded", widthDp = 960, heightDp = 640)
@Preview(name = "Large text", widthDp = 360, heightDp = 820, fontScale = 2f)
@Composable
private fun SettingsPreview() {
    LocalMusicTheme {
        HomeScaffold(HomeScreenDestination.Settings, navigate = {}, miniPlayer = {}) {
            SettingsContent(
                HomeUiState(
                    selectedScreen = HomeScreenDestination.Settings,
                    isCrossfadeEnabled = true,
                    defaultFilter = LibraryFilter.RecentlyPlayed,
                    defaultSortOrder = SortOrder.NewestAdded,
                    folderSourceUris = listOf("content://com.android.externalstorage.documents/tree/primary%3AMusic"),
                    artworkCacheSizeBytes = 92L * 1024L * 1024L
                ),
                previewActions
            )
        }
    }
}

@Preview(name = "Long device names", widthDp = 320, heightDp = 960, fontScale = 2f)
@Composable
private fun SettingsDevicesPreview() {
    LocalMusicTheme {
        Surface {
            Column(
                Modifier.padding(Spacing.page),
                verticalArrangement = Arrangement.spacedBy(Spacing.section)
            ) {
                CarAudioDevices(
                    HomeUiState(
                        connectedCarAudioDevices = listOf(
                            CarAudioDevice("1", "Living room powered bookshelf speakers", false),
                            CarAudioDevice("2", "Touring audio", true)
                        ),
                        markedCarDeviceIds = setOf("2")
                    ),
                    previewActions.preferences
                )
            }
        }
    }
}


@Preview(name = "Diagnostics compact", widthDp = 320, heightDp = 720)
@Preview(name = "Diagnostics dark", widthDp = 390, heightDp = 920, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Diagnostics expanded", widthDp = 960, heightDp = 640)
@Preview(name = "Diagnostics large text", widthDp = 360, heightDp = 820, fontScale = 2f)
@Composable
private fun SettingsDiagnosticsPreview() {
    LocalMusicTheme {
        HomeScaffold(HomeScreenDestination.Settings, navigate = {}, miniPlayer = {}) {
            SettingsContent(
                HomeUiState(selectedScreen = HomeScreenDestination.Settings),
                previewActions,
                initialPage = SettingsPage.Diagnostics
            )
        }
    }
}
