package com.localmusic.player.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.localmusic.player.BuildConfig
import com.localmusic.player.R
import com.localmusic.player.settings.OpenSourceLicenses
import com.localmusic.player.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AboutUpdateSection() {
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.tight)
    ) {
        Surface(
            modifier = Modifier.size(88.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            // The launcher artwork includes substantial transparent adaptive-icon padding.
            Icon(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(152.dp)
            )
        }
        Text("Local Music", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Version ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    SettingsGroup {
        DistributionUpdateSection()
        SettingsActionRow("What's new", onClick = { showNotes = true }, icon = Icons.AutoMirrored.Outlined.Article)
        SettingsActionRow("Open source licenses", onClick = { showLicenses = true }, icon = Icons.Outlined.Description)
    }
    if (showNotes) ReleaseNotesDialog { showNotes = false }
    if (showLicenses) LicensesDialog { showLicenses = false }
}

@Composable
private fun ReleaseNotesDialog(onDismiss: () -> Unit) {
    val applicationContext = LocalContext.current.applicationContext
    var notes by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        notes = try {
            withContext(Dispatchers.IO) {
                applicationContext.assets.open("CHANGELOG.md").bufferedReader().use {
                    releaseNotesForVersion(it.readText(), BuildConfig.VERSION_NAME)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "Changes could not be loaded."
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What's new in ${BuildConfig.VERSION_NAME}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                notes?.let { ReleaseNotesMarkdown(it) } ?: Text("Loading changes…")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val notices = OpenSourceLicenses.notices
    val notice = notices.find { it.name == selected }
    val listScroll = rememberScrollState()
    val closeOrBack = { if (notice == null) onDismiss() else selected = null }
    AlertDialog(
        onDismissRequest = closeOrBack,
        title = { Text(if (notice == null) "Open source licenses" else "License") },
        text = {
            if (notice == null) {
                Column(Modifier.verticalScroll(listScroll)) {
                    notices.forEach { item ->
                        ListItem(
                            modifier = Modifier.clickable { selected = item.name },
                            headlineContent = { Text(item.name) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        )
                    }
                }
            } else {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.related)
                ) {
                    Text(notice.name, style = MaterialTheme.typography.titleMedium)
                    Text(notice.copyright)
                    Text(notice.licenseName, style = MaterialTheme.typography.titleMedium)
                    Text(notice.licenseText)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = closeOrBack) { Text(if (notice == null) "Close" else "Back") }
        }
    )
}
