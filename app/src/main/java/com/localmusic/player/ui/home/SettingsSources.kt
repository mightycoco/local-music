package com.localmusic.player.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.localmusic.player.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MusicFolders(uris: List<String>, actions: FolderActions) {
    if (uris.isEmpty()) {
        Text(
            "Add a folder to include more music in your library.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        SettingsGroup {
            uris.forEach { uri ->
                key(uri) { FolderRow(uri, actions.remove) }
            }
        }
    }
    FilledTonalButton(onClick = actions.add) {
        Icon(Icons.Outlined.Add, contentDescription = null)
        Spacer(Modifier.width(Spacing.related))
        Text("Add folder")
    }
}

@Composable
private fun FolderRow(source: String, onRemove: (String) -> Unit) {
    val context = LocalContext.current
    val uri = remember(source) { source.toUri() }
    val id = uri.lastPathSegment.orEmpty()
    val path = when {
        id.startsWith("primary:") -> "Internal storage / " + id.substringAfter(':')
        uri.authority == "com.android.externalstorage.documents" -> id.replaceFirst(":", " / ")
        '/' in id -> id
        else -> null
    }
    val fallback = id.substringAfter(':').trimEnd('/').substringAfterLast('/').ifBlank { "Music folder" }
    val name by produceState(fallback, uri) {
        // Document providers may use opaque IDs or become unavailable after a drive is disconnected.
        value = withContext(Dispatchers.IO) {
            try {
                DocumentFile.fromTreeUri(context, uri)?.name?.takeIf { it.isNotBlank() } ?: fallback
            } catch (_: SecurityException) {
                fallback
            } catch (_: IllegalArgumentException) {
                fallback
            }
        }
    }
    var confirm by rememberSaveable { mutableStateOf(false) }
    SettingsRow(name, summary = path?.takeIf { it != name }) {
        IconButton(onClick = { confirm = true }) {
            Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = "Remove $name")
        }
    }
    if (confirm) {
        SettingsConfirmation(
            title = "Remove folder?",
            message = "Music from $name will no longer be scanned. Your files will stay on the device.",
            action = "Remove",
            onDismiss = { confirm = false },
            onConfirm = { onRemove(source) }
        )
    }
}

@Composable
internal fun CarAudioDevices(uiState: HomeUiState, actions: PreferenceActions) {
    val devices = uiState.connectedCarAudioDevices
    Text(
        if (devices.isEmpty()) "Connect a Bluetooth audio device to set up automatic car mode."
        else "Turn on car mode automatically when a selected Bluetooth device connects.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (devices.isNotEmpty()) {
        SettingsGroup {
            devices.forEach { device ->
                key(device.id) {
                    SettingsSwitchRow(
                        title = device.name,
                        checked = device.id in uiState.markedCarDeviceIds,
                        onCheckedChange = { actions.setCarDeviceMarked(device.id, it) },
                        summary = if (device.isLikelyCarDevice) "Also detected automatically as car audio." else null
                    )
                }
            }
        }
    }
}
