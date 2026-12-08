package com.localmusic.player.updates

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

interface ApkDownloader {
    suspend fun download(release: AppRelease, onProgress: (Int?) -> Unit): File
}

/** Bounded, testable transfer; Android package/signature verification runs before promotion. */
internal class VerifiedApkDownloader(
    private val directory: File,
    private val verifyPackage: (File, AppRelease) -> Unit,
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ApkDownloader {
    private val mutex = Mutex()

    override suspend fun download(release: AppRelease, onProgress: (Int?) -> Unit): File =
        withContext(ioDispatcher) {
            mutex.withLock {
                withTimeoutOrNull(DOWNLOAD_TIMEOUT_MILLIS) { transfer(release, onProgress) }
                    ?: throw IOException("The APK download timed out. Try again.")
            }
        }

    private suspend fun transfer(release: AppRelease, onProgress: (Int?) -> Unit): File {
        val version = StableVersion.parse(release.versionName)
            ?: throw IOException("The release version is invalid.")
        if (StableVersion.parse(release.tagName) != version) throw IOException("The release tag does not match its version.")
        val uri = runCatching { URI(release.apk.url) }.getOrNull()
        val expectedPath = "/mightycoco/local-music/releases/download/${release.tagName}/local-music-v$version.apk"
        if (uri == null || uri.scheme != "https" || uri.host != "github.com" ||
            uri.port !in setOf(-1, 443) || uri.userInfo != null || uri.query != null ||
            uri.fragment != null || uri.path != expectedPath
        ) throw IOException("The APK download is not from the Local Music release repository.")
        if (release.apk.sizeBytes !in 1..MAX_APK_BYTES) throw IOException("The APK size is invalid or too large.")
        if (release.apk.sha256 != null && !Regex("[0-9a-fA-F]{64}").matches(release.apk.sha256)) {
            throw IOException("The APK checksum is invalid.")
        }
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Could not create the update download folder.")
        val destination = File(directory, "local-music-v$version.apk")
        // Retain the APK suffix for Android package parsers while the name remains
        // distinct from a verified, installable release file.
        val temporary = File.createTempFile("download-", ".part.apk", directory)
        try {
            onProgress(0)
            var url = uri.toURL()
            var redirects = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val connection = connectionFactory(url)
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = CONNECT_TIMEOUT_MILLIS
                    connection.readTimeout = READ_TIMEOUT_MILLIS
                    connection.requestMethod = "GET"
                    connection.setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream")
                    connection.setRequestProperty("Accept-Encoding", "identity")
                    connection.setRequestProperty("User-Agent", "LocalMusic-Android-Updater")
                    val status = connection.responseCode
                    if (status in REDIRECT_CODES) {
                        if (++redirects > MAX_REDIRECTS) throw IOException("The APK download redirected too many times.")
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("The APK download returned an invalid redirect.")
                        val next = URL(url, location)
                        if (next.protocol != "https" || next.userInfo != null || next.port !in setOf(-1, 443)) {
                            throw IOException("The APK download redirected to an insecure address.")
                        }
                        url = next
                        continue
                    }
                    if (status != HttpURLConnection.HTTP_OK) throw IOException("Could not download the APK (HTTP $status). Try again.")
                    val contentLength = connection.contentLengthLong
                    if (contentLength > 0 && contentLength != release.apk.sizeBytes) {
                        throw IOException("The APK download size does not match the release.")
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var total = 0L
                    var lastProgress = 0
                    connection.inputStream.use { input ->
                        temporary.outputStream().buffered().use { output ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > release.apk.sizeBytes || total > MAX_APK_BYTES) {
                                    throw IOException("The APK download is larger than expected.")
                                }
                                output.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                                val progress = (total * 100 / release.apk.sizeBytes).toInt().coerceAtMost(99)
                                if (progress != lastProgress) {
                                    onProgress(progress)
                                    lastProgress = progress
                                }
                            }
                        }
                    }
                    if (total != release.apk.sizeBytes) throw IOException("The APK download was incomplete. Try again.")
                    val checksum = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    if (release.apk.sha256 != null && !checksum.equals(release.apk.sha256, ignoreCase = true)) {
                        throw IOException("The APK checksum does not match the release. Try checking for updates again.")
                    }
                    currentCoroutineContext().ensureActive()
                    verifyPackage(temporary, release)
                    currentCoroutineContext().ensureActive()
                    // Android's rename is atomic on this cache directory's filesystem.
                    if (!temporary.renameTo(destination)) {
                        throw IOException("Could not save the downloaded update. Try again.")
                    }
                    // Keep only the returned verified APK; never delete an older download
                    // until its replacement has passed every validation check.
                    directory.listFiles().orEmpty().filter {
                        it != destination && it.isFile && OWNED_APK_NAME.matches(it.name)
                    }.forEach { it.delete() }
                    onProgress(100)
                    return destination
                } finally {
                    connection.disconnect()
                }
            }
        } finally {
            temporary.delete()
        }
    }

    private companion object {
        const val MAX_APK_BYTES = 200L * 1024 * 1024
        const val CONNECT_TIMEOUT_MILLIS = 15_000
        const val READ_TIMEOUT_MILLIS = 30_000
        const val DOWNLOAD_TIMEOUT_MILLIS = 5 * 60_000L
        const val MAX_REDIRECTS = 5
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val OWNED_APK_NAME = Regex("local-music-v[0-9]+\\.[0-9]+\\.[0-9]+\\.apk")
    }
}
