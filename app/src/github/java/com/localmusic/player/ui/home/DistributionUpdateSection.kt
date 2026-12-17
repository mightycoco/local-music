package com.localmusic.player.ui.home

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localmusic.player.BuildConfig
import com.localmusic.player.ui.theme.Spacing
import com.localmusic.player.updates.AndroidApkInstaller
import com.localmusic.player.updates.AppUpdateViewModel
import com.localmusic.player.updates.GitHubReleaseRepository
import com.localmusic.player.updates.UpdatePhase

@Composable
internal fun DistributionUpdateSection() {
    val applicationContext = LocalContext.current.applicationContext
    val installer = remember(applicationContext) { AndroidApkInstaller(applicationContext) }
    val factory = remember(applicationContext) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AppUpdateViewModel(
                repository = GitHubReleaseRepository(), downloader = installer,
                installedVersion = BuildConfig.VERSION_NAME
            ) as T
        }
    }
    val updateViewModel: AppUpdateViewModel = viewModel(factory = factory)
    val state by updateViewModel.state.collectAsStateWithLifecycle()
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

    val release = state.release
    if (release == null && !state.busy) {
        SettingsActionRow(
            title = "Check for updates",
            onClick = updateViewModel::checkForUpdates,
            summary = state.message,
            icon = Icons.Outlined.SystemUpdate,
            indicator = null,
            isError = state.isError
        )
    } else {
        Column(
            Modifier.fillMaxWidth().settingsRowSurface().padding(Spacing.page),
            verticalArrangement = Arrangement.spacedBy(Spacing.related)
        ) {
            val status = when (state.phase) {
                UpdatePhase.Checking -> "Checking for updates…"
                UpdatePhase.Downloading -> state.progress?.let { "Downloading… $it%" } ?: "Downloading…"
                UpdatePhase.AwaitingPermission -> "Waiting for permission…"
                UpdatePhase.ReadyToInstall, UpdatePhase.Installing -> "Opening installer…"
                else -> "Update available"
            }
            Text(status, style = MaterialTheme.typography.bodyLarge)
            if (state.phase == UpdatePhase.Downloading || state.phase == UpdatePhase.Checking) {
                val progress = state.progress
                if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            state.message?.let { message ->
                Text(
                    message, style = MaterialTheme.typography.bodyMedium,
                    color = if (state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (release != null && !state.busy) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { updateViewModel.requestInstall(installer.canRequestInstalls()) }
                ) { Text("Install v${release.versionName}") }
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = updateViewModel::checkForUpdates
                ) { Text("Check again") }
            }
        }
    }
}
