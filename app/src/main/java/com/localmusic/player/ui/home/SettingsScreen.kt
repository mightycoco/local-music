package com.localmusic.player.ui.home

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.localmusic.player.BuildConfig
import com.localmusic.player.domain.model.LibraryFilter
import com.localmusic.player.domain.model.SortOrder
import com.localmusic.player.playback.CrossfadeSettings
import com.localmusic.player.ui.theme.AppThemeMode
import com.localmusic.player.ui.theme.Spacing
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

internal enum class SettingsPage(val title: String, val icon: ImageVector, val parent: SettingsPage? = null) {
    Appearance("Appearance", Icons.Outlined.Palette),
    Playback("Playback", Icons.Outlined.PlayCircle),
    Library("Library", Icons.Outlined.LibraryMusic),
    Driving("Driving", Icons.Outlined.DirectionsCar),
    About("About Local Music", Icons.Outlined.Info),
    Diagnostics("Diagnostics", Icons.Outlined.BugReport),
    Folders("Music folders", Icons.Outlined.Folder, Library),
    Devices("Bluetooth devices", Icons.Outlined.Bluetooth, Driving)
}

@Composable
internal fun SettingsContent(
    uiState: HomeUiState,
    actions: SettingsFeatureActions,
    initialPage: SettingsPage = SettingsPage.Appearance
) {
    var selected by rememberSaveable { mutableStateOf(initialPage) }
    val pages = rememberSaveableStateHolder()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Measure the available area after the navigation rail and page margins.
        val expanded = maxWidth >= 720.dp
        val detail = selected.takeIf { expanded || it.parent != null || it == SettingsPage.About || it == SettingsPage.Diagnostics }
        val showBack = detail != null && (!expanded || detail.parent != null)
        val goBack = { selected = selected.parent ?: SettingsPage.Appearance }
        BackHandler(enabled = showBack, onBack = goBack)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 64.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!expanded && showBack) {
                    IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
                Text(
                    if (!expanded && showBack) detail.title else HomeScreenDestination.Settings.label,
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge
                )
            }
            Row(
                modifier = Modifier.widthIn(max = if (expanded) 1040.dp else 640.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.section)
            ) {
                if (expanded) {
                    SettingsCategories(
                        selected = selected.parent ?: selected,
                        onSelect = { selected = it },
                        modifier = Modifier.width((this@BoxWithConstraints.maxWidth * .36f).coerceAtMost(360.dp))
                    )
                }
                pages.SaveableStateProvider(detail?.name ?: "overview") {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(top = Spacing.related, bottom = Spacing.section),
                        verticalArrangement = Arrangement.spacedBy(Spacing.section)
                    ) {
                        if (expanded && showBack) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = goBack) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                                }
                                Text(
                                    detail.title,
                                    modifier = Modifier.semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge
                                )
                            }
                        }
                        if (detail == null || detail == SettingsPage.Appearance) {
                            AppearanceSettings(uiState, actions.appearance)
                        }
                        if (detail == null || detail == SettingsPage.Playback) {
                            PlaybackSettings(uiState, actions.preferences)
                        }
                        if (detail == null || detail == SettingsPage.Library) {
                            LibrarySettings(uiState, actions) { selected = SettingsPage.Folders }
                        }
                        if (detail == null || detail == SettingsPage.Driving) {
                            DrivingSettings(uiState, actions.preferences) { selected = SettingsPage.Devices }
                        }
                        when (detail) {
                            null -> SettingsGroup {
                                SettingsActionRow(
                                    title = SettingsPage.About.title,
                                    onClick = { selected = SettingsPage.About },
                                    summary = "Version ${BuildConfig.VERSION_NAME}",
                                    icon = SettingsPage.About.icon
                                )
                                SettingsActionRow(
                                    title = SettingsPage.Diagnostics.title,
                                    onClick = { selected = SettingsPage.Diagnostics },
                                    summary = "Optional local event and crash logging",
                                    icon = SettingsPage.Diagnostics.icon
                                )
                            }
                            SettingsPage.About -> AboutUpdateSection()
                            SettingsPage.Diagnostics -> DiagnosticsSettings(actions.diagnostics)
                            SettingsPage.Folders -> MusicFolders(uiState.folderSourceUris, actions.folders)
                            SettingsPage.Devices -> CarAudioDevices(uiState, actions.preferences)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCategories(selected: SettingsPage, onSelect: (SettingsPage) -> Unit, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = Spacing.related).selectableGroup()) {
        SettingsGroup {
            SettingsPage.entries.filter { it.parent == null }.forEach { page ->
                val active = selected == page
                val colors = MaterialTheme.colorScheme
                ListItem(
                    modifier = Modifier.settingsRowSurface().selectable(
                        selected = active, role = Role.Tab, onClick = { onSelect(page) }
                    ),
                    headlineContent = { Text(page.title) },
                    leadingContent = { Icon(page.icon, contentDescription = null) },
                    trailingContent = if (active) {
                        { Icon(Icons.Outlined.Check, contentDescription = null) }
                    } else null,
                    colors = if (active) ListItemDefaults.colors(
                        containerColor = colors.secondaryContainer,
                        headlineColor = colors.onSecondaryContainer,
                        leadingIconColor = colors.onSecondaryContainer,
                        trailingIconColor = colors.onSecondaryContainer
                    ) else ListItemDefaults.colors(containerColor = colors.surfaceContainer)
                )
            }
        }
    }
}

