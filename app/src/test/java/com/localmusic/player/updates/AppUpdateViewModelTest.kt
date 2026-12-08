package com.localmusic.player.updates

import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<AppUpdateViewModel>()
    private val temporaryFiles = mutableListOf<File>()

    @Before
    fun setUpMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        models.forEach { it.viewModelScope.cancel() }
        temporaryFiles.forEach(File::delete)
        Dispatchers.resetMain()
    }

    @Test
    fun newerVersionBecomesInstallableAndNumericComparisonIsUsed() = runTest(dispatcher) {
        val fixture = fixture(installed = "0.9.0", release = release("0.10.0"))
        fixture.model.checkForUpdates()
        assertEquals(UpdatePhase.Checking, fixture.model.state.value.phase)
        advanceUntilIdle()

        assertEquals(UpdatePhase.Available, fixture.model.state.value.phase)
        assertEquals("0.10.0", fixture.model.state.value.release?.versionName)
        assertFalse(fixture.model.state.value.isError)
        assertEquals(0, fixture.downloader.calls)
    }

    @Test
    fun equalAndOlderVersionsCannotBeInstalled() = runTest(dispatcher) {
        for (version in listOf("0.2.0", "0.1.9")) {
            val fixture = fixture(installed = "0.2.0", release = release(version))
            fixture.model.checkForUpdates()
            advanceUntilIdle()
            fixture.model.requestInstall(permissionGranted = true)
            advanceUntilIdle()

            assertEquals(UpdatePhase.Idle, fixture.model.state.value.phase)
            assertNull(fixture.model.state.value.release)
            assertEquals("You're up to date.", fixture.model.state.value.message)
            assertEquals(0, fixture.downloader.calls)
        }
    }

    @Test
    fun missingReleaseHasDistinctMessageAndNoInstallCandidate() = runTest(dispatcher) {
        val fixture = fixture(release = null)
        fixture.model.checkForUpdates()
        advanceUntilIdle()

        assertEquals(UpdatePhase.Idle, fixture.model.state.value.phase)
        assertNull(fixture.model.state.value.release)
        assertFalse(fixture.model.state.value.isError)
        assertEquals("No published release is available yet.", fixture.model.state.value.message)
    }

    @Test
    fun failedCheckCanBeRetriedAndDoesNotOfferAnOldCandidate() = runTest(dispatcher) {
        val fixture = fixture()
        fixture.repository.failure = IOException("Check your connection")
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        assertEquals(UpdatePhase.Idle, fixture.model.state.value.phase)
        assertEquals("Check your connection", fixture.model.state.value.message)
        assertTrue(fixture.model.state.value.isError)
        assertNull(fixture.model.state.value.release)

        fixture.repository.failure = null
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        assertEquals(UpdatePhase.Available, fixture.model.state.value.phase)
        assertFalse(fixture.model.state.value.isError)
        assertEquals(2, fixture.repository.calls)
    }

    @Test
    fun permissionDenialDoesNotDownloadAndRetryCanGrantPermission() = runTest(dispatcher) {
        val fixture = fixture()
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        fixture.model.requestInstall(permissionGranted = false)

        assertEquals(UpdatePhase.AwaitingPermission, fixture.model.state.value.phase)
        assertTrue(fixture.model.state.value.requestPermission)
        fixture.model.permissionScreenLaunched()
        assertFalse(fixture.model.state.value.requestPermission)
        fixture.model.permissionResult(granted = false)
        advanceUntilIdle()
        assertEquals(0, fixture.downloader.calls)
        assertEquals(UpdatePhase.Available, fixture.model.state.value.phase)
        assertTrue(fixture.model.state.value.isError)

        fixture.model.requestInstall(permissionGranted = false)
        fixture.model.permissionScreenLaunched()
        fixture.model.permissionResult(granted = true)
        advanceUntilIdle()
        assertEquals(UpdatePhase.ReadyToInstall, fixture.model.state.value.phase)
        assertEquals(fixture.downloader.file, fixture.model.state.value.apk)
        assertEquals(1, fixture.downloader.calls)
        assertFalse(fixture.model.state.value.isError)
    }

    @Test
    fun grantedPermissionDownloadsApkAndWaitsForSystemInstaller() = runTest(dispatcher) {
        val fixture = fixture()
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        fixture.model.requestInstall(permissionGranted = true)
        assertEquals(UpdatePhase.Downloading, fixture.model.state.value.phase)
        advanceUntilIdle()

        assertEquals(UpdatePhase.ReadyToInstall, fixture.model.state.value.phase)
        assertEquals(fixture.downloader.file, fixture.model.state.value.apk)
        assertTrue(fixture.model.state.value.apk!!.isFile)
        assertFalse(fixture.model.state.value.requestPermission)
        assertNull(fixture.model.state.value.progress)
        fixture.model.installerLaunched()
        assertEquals(UpdatePhase.Installing, fixture.model.state.value.phase)
        assertNull(fixture.model.state.value.apk)
    }

    @Test
    fun doubleTapsDoNotCreateParallelChecksOrDownloads() = runTest(dispatcher) {
        val fixture = fixture()
        val checkGate = CompletableDeferred<Unit>()
        fixture.repository.gate = checkGate
        fixture.model.checkForUpdates()
        fixture.model.checkForUpdates()
        runCurrent()
        assertEquals(1, fixture.repository.calls)
        checkGate.complete(Unit)
        advanceUntilIdle()

        val downloadGate = CompletableDeferred<Unit>()
        fixture.downloader.gate = downloadGate
        fixture.model.requestInstall(permissionGranted = true)
        fixture.model.requestInstall(permissionGranted = true)
        runCurrent()
        assertEquals(1, fixture.downloader.calls)
        assertEquals(UpdatePhase.Downloading, fixture.model.state.value.phase)
        fixture.model.checkForUpdates()
        assertEquals(1, fixture.repository.calls)
        downloadGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(UpdatePhase.ReadyToInstall, fixture.model.state.value.phase)
        fixture.model.installerLaunched()
        fixture.model.requestInstall(permissionGranted = true)
        assertEquals(1, fixture.downloader.calls)
    }

    @Test
    fun revokedPermissionAtInstallerLaunchReusesCachedApkAfterGrant() = runTest(dispatcher) {
        val fixture = fixture()
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        fixture.model.requestInstall(permissionGranted = true)
        advanceUntilIdle()
        fixture.model.requestInstall(permissionGranted = false)
        assertEquals(UpdatePhase.AwaitingPermission, fixture.model.state.value.phase)
        assertNull(fixture.model.state.value.apk)
        fixture.model.permissionScreenLaunched()
        fixture.model.permissionResult(granted = true)
        advanceUntilIdle()

        assertEquals(UpdatePhase.ReadyToInstall, fixture.model.state.value.phase)
        assertEquals(fixture.downloader.file, fixture.model.state.value.apk)
        assertEquals(1, fixture.downloader.calls)
    }

    @Test
    fun downloadFailureCanBeRetriedWithoutLosingTheRelease() = runTest(dispatcher) {
        val fixture = fixture()
        fixture.downloader.failure = IOException("Download interrupted")
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        fixture.model.requestInstall(permissionGranted = true)
        advanceUntilIdle()

        assertEquals(UpdatePhase.Available, fixture.model.state.value.phase)
        assertTrue(fixture.model.state.value.isError)
        assertEquals("Download interrupted", fixture.model.state.value.message)
        assertEquals("0.2.0", fixture.model.state.value.release?.versionName)
        assertNull(fixture.model.state.value.apk)
        fixture.downloader.failure = null
        fixture.model.requestInstall(permissionGranted = true)
        advanceUntilIdle()
        assertEquals(UpdatePhase.ReadyToInstall, fixture.model.state.value.phase)
        assertFalse(fixture.model.state.value.isError)
        assertEquals(2, fixture.downloader.calls)
    }

    @Test
    fun cancelledInstallerCanBeRetriedWithoutDownloadingAgain() = runTest(dispatcher) {
        val fixture = fixture()
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        fixture.model.requestInstall(permissionGranted = true)
        advanceUntilIdle()
        fixture.model.installerLaunched()
        fixture.model.installerReturned(success = false)

        assertEquals(UpdatePhase.Available, fixture.model.state.value.phase)
        assertTrue(fixture.model.state.value.isError)
        assertNull(fixture.model.state.value.apk)
        fixture.model.requestInstall(permissionGranted = true)
        advanceUntilIdle()
        assertEquals(UpdatePhase.ReadyToInstall, fixture.model.state.value.phase)
        assertEquals(fixture.downloader.file, fixture.model.state.value.apk)
        assertEquals(1, fixture.downloader.calls)
    }

    @Test
    fun freshCheckClearsPreviousCandidateAndCachedDownload() = runTest(dispatcher) {
        val fixture = fixture()
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        fixture.model.requestInstall(permissionGranted = true)
        advanceUntilIdle()
        fixture.model.installerLaunched()
        fixture.model.installerReturned(success = false)
        fixture.model.checkForUpdates()
        assertNull(fixture.model.state.value.release)
        assertNull(fixture.model.state.value.apk)
        advanceUntilIdle()
        fixture.model.requestInstall(permissionGranted = true)
        advanceUntilIdle()
        assertEquals(2, fixture.downloader.calls)

        fixture.model.installerLaunched()
        fixture.model.installerReturned(success = false)
        fixture.repository.release = null
        fixture.model.checkForUpdates()
        advanceUntilIdle()
        assertEquals(UpdatePhase.Idle, fixture.model.state.value.phase)
        assertNull(fixture.model.state.value.release)
        assertNull(fixture.model.state.value.apk)
    }

    @Test
    fun releaseNotesSelectCurrentSectionWithoutLaterOrOlderVersions() {
        val changelog = "# Changelog\n\n## 0.3.0 (minor release)\n\n- Later\n\n" +
            "## 0.2.0 (minor release)\n\n- Current\n\n### Detail\n\nDescription\n\n" +
            "## 0.1.0 (minor release)\n\n- Older\n"
        assertEquals(
            "## 0.2.0 (minor release)\n\n- Current\n\n### Detail\n\nDescription",
            releaseNotesForVersion(changelog, "0.2.0")
        )
    }

    @Test
    fun releaseNotesSupportLegacyHeadingsCrLfAndOptionalTagPrefix() {
        val changelog = "# Changelog\r\n\r\n## v0.1.0 - Unreleased\r\n\r\n- Legacy change\r\n\r\n## 0.0.1\r\n- Older\r\n"
        assertEquals("## v0.1.0 - Unreleased\r\n\r\n- Legacy change", releaseNotesForVersion(changelog, "0.1.0"))
    }

    @Test
    fun unmatchedVersionFallsBackToChangelogAndEmptyNotesHaveMessage() {
        val changelog = "\n# Changelog\n\n## 0.2.01 (minor release)\n\n- Different version\n"
        assertEquals(changelog.trim(), releaseNotesForVersion(changelog, "0.2.0"))
        assertEquals("No release notes are available.", releaseNotesForVersion(" \n ", "0.2.0"))
    }

    @Test
    fun notesLoadOnceAcrossRepeatedDialogOpenings() = runTest(dispatcher) {
        var loads = 0
        val fixture = fixture(readChangelog = {
            loads++
            "# Changelog\n\n## 0.1.0 (minor release)\n\n- Installed changes\n\n## 0.0.1\n- Earlier"
        })
        fixture.model.loadNotes()
        fixture.model.loadNotes()
        advanceUntilIdle()
        fixture.model.loadNotes()
        advanceUntilIdle()

        assertEquals(1, loads)
        assertEquals("## 0.1.0 (minor release)\n\n- Installed changes", fixture.model.notes.value)
    }

    private fun fixture(
        installed: String = "0.1.0",
        release: AppRelease? = release(),
        readChangelog: suspend () -> String = { "# Changelog" }
    ): Fixture {
        val repository = FakeRepository(release)
        val file = File.createTempFile("local-music-update-test-", ".apk").also {
            it.writeText("Test APK placeholder")
            temporaryFiles += it
        }
        val downloader = FakeDownloader(file)
        val model = AppUpdateViewModel(repository, downloader, installed, readChangelog).also(models::add)
        return Fixture(model, repository, downloader)
    }

    private data class Fixture(
        val model: AppUpdateViewModel,
        val repository: FakeRepository,
        val downloader: FakeDownloader
    )

    private class FakeRepository(var release: AppRelease?) : ReleaseRepository {
        var calls = 0
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun latestRelease(): AppRelease? {
            calls++
            gate?.await()
            failure?.let { throw it }
            return release
        }
    }

    private class FakeDownloader(val file: File) : ApkDownloader {
        var calls = 0
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun download(release: AppRelease, onProgress: (Int?) -> Unit): File {
            calls++
            gate?.await()
            failure?.let { throw it }
            onProgress(25)
            onProgress(100)
            return file
        }
    }

    private fun release(version: String = "0.2.0") = AppRelease(
        versionName = version,
        tagName = "v$version",
        notes = "Changes",
        pageUrl = "https://github.com/mightycoco/local-music/releases/tag/v$version",
        apk = ReleaseApk(
            "https://github.com/mightycoco/local-music/releases/download/v$version/local-music-v$version.apk",
            sizeBytes = 100
        )
    )
}
