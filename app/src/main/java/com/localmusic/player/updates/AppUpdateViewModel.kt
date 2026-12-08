package com.localmusic.player.updates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class UpdatePhase {
    Idle, Checking, Available, AwaitingPermission, Downloading, ReadyToInstall, Installing
}

internal data class AppUpdateState(
    val phase: UpdatePhase = UpdatePhase.Idle,
    val release: AppRelease? = null,
    val message: String? = null,
    val isError: Boolean = false,
    val progress: Int? = null,
    val requestPermission: Boolean = false,
    val apk: File? = null
) {
    val busy: Boolean get() = phase !in setOf(UpdatePhase.Idle, UpdatePhase.Available)
}

/** Owns network work across rotation; activities own permission and installer launches. */
internal class AppUpdateViewModel(
    private val repository: ReleaseRepository,
    private val downloader: ApkDownloader,
    private val installedVersion: String,
    private val readChangelog: suspend () -> String
) : ViewModel() {
    private val mutableState = MutableStateFlow(AppUpdateState())
    val state = mutableState.asStateFlow()
    private val mutableNotes = MutableStateFlow<String?>(null)
    val notes = mutableNotes.asStateFlow()
    private var loadingNotes = false
    private var downloadedApk: File? = null

    fun loadNotes() {
        if (loadingNotes || mutableNotes.value != null) return
        loadingNotes = true
        viewModelScope.launch {
            try {
                mutableNotes.value = releaseNotesForVersion(readChangelog(), installedVersion)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableNotes.value = "Changes could not be loaded."
            } finally {
                loadingNotes = false
            }
        }
    }

    fun checkForUpdates() {
        if (mutableState.value.busy) return
        downloadedApk = null
        mutableState.value = AppUpdateState(phase = UpdatePhase.Checking)
        viewModelScope.launch {
            try {
                val installed = StableVersion.parse(installedVersion)
                    ?: error("The installed app version cannot be compared with releases.")
                val release = repository.latestRelease()
                val available = release?.let {
                    StableVersion.parse(it.versionName)
                        ?: error("The release has an invalid version.")
                }
                mutableState.value = when {
                    release == null -> AppUpdateState(message = "No published release is available yet.")
                    available!! > installed -> AppUpdateState(
                        phase = UpdatePhase.Available,
                        release = release,
                        message = "Version ${release.versionName} is available."
                    )
                    else -> AppUpdateState(message = "You're up to date.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = AppUpdateState(
                    message = error.message ?: "Could not check for updates. Try again.",
                    isError = true
                )
            }
        }
    }

    fun requestInstall(permissionGranted: Boolean) {
        val current = mutableState.value
        if (current.release == null || current.phase !in setOf(UpdatePhase.Available, UpdatePhase.ReadyToInstall)) return
        if (!permissionGranted) {
            mutableState.value = current.copy(
                phase = UpdatePhase.AwaitingPermission,
                requestPermission = true,
                apk = null,
                message = "Allow Local Music to install updates on the next screen, then return here.",
                isError = false
            )
        } else {
            downloadAndInstall()
        }
    }

    fun permissionScreenLaunched() {
        mutableState.update { it.copy(requestPermission = false) }
    }

    fun permissionResult(granted: Boolean) {
        if (mutableState.value.phase != UpdatePhase.AwaitingPermission) return
        if (granted) downloadAndInstall()
        else reportError("Installation permission was not granted. Tap Install to try again.")
    }

    private fun downloadAndInstall() {
        val release = mutableState.value.release ?: return
        val cached = downloadedApk?.takeIf(File::isFile)
        if (cached != null) {
            mutableState.update { it.copy(phase = UpdatePhase.ReadyToInstall, apk = cached, requestPermission = false, message = null, isError = false) }
            return
        }
        mutableState.update { it.copy(phase = UpdatePhase.Downloading, requestPermission = false, progress = null, message = null, isError = false) }
        viewModelScope.launch {
            try {
                val apk = downloader.download(release) { progress ->
                    mutableState.update { it.copy(progress = progress) }
                }
                downloadedApk = apk
                mutableState.update { it.copy(phase = UpdatePhase.ReadyToInstall, apk = apk, progress = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                reportError(error.message ?: "Could not download the update. Try again.")
            }
        }
    }

    fun installerLaunched() {
        mutableState.update { it.copy(phase = UpdatePhase.Installing, apk = null, message = "Confirm the update in Android's installer.") }
    }

    fun installerReturned(success: Boolean) {
        if (mutableState.value.phase != UpdatePhase.Installing) return
        mutableState.update {
            it.copy(
                phase = UpdatePhase.Available,
                message = if (success) "Update installed." else "Installation was cancelled or could not be completed. You can try again.",
                isError = !success
            )
        }
    }

    fun reportError(message: String) {
        mutableState.update {
            it.copy(phase = if (it.release == null) UpdatePhase.Idle else UpdatePhase.Available,
                message = message, isError = true, progress = null, requestPermission = false, apk = null)
        }
    }
}

internal fun releaseNotesForVersion(changelog: String, version: String): String {
    val heading = Regex("(?m)^##[ \\t]+v?${Regex.escape(version)}(?:[ \\t].*)?\\r?$").find(changelog)
        ?: return changelog.trim().ifBlank { "No release notes are available." }
    val nextHeading = Regex("(?m)^##[ \\t]+").find(changelog, heading.range.last + 1)
    return changelog.substring(heading.range.first, nextHeading?.range?.first ?: changelog.length).trim()
}
