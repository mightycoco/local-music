package com.localmusic.player.updates

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseRepositoryTest {
    @Test
    fun readsReleaseAndExpectedApkWithOptionalChecksum() {
        val parsed = parseGitHubRelease(release(asset = asset(digest = "sha256:${"A".repeat(64)}")).toString())

        assertEquals("0.2.0", parsed.versionName)
        assertEquals("v0.2.0", parsed.tagName)
        assertEquals("## Changes\n\n- Improved Cast playback", parsed.notes)
        assertEquals(PAGE_URL, parsed.pageUrl)
        assertEquals(DOWNLOAD_URL, parsed.apk.url)
        assertEquals(4_000_000L, parsed.apk.sizeBytes)
        assertEquals("a".repeat(64), parsed.apk.sha256)
        assertNull(parseGitHubRelease(release().toString()).apk.sha256)
    }

    @Test
    fun ignoresOtherAssetsWhenExpectedApkIsPresent() {
        val json = release().toMutableMap().apply {
            put("assets", JsonArray(listOf(asset(name = "source.zip"), asset(), asset(name = "app-debug.apk"))))
        }
        assertEquals(DOWNLOAD_URL, parseGitHubRelease(JsonObject(json).toString()).apk.url)
    }

    @Test
    fun missingAmbiguousAndUnfinishedApksAreNotReportedAsUpToDate() {
        val missing = release().toMutableMap().apply { put("assets", JsonArray(listOf(asset(name = "app-debug.apk")))) }
        val ambiguous = release().toMutableMap().apply { put("assets", JsonArray(listOf(asset(), asset()))) }
        for (json in listOf(JsonObject(missing), JsonObject(ambiguous), release(asset = asset(state = "new")))) {
            val error = assertThrows(ReleaseCheckException::class.java) { parseGitHubRelease(json.toString()) }
            assertTrue(error.message.orEmpty().contains("APK"))
        }
    }

    @Test
    fun rejectsDraftsPrereleasesAndUnsupportedVersionTags() {
        for (json in listOf(release(draft = true), release(prerelease = true), release(tag = "v0.2.0-rc.1"))) {
            assertThrows(ReleaseCheckException::class.java) { parseGitHubRelease(json.toString()) }
        }
    }

    @Test
    fun acceptsEncodedPathComponentsButRejectsOtherDownloadOriginsAndPaths() {
        assertEquals(
            DOWNLOAD_URL.replace("v0.2.0/", "%760.2.0/"),
            parseGitHubRelease(release(asset = asset(url = DOWNLOAD_URL.replace("v0.2.0/", "%760.2.0/"))).toString()).apk.url
        )
        listOf(
            DOWNLOAD_URL.replace("https://", "http://"),
            DOWNLOAD_URL.replace("github.com/", "github.com.evil.example/"),
            DOWNLOAD_URL.replace("github.com/", "github.com@evil.example/"),
            DOWNLOAD_URL.replace("github.com/", "user@github.com/"),
            DOWNLOAD_URL.replace("github.com/", "github.com:8443/"),
            DOWNLOAD_URL.replace("mightycoco/", "another-owner/"),
            DOWNLOAD_URL.replace("/v0.2.0/", "/v0.1.0/"),
            DOWNLOAD_URL.replace(".apk", "-debug.apk"),
            "$DOWNLOAD_URL?redirect=other", "$DOWNLOAD_URL#other"
        ).forEach { url ->
            assertThrows(url, ReleaseCheckException::class.java) { parseGitHubRelease(release(asset = asset(url = url)).toString()) }
        }
    }

    @Test
    fun rejectsInvalidPageLocationAndApkSize() {
        assertThrows(ReleaseCheckException::class.java) {
            parseGitHubRelease(JsonObject(release() + ("html_url" to JsonPrimitive("https://example.com"))).toString())
        }
        for (size in listOf(0L, -1L, GitHubReleaseRepository.MAX_APK_BYTES + 1)) {
            assertThrows(ReleaseCheckException::class.java) { parseGitHubRelease(release(asset = asset(size = size)).toString()) }
        }
    }

    @Test
    fun missingChecksumIsAllowedButMalformedChecksumIsRejected() {
        assertNull(parseGitHubRelease(release(asset = asset(digest = null)).toString()).apk.sha256)
        val withoutDigest = JsonObject(asset().filterKeys { it != "digest" })
        assertNull(parseGitHubRelease(release(asset = withoutDigest).toString()).apk.sha256)
        for (digest in listOf("", "sha256:1234", "sha256:${"z".repeat(64)}", "sha1:${"a".repeat(40)}")) {
            assertThrows(ReleaseCheckException::class.java) { parseGitHubRelease(release(asset = asset(digest = digest)).toString()) }
        }
    }

    @Test
    fun malformedMetadataHasReadableError() {
        for (content in listOf("<html>error</html>", "[]", "null", "{}", "{bad json}")) {
            val failure = assertThrows(ReleaseCheckException::class.java) { parseGitHubRelease(content) }
            assertTrue(failure.message.orEmpty().isNotBlank())
        }
    }

    @Test
    fun transportUsesPublicApiAndReleasesResources() = runTest {
        val connection = FakeConnection(200, release().toString().toByteArray())
        var requestedUrl: URL? = null
        val repository = GitHubReleaseRepository(
            connectionFactory = { url -> requestedUrl = url; connection },
            ioDispatcher = Dispatchers.Unconfined
        )

        assertEquals("0.2.0", repository.latestRelease()?.versionName)
        assertEquals(GitHubReleaseRepository.LATEST_RELEASE_URL, requestedUrl.toString())
        assertFalse(connection.instanceFollowRedirects)
        assertTrue(connection.connectTimeout > 0)
        assertTrue(connection.readTimeout > 0)
        assertEquals("application/vnd.github+json", connection.getRequestProperty("Accept"))
        assertNull(connection.getRequestProperty("Authorization"))
        assertTrue(connection.disconnected)
        assertTrue(connection.streamClosed)
    }

    @Test
    fun noPublishedReleaseReturnsNullWithoutReadingBody() = runTest {
        val connection = FakeConnection(404, "not found".toByteArray())
        assertNull(repository(connection).latestRelease())
        assertFalse(connection.streamOpened)
        assertTrue(connection.disconnected)
    }

    @Test
    fun rateLimitsAndHttpFailuresAreVisibleAndNotFollowed() = runTest {
        for (code in listOf(403, 429, 302, 503)) {
            val connection = FakeConnection(code, "unused".toByteArray(), rateRemaining = "0")
            val failure = failure { repository(connection).latestRelease() }
            assertTrue(failure.message.orEmpty().contains(if (code == 403 || code == 429) "limit" else "HTTP $code"))
            assertFalse(connection.streamOpened)
            assertTrue(connection.disconnected)
        }
    }

    @Test
    fun rejectsOversizedDeclaredAndChunkedResponses() = runTest {
        val declared = FakeConnection(200, ByteArray(0), declaredLength = GitHubReleaseRepository.MAX_RESPONSE_BYTES + 1L)
        assertTrue(failure { repository(declared).latestRelease() }.message.orEmpty().contains("large"))
        assertFalse(declared.streamOpened)
        assertTrue(declared.disconnected)

        val chunked = FakeConnection(200, ByteArray(GitHubReleaseRepository.MAX_RESPONSE_BYTES + 1) { ' '.code.toByte() })
        assertTrue(failure { repository(chunked).latestRelease() }.message.orEmpty().contains("large"))
        assertTrue(chunked.streamClosed)
        assertTrue(chunked.disconnected)
    }

    @Test
    fun connectionFailuresAndTimeoutsHaveReadableMessages() = runTest {
        val network = GitHubReleaseRepository(
            connectionFactory = { throw UnknownHostException("api.github.com") },
            ioDispatcher = Dispatchers.Unconfined
        )
        assertTrue(failure { network.latestRelease() }.message.orEmpty().contains("connection"))
        val timeout = GitHubReleaseRepository(
            connectionFactory = { throw SocketTimeoutException() },
            ioDispatcher = Dispatchers.Unconfined
        )
        assertTrue(failure { timeout.latestRelease() }.message.orEmpty().contains("timed out"))
    }

    private fun repository(connection: FakeConnection) = GitHubReleaseRepository(
        connectionFactory = { connection }, ioDispatcher = Dispatchers.Unconfined
    )

    private suspend fun failure(block: suspend () -> Any?): ReleaseCheckException {
        try {
            block()
            throw AssertionError("Expected update check failure")
        } catch (failure: ReleaseCheckException) {
            return failure
        }
    }

    private fun release(
        asset: JsonObject = asset(),
        draft: Boolean = false,
        prerelease: Boolean = false,
        tag: String = "v0.2.0"
    ) = buildJsonObject {
        put("tag_name", tag)
        put("draft", draft)
        put("prerelease", prerelease)
        put("html_url", PAGE_URL)
        put("body", "## Changes\n\n- Improved Cast playback")
        put("assets", JsonArray(listOf(asset)))
    }

    private fun asset(
        name: String = "local-music-v0.2.0.apk",
        url: String = DOWNLOAD_URL,
        size: Long = 4_000_000,
        state: String = "uploaded",
        digest: String? = null
    ) = buildJsonObject {
        put("name", name)
        put("browser_download_url", url)
        put("size", size)
        put("state", state)
        put("digest", digest?.let(::JsonPrimitive) ?: JsonNull)
    }

    private class FakeConnection(
        private val code: Int,
        private val body: ByteArray,
        private val declaredLength: Long = -1,
        private val rateRemaining: String? = null
    ) : HttpURLConnection(URL(GitHubReleaseRepository.LATEST_RELEASE_URL)) {
        var disconnected = false
        var streamOpened = false
        var streamClosed = false

        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() { disconnected = true }
        override fun getResponseCode() = code
        override fun getContentLengthLong() = declaredLength
        override fun getHeaderField(name: String): String? =
            if (name == "X-RateLimit-Remaining") rateRemaining else null
        override fun getInputStream(): InputStream {
            streamOpened = true
            return object : ByteArrayInputStream(body) {
                override fun close() { streamClosed = true; super.close() }
            }
        }
    }

    private companion object {
        const val PAGE_URL = "https://github.com/mightycoco/local-music/releases/tag/v0.2.0"
        const val DOWNLOAD_URL = "https://github.com/mightycoco/local-music/releases/download/v0.2.0/local-music-v0.2.0.apk"
    }
}