@Composable
private fun AppearanceSettings(uiState: HomeUiState, actions: AppearanceActions) {
    var explainArtwork by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(SettingsPage.Appearance.title) {
        ThemeSelector(uiState.themeMode, actions.selectTheme)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SettingsSwitchRow("Use wallpaper colors", uiState.dynamicColorEnabled, actions.setDynamicColorEnabled)
        }
        SettingsSwitchRow(
            title = "Download missing artwork",
            checked = uiState.isExternalArtworkDownloadEnabled,
            onCheckedChange = { enable ->
                if (enable) explainArtwork = true else actions.setExternalArtworkDownloadEnabled(false)
            },
            summary = "Sends artist and album names to MusicBrainz and Cover Art Archive."
        )
        SettingsSwitchRow(
            title = "Prefer visualizer",
            checked = uiState.isVisualizerPreferred,
            onCheckedChange = actions.setVisualizerPreferred,
            summary = "Replace cover art on Now Playing."
        )
    }
    if (explainArtwork) {
        SettingsConfirmation(
            title = "Download missing artwork?",
            message = "If no local artwork is available, Local Music sends artist and album names to " +
                "MusicBrainz and Cover Art Archive. Downloaded artwork is cached on this device.",
            action = "Enable",
            onDismiss = { explainArtwork = false },
            onConfirm = { actions.setExternalArtworkDownloadEnabled(true) }
        )
    }
}

