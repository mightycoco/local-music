package com.localmusic.player.updates

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifiedApkDownloaderTest {
    private val bytes = "A test APK payload".toByteArray()
    private val url = "https://github.com/mightycoco/local-music/releases/download/v0.2.0/local-music-v0.2.0.apk"
    private val release = AppRelease(
        versionName = "0.2.0",
        tagName = "v0.2.0",
        notes = "Changes",
        pageUrl = "https://github.com/mightycoco/local-music/releases/tag/v0.2.0",
        apk = ReleaseApk(url, bytes.size.toLong(), sha256(bytes))
    )

    @Test
    fun validDownloadVerifiesBeforePromotingAndReportsCompletion() = runTest {
        fixture().use { fixture ->
            val progress = mutableListOf<Int?>()
            var verified = false
            val connection = FakeConnection(url, bytes = bytes)
            val downloader = fixture.downloader(connection) { file, selected ->
                assertEquals(release, selected)
                assertTrue(file.name.endsWith(".part.apk"))
                assertTrue(file.readBytes().contentEquals(bytes))
                assertFalse(File(fixture.directory, "local-music-v0.2.0.apk").exists())
                verified = true
            }

            val downloaded = downloader.download(release, progress::add)

            assertTrue(verified)
            assertEquals("local-music-v0.2.0.apk", downloaded.name)
            assertTrue(downloaded.readBytes().contentEquals(bytes))
            assertEquals(0, progress.first())
            assertEquals(100, progress.last())
            assertTrue(connection.disconnected)
            assertEquals(listOf(downloaded), fixture.directory.listFiles().orEmpty().toList())
        }
    }

    @Test
    fun successfulUpdateReplacesOldCachedApksButPreservesUnrelatedFiles() = runTest {
        fixture().use { fixture ->
            val old = File(fixture.directory, "local-music-v0.1.0.apk").apply { writeText("Old APK") }
            val unrelated = File(fixture.directory, "unrelated.apk").apply { writeText("Leave alone") }
            val downloader = fixture.downloader(FakeConnection(url, bytes = bytes)) { _, _ ->
                assertTrue(old.exists())
            }

            val current = downloader.download(release) {}

            assertTrue(current.exists())
            assertFalse(old.exists())
            assertTrue(unrelated.exists())
        }
    }

    @Test
    fun truncatedAndOversizedBodiesNeverBecomeInstallableFiles() = runTest {
        for (body in listOf(bytes.copyOf(bytes.size - 1), bytes + byteArrayOf(1))) {
            fixture().use { fixture ->
                val connection = FakeConnection(url, bytes = body, reportedLength = -1)
                expectFailure { fixture.downloader(connection).download(release) {} }
                assertTrue(fixture.directory.listFiles().orEmpty().isEmpty())
                assertTrue(connection.disconnected)
            }
        }
    }

    @Test
    fun corruptedDigestAndPackageRejectionNeverPromoteDownloadedFiles() = runTest {
        fixture().use { fixture ->
            expectFailure {
                fixture.downloader(FakeConnection(url, bytes = bytes))
                    .download(release.copy(apk = release.apk.copy(sha256 = "0".repeat(64)))) {}
            }
            assertTrue(fixture.directory.listFiles().orEmpty().isEmpty())

            expectFailure {
                fixture.downloader(FakeConnection(url, bytes = bytes)) { _, _ ->
                    throw IOException("Wrong app package or signing certificate")
                }.download(release) {}
            }
            assertTrue(fixture.directory.listFiles().orEmpty().isEmpty())
        }
    }

    @Test
    fun mismatchingContentLengthAndHttpFailureCloseConnectionWithoutPartialApk() = runTest {
        for (connection in listOf(
            FakeConnection(url, bytes = bytes, reportedLength = bytes.size + 1L),
            FakeConnection(url, status = 404, bytes = bytes)
        )) {
            fixture().use { fixture ->
                expectFailure { fixture.downloader(connection).download(release) {} }
                assertTrue(connection.disconnected)
                assertFalse(connection.bodyRequested)
                assertTrue(fixture.directory.listFiles().orEmpty().isEmpty())
            }
        }
    }

    @Test
    fun followsHttpsAssetRedirectWithoutLeakingAnOpenConnection() = runTest {
        fixture().use { fixture ->
            val assetUrl = "https://release-assets.githubusercontent.com/github-production-release-asset/asset?signature=test"
            val first = FakeConnection(url, status = 302, location = assetUrl)
            val final = FakeConnection(assetUrl, bytes = bytes)
            val requested = mutableListOf<String>()
            val downloader = VerifiedApkDownloader(
                fixture.directory,
                verifyPackage = { _, _ -> },
                connectionFactory = { requested += it.toString(); if (it.toString() == url) first else final },
                ioDispatcher = Dispatchers.Unconfined
            )

            val apk = downloader.download(release) {}

            assertTrue(apk.exists())
            assertEquals(listOf(url, assetUrl), requested)
            assertTrue(first.disconnected)
            assertTrue(final.disconnected)
        }
    }

    @Test
    fun rejectsInsecureRedirectsAndBoundsRedirectLoops() = runTest {
        for (location in listOf("http://example.com/update.apk", url)) {
            fixture().use { fixture ->
                var requests = 0
                val connections = mutableListOf<FakeConnection>()
                val downloader = VerifiedApkDownloader(
                    fixture.directory,
                    verifyPackage = { _, _ -> },
                    connectionFactory = {
                        requests++
                        FakeConnection(it.toString(), status = 302, location = location).also(connections::add)
                    },
                    ioDispatcher = Dispatchers.Unconfined
                )
                expectFailure { downloader.download(release) {} }
                assertTrue(requests <= 6)
                assertTrue(connections.all { it.disconnected })
                assertTrue(fixture.directory.listFiles().orEmpty().isEmpty())
            }
        }
    }

    @Test
    fun rejectsForeignRepositoryAndInvalidSizeBeforeNetworkRequest() = runTest {
        val invalid = listOf(
            release.copy(apk = release.apk.copy(url = url.replace("github.com", "evil.example"))),
            release.copy(apk = release.apk.copy(url = url.replace("mightycoco", "other"))),
            release.copy(apk = release.apk.copy(url = url.replace("https:", "http:"))),
            release.copy(apk = release.apk.copy(sizeBytes = 201L * 1024 * 1024)),
            release.copy(apk = release.apk.copy(sizeBytes = 0)),
            release.copy(tagName = "v0.3.0"),
            release.copy(apk = release.apk.copy(sha256 = "invalid"))
        )
        fixture().use { fixture ->
            val downloader = VerifiedApkDownloader(
                fixture.directory,
                verifyPackage = { _, _ -> },
                connectionFactory = { throw AssertionError("Must reject metadata before network I/O") },
                ioDispatcher = Dispatchers.Unconfined
            )
            for (selected in invalid) expectFailure { downloader.download(selected) {} }
            assertTrue(fixture.directory.listFiles().orEmpty().isEmpty())
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun elapsedDownloadDeadlineIsRetryableAndCleansPartialFile() = runTest {
        fixture().use { fixture ->
            val connection = FakeConnection(url, bytes = bytes, body = object : ByteArrayInputStream(bytes) {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    testScheduler.advanceTimeBy(5 * 60_000L + 1)
                    return super.read(buffer, offset, length)
                }
            })
            val downloader = VerifiedApkDownloader(fixture.directory, { _, _ -> }, { connection },
                StandardTestDispatcher(testScheduler))
            try {
                downloader.download(release) {}
                throw AssertionError("Expected the download deadline to fail")
            } catch (error: IOException) {
                assertTrue(error.message.orEmpty().contains("timed out"))
                assertTrue(fixture.directory.listFiles().orEmpty().isEmpty())
                assertTrue(connection.disconnected)
            }
        }
    }

    @Test
    fun cancellationCleansPartialFileAndPreservesExistingVerifiedApk() = runTest {
        fixture().use { fixture ->
            val previous = File(fixture.directory, "local-music-v0.2.0.apk").apply { writeText("Existing verified APK") }
            val connection = FakeConnection(url, bytes = bytes, body = object : InputStream() {
                override fun read(): Int = throw CancellationException("Cancelled")
            })
            try {
                fixture.downloader(connection).download(release) {}
                throw AssertionError("Expected cancellation")
            } catch (_: CancellationException) {
                assertEquals("Existing verified APK", previous.readText())
                assertTrue(connection.disconnected)
                assertEquals(listOf(previous), fixture.directory.listFiles().orEmpty().toList())
            }
        }
    }

    private suspend fun expectFailure(block: suspend () -> Unit) {
        try {
            block()
            throw AssertionError("Expected invalid APK download to fail")
        } catch (_: IOException) {
            // Expected failure; assertions at the call site also check resource cleanup.
        }
    }

    private fun fixture() = Fixture(Files.createTempDirectory("local-music-apk-test-").toFile())

    private class Fixture(val directory: File) : AutoCloseable {
        fun downloader(connection: FakeConnection, verify: (File, AppRelease) -> Unit = { _, _ -> }) =
            VerifiedApkDownloader(directory, verify, { connection }, Dispatchers.Unconfined)

        override fun close() {
            directory.listFiles().orEmpty().forEach { it.delete() }
            directory.delete()
        }
    }

    private class FakeConnection(
        url: String,
        private val status: Int = 200,
        private val bytes: ByteArray = byteArrayOf(),
        private val reportedLength: Long = bytes.size.toLong(),
        private val location: String? = null,
        private val body: InputStream = ByteArrayInputStream(bytes)
    ) : HttpURLConnection(URL(url)) {
        var disconnected = false
        var bodyRequested = false
        override fun connect() = Unit
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getContentLengthLong() = reportedLength
        override fun getHeaderField(name: String?): String? = if (name == "Location") location else null
        override fun getInputStream(): InputStream { bodyRequested = true; return body }
    }

    private fun sha256(value: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(value).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
