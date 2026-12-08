package com.localmusic.player.ui.home

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localmusic.player.BuildConfig
import com.localmusic.player.updates.AndroidApkInstaller
import com.localmusic.player.updates.AppUpdateViewModel
import com.localmusic.player.updates.GitHubReleaseRepository
import com.localmusic.player.updates.UpdatePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AboutUpdateSection() {
    val applicationContext = LocalContext.current.applicationContext
    val installer = remember(applicationContext) { AndroidApkInstaller(applicationContext) }
    val factory = remember(applicationContext) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AppUpdateViewModel(
                repository = GitHubReleaseRepository(),
                downloader = installer,
                installedVersion = BuildConfig.VERSION_NAME,
                readChangelog = {
                    withContext(Dispatchers.IO) {
                        applicationContext.assets.open("CHANGELOG.md").bufferedReader().use { it.readText() }
                    }
                }
            ) as T
        }
    }
    val updateViewModel: AppUpdateViewModel = viewModel(factory = factory)
    val state by updateViewModel.state.collectAsStateWithLifecycle()
    val notes by updateViewModel.notes.collectAsStateWithLifecycle()
    var showNotes by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updateViewModel.permissionResult(installer.canRequestInstalls())
    }
    val installLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        updateViewModel.installerReturned(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(state.requestPermission) {
        if (state.requestPermission) {
            updateViewModel.permissionScreenLaunched()
            try {
                permissionLauncher.launch(installer.permissionIntent())
            } catch (_: Exception) {
                updateViewModel.reportError("Android could not open installation permissions. Enable Allow from this source for Local Music in Settings.")
            }
        }
    }
    LaunchedEffect(state.apk) {
        state.apk?.let { apk ->
            if (!installer.canRequestInstalls()) {
                updateViewModel.requestInstall(permissionGranted = false)
            } else {
                try {
                    val intent = installer.installIntent(apk)
                    updateViewModel.installerLaunched()
                    installLauncher.launch(intent)
                } catch (error: Exception) {
                    updateViewModel.reportError(error.message ?: "Android could not open the package installer.")
                }
            }
        }
    }

    OutlinedButton(onClick = { updateViewModel.loadNotes(); showNotes = true }) {
        Text("What's new")
    }
    OutlinedButton(
        enabled = !state.busy,
        onClick = {
            if (state.release == null) updateViewModel.checkForUpdates()
            else updateViewModel.requestInstall(installer.canRequestInstalls())
        }
    ) {
        Text(when (state.phase) {
            UpdatePhase.Checking -> "Checking for updates…"
            UpdatePhase.Downloading -> state.progress?.let { "Downloading… $it%" } ?: "Downloading…"
            UpdatePhase.AwaitingPermission -> "Waiting for permission…"
            UpdatePhase.ReadyToInstall, UpdatePhase.Installing -> "Opening installer…"
            else -> state.release?.let { "Install v${it.versionName}" } ?: "Check for updates"
        })
    }
    if (state.phase == UpdatePhase.Downloading) {
        val progress = state.progress
        if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
    }
    state.message?.let { message ->
        Text(message, style = MaterialTheme.typography.bodySmall,
            color = if (state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (state.release != null && !state.busy) {
        TextButton(onClick = updateViewModel::checkForUpdates) { Text("Check again") }
    }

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
