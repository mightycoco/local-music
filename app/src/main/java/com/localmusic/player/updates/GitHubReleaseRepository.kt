package com.localmusic.player.updates

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Public GitHub release metadata; no access token or account is needed. */
class GitHubReleaseRepository(
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ReleaseRepository {
    override suspend fun latestRelease(): AppRelease? = withContext(ioDispatcher) {
        try {
            downloadRelease()
        } catch (error: ReleaseCheckException) {
            throw error
        } catch (error: SocketTimeoutException) {
            throw ReleaseCheckException("Checking for updates timed out. Try again.", error)
        } catch (error: IOException) {
            throw ReleaseCheckException("Could not reach GitHub. Check your connection and try again.", error)
        }
    }

    private suspend fun downloadRelease(): AppRelease? {
        val connection = connectionFactory(URL(LATEST_RELEASE_URL))
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "LocalMusic-Android")
            val started = System.nanoTime()
            currentCoroutineContext().ensureActive()
            connection.connect()
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND -> return null
                403, 429 -> {
                    val rateLimited = code == 429 || connection.getHeaderField("X-RateLimit-Remaining") == "0"
                    throw ReleaseCheckException(
                        if (rateLimited) "GitHub's update-check limit was reached. Try again later."
                        else "GitHub refused the update check. Try again later."
                    )
                }
                else -> throw ReleaseCheckException("GitHub update check failed (HTTP $code). Try again later.")
            }
            if (connection.contentLengthLong > MAX_RESPONSE_BYTES) {
                throw ReleaseCheckException("GitHub returned an unexpectedly large release response.")
            }
            val content = connection.inputStream.use { input ->
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (System.nanoTime() - started > 30_000_000_000L) throw SocketTimeoutException()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (bytes.size() + count > MAX_RESPONSE_BYTES) {
                        throw ReleaseCheckException("GitHub returned an unexpectedly large release response.")
                    }
                    bytes.write(buffer, 0, count)
                }
                bytes.toString(Charsets.UTF_8.name())
            }
            parseGitHubRelease(content)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/mightycoco/local-music/releases/latest"
        internal const val MAX_RESPONSE_BYTES = 1_048_576
        internal const val MAX_APK_BYTES = 200L * 1024 * 1024
    }
}

class ReleaseCheckException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Kept independent of Android and transport so release eligibility is testable. */
internal fun parseGitHubRelease(content: String): AppRelease {
    val release = try {
        Json.parseToJsonElement(content) as? JsonObject
    } catch (error: IllegalArgumentException) {
        throw ReleaseCheckException("GitHub returned invalid release information.", error)
    } ?: throw ReleaseCheckException("GitHub returned invalid release information.")

    fun invalid(): Nothing = throw ReleaseCheckException("GitHub returned incomplete release information.")
    if ((release["draft"] as? JsonPrimitive)?.booleanOrNull != false ||
        (release["prerelease"] as? JsonPrimitive)?.booleanOrNull != false
    ) {
        throw ReleaseCheckException("The latest release is not a published stable version.")
    }
    val tag = release.string("tag_name") ?: invalid()
    val version = StableVersion.parse(tag)
        ?: throw ReleaseCheckException("The latest release has an unsupported version number.")
    val page = release.string("html_url") ?: invalid()
    if (!isRepositoryUrl(page, "/mightycoco/local-music/releases/tag/$tag")) invalid()
    val expectedName = "local-music-v$version.apk"
    val assets = release["assets"] as? JsonArray ?: invalid()
    val matchingAssets = assets.mapNotNull { it as? JsonObject }.filter { it.string("name") == expectedName }
    if (matchingAssets.size != 1) {
        throw ReleaseCheckException("Release v$version does not have an installable Local Music APK yet.")
    }
    val asset = matchingAssets.single()
    if (asset.string("state") != "uploaded") {
        throw ReleaseCheckException("The APK for v$version is not ready to download yet.")
    }
    val downloadUrl = asset.string("browser_download_url") ?: invalid()
    if (!isRepositoryUrl(downloadUrl, "/mightycoco/local-music/releases/download/$tag/$expectedName")) {
        throw ReleaseCheckException("The release APK has an unexpected download address.")
    }
    val size = (asset["size"] as? JsonPrimitive)?.longOrNull ?: invalid()
    if (size !in 1..GitHubReleaseRepository.MAX_APK_BYTES) {
        throw ReleaseCheckException("The release APK has an unsupported file size.")
    }
    val digestElement = asset["digest"]
    val sha256 = if (digestElement == null || digestElement == JsonNull) null else {
        val digest = (digestElement as? JsonPrimitive)?.contentOrNull ?: invalid()
        if (!Regex("^sha256:[0-9a-fA-F]{64}$").matches(digest)) {
            throw ReleaseCheckException("The release APK has an invalid checksum.")
        }
        digest.substringAfter(':').lowercase()
    }
    return AppRelease(
        versionName = version.toString(),
        tagName = tag,
        notes = release.string("body").orEmpty(),
        pageUrl = page,
        apk = ReleaseApk(url = downloadUrl, sizeBytes = size, sha256 = sha256)
    )
}

private fun JsonObject.string(name: String): String? =
    (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun isRepositoryUrl(value: String, expectedPath: String): Boolean =
    runCatching {
        val uri = URI(value)
        uri.scheme.equals("https", ignoreCase = true) && uri.host.equals("github.com", ignoreCase = true) &&
            uri.port in setOf(-1, 443) && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
            uri.path == expectedPath
    }.getOrDefault(false)
