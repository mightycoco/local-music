package com.localmusic.player.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.localmusic.player.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


@Composable
internal fun AboutUpdateSection() {
    val applicationContext = LocalContext.current.applicationContext
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var notes by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(showNotes) {
        if (showNotes && notes == null) {
            notes = try {
                withContext(Dispatchers.IO) {
                    applicationContext.assets.open("CHANGELOG.md").bufferedReader().use {
                        releaseNotesForVersion(it.readText(), BuildConfig.VERSION_NAME)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "Changes could not be loaded."
            }
        }
    }
    OutlinedButton(onClick = { showNotes = true }) { Text("What's new") }
    DistributionUpdateSection()
    if (showNotes) {
        AlertDialog(
            onDismissRequest = { showNotes = false },
            title = { Text("What's new in ${BuildConfig.VERSION_NAME}") },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (notes == null) Text("Loading changes…")
                    else ReleaseNotesMarkdown(notes!!)
                }
            },
            confirmButton = { TextButton(onClick = { showNotes = false }) { Text("Close") } }
        )
    }
}