@Composable
private fun DiagnosticsSettings(actions: DiagnosticsActions) {
    var enabled by rememberSaveable { mutableStateOf(actions.isEnabled()) }
    var hasLog by rememberSaveable { mutableStateOf(actions.hasLog()) }
    var fileInfo by rememberSaveable { mutableStateOf(actions.fileInfo()) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var operationError by rememberSaveable { mutableStateOf<String?>(null) }

    fun refresh() {
        enabled = actions.isEnabled()
        hasLog = actions.hasLog()
        fileInfo = actions.fileInfo()
    }

    LaunchedEffect(actions) {
        while (true) {
            refresh()
            delay(1_000)
        }
    }

    SettingsGroup(SettingsPage.Diagnostics.title) {
        SettingsSwitchRow(
            title = "Save diagnostic logs",
            checked = enabled,
            onCheckedChange = {
                actions.setEnabled(it)
                operationError = null
                refresh()
            },
            summary = "Stores recent playback, Cast and crash events on this device. Logging is off by default."
        )
        SettingsRow("Diagnostic log", summary = fileInfo) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                TextButton(
                    enabled = hasLog,
                    onClick = {
                        runCatching { actions.open() }
                            .onFailure { operationError = it.message ?: "Could not open the diagnostic log." }
                    }
                ) { Text("Open") }
                TextButton(enabled = hasLog, onClick = { confirmClear = true }) {
                    Text("Delete")
                }
            }
        }
        operationError?.let { message ->
            Text(
                message,
                modifier = Modifier.padding(horizontal = Spacing.page),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
        Text(
            "Logs stay on this device. Media URLs, station names and device names are not recorded. " +
                "The log is size-limited and remains available for opening or deletion when logging is disabled.",
            modifier = Modifier.padding(horizontal = Spacing.page),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (confirmClear) {
        SettingsConfirmation(
            title = "Delete diagnostic log?",
            message = "This permanently deletes the locally saved diagnostic log.",
            action = "Delete",
            onDismiss = { confirmClear = false },
            onConfirm = {
                if (!actions.clear()) {
                    operationError = "Could not delete the diagnostic log. Check available device storage and try again."
                } else {
                    operationError = null
                }
                confirmClear = false
                refresh()
            }
        )
    }
}

@Composable
private fun ThemeSelector(mode: AppThemeMode, onSelect: (AppThemeMode) -> Unit) {
    val options = listOf(AppThemeMode.FollowSystem, AppThemeMode.Light, AppThemeMode.Dark)
    BoxWithConstraints {
        if (maxWidth < 316.dp * LocalDensity.current.fontScale) {
            SettingsChoiceRow("Theme", mode, options, AppThemeMode::label, onSelect)
        } else {
            Column(Modifier.settingsRowSurface().padding(horizontal = Spacing.page, vertical = Spacing.related)) {
                Text("Theme", style = MaterialTheme.typography.bodyLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = mode == option,
                            onClick = { onSelect(option) },
                            shape = SegmentedButtonDefaults.itemShape(index, options.size)
                        ) { Text(option.label) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaybackSettings(uiState: HomeUiState, actions: PreferenceActions) {
    SettingsGroup(SettingsPage.Playback.title) {
        SettingsSwitchRow(
            title = "Crossfade between songs",
            checked = uiState.isCrossfadeEnabled,
            onCheckedChange = actions.setCrossfadeEnabled,
            summary = "Blend local songs during automatic playback."
        )
        AnimatedVisibility(visible = uiState.isCrossfadeEnabled) {
            val seconds = uiState.crossfadeDurationSeconds.coerceIn(0, CrossfadeSettings.MAX_DURATION_SECONDS)
            val value = if (seconds == 1) "1 second" else "$seconds seconds"
            Column(Modifier.settingsRowSurface().padding(Spacing.page)) {
                Text("Duration · $value", style = MaterialTheme.typography.bodyLarge)
                Slider(
                    value = seconds.toFloat(),
                    onValueChange = { actions.setCrossfadeDurationSeconds(it.roundToInt()) },
                    valueRange = 0f..CrossfadeSettings.MAX_DURATION_SECONDS.toFloat(),
                    steps = CrossfadeSettings.MAX_DURATION_SECONDS - 1,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = "Crossfade duration"
                        stateDescription = value
                    }
                )
                Text(
                    if (seconds == 0) "No overlap at 0 seconds." else "Excludes radio, previews and casting.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LibrarySettings(uiState: HomeUiState, actions: SettingsFeatureActions, openFolders: () -> Unit) {
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(SettingsPage.Library.title) {
        SettingsChoiceRow(
            "Default filter", uiState.defaultFilter, LibraryFilter.entries, LibraryFilter::label,
            actions.preferences.setDefaultFilter
        )
        SettingsChoiceRow(
            "Default sort order", uiState.defaultSortOrder, SortOrder.entries, SortOrder::label,
            actions.preferences.setDefaultSortOrder
        )
        SettingsActionRow(
            title = SettingsPage.Folders.title,
            onClick = openFolders,
            summary = when (val count = uiState.folderSourceUris.size) {
                0 -> "No additional folders"
                1 -> "1 additional folder"
                else -> "$count additional folders"
            }
        )
        SettingsRow("Artwork cache", summary = formatCacheSize(uiState.artworkCacheSizeBytes)) {
            TextButton(
                enabled = uiState.artworkCacheSizeBytes > 0L,
                onClick = { confirmClear = true }
            ) { Text("Clear") }
        }
    }
    if (confirmClear) {
        SettingsConfirmation(
            title = "Clear artwork cache?",
            message = "This removes cached images. Your music and original artwork stay on this device.",
            action = "Clear",
            onDismiss = { confirmClear = false },
            onConfirm = actions.appearance.clearArtworkCache
        )
    }
}

private fun formatCacheSize(sizeBytes: Long): String =
    when {
        sizeBytes < 1024L -> "$sizeBytes B"
        sizeBytes < 1024L * 1024L -> "${sizeBytes / 1024L} KB"
        else -> "${sizeBytes / (1024L * 1024L)} MB"
    }

@Composable
private fun DrivingSettings(uiState: HomeUiState, actions: PreferenceActions, openDevices: () -> Unit) {
    SettingsGroup(SettingsPage.Driving.title) {
        SettingsSwitchRow(
            title = "Car mode",
            checked = uiState.isCarModeManuallyEnabled,
            onCheckedChange = actions.setCarModeManuallyEnabled,
            summary = "Use larger playback controls."
        )
        SettingsSwitchRow(
            title = "Keep display on",
            checked = uiState.isKeepDisplayOnEnabled,
            onCheckedChange = actions.setKeepDisplayOnEnabled,
            summary = "While charging or connected to car audio."
        )
        SettingsActionRow(
            title = SettingsPage.Devices.title,
            onClick = openDevices,
            summary = if (uiState.isCarAudioConnected) "Car audio connected" else "Set up automatic car mode"
        )
    }
}
