package com.localmusic.player.data.stream

import com.localmusic.player.domain.model.StreamStation
import com.localmusic.player.domain.repository.StreamSourceResolver
import com.localmusic.player.playlist.M3uPlaylistCodec
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bounded HTTP(S) resolver for direct stations and extended M3U resources. */
class HttpStreamSourceResolver(
    private val playlistCodec: M3uPlaylistCodec = M3uPlaylistCodec(),
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val monotonicClockNanos: () -> Long = System::nanoTime
) : StreamSourceResolver {
    override suspend fun resolve(sourceUrl: String): List<StreamStation> =
        withContext(ioDispatcher) {
            val normalizedUrl = validateHttpUrl(sourceUrl)
            if (!isM3uUrl(normalizedUrl)) return@withContext listOf(directStation(normalizedUrl))

            val content = downloadPlaylist(normalizedUrl)
            playlistCodec.parse("Remote stream source", content).entries
                .asSequence()
                .filter { entry -> isHttpUrl(entry.uri) }
                .map { entry ->
                    StreamStation(
                        title = entry.title.ifBlank { hostName(entry.uri) },
                        artist = entry.artist.ifBlank { "Online radio" },
                        durationSeconds = entry.durationSeconds,
                        uri = normalizeHttpUrl(entry.uri)
                    )
                }
                .distinctBy(StreamStation::uri)
                .toList()
                .ifEmpty { throw IllegalArgumentException("The M3U source contains no HTTP or HTTPS streams") }
        }

    private suspend fun downloadPlaylist(url: String): String {
        val deadline = monotonicClockNanos() + TOTAL_TIMEOUT_MILLIS * 1_000_000
        fun remainingTimeout(maximum: Int): Int {
            val remaining = (deadline - monotonicClockNanos()) / 1_000_000
            if (remaining <= 0) throw SocketTimeoutException("Downloading the playlist timed out")
            return minOf(maximum.toLong(), remaining).toInt().coerceAtLeast(1)
        }
        var nextUrl = URL(url)
        var redirects = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val connection = connectionFactory(nextUrl)
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = remainingTimeout(CONNECT_TIMEOUT_MILLIS)
                connection.readTimeout = remainingTimeout(READ_TIMEOUT_MILLIS)
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "audio/x-mpegurl, audio/mpegurl, application/vnd.apple.mpegurl, text/plain")
                connection.connect()
                val status = connection.responseCode
                currentCoroutineContext().ensureActive()
                remainingTimeout(READ_TIMEOUT_MILLIS)
                if (status in setOf(301, 302, 303, 307, 308)) {
                    if (++redirects > 5) throw IOException("The playlist redirected too many times")
                    val location = connection.getHeaderField("Location") ?: throw IOException("Invalid playlist redirect")
                    val redirected = URL(nextUrl, location)
                    require(isHttpUrl(redirected.toString())) { "Invalid playlist redirect address" }
                    if (nextUrl.protocol == "https" && redirected.protocol != "https") throw IOException("Insecure playlist redirect")
                    nextUrl = redirected
                    continue
                }
                if (status !in 200..299) throw IOException("Unable to download M3U source (HTTP $status)")
                return BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                    val content = StringBuilder()
                    val buffer = CharArray(4096)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        connection.readTimeout = remainingTimeout(READ_TIMEOUT_MILLIS)
                        val count = reader.read(buffer)
                        currentCoroutineContext().ensureActive()
                        remainingTimeout(READ_TIMEOUT_MILLIS)
                        if (count < 0) break
                        if (content.length + count > MAX_PLAYLIST_CHARACTERS) throw IOException("The playlist is too large")
                        content.append(buffer, 0, count)
                    }
                    content.toString()
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun directStation(url: String) =
        StreamStation(
            title = hostName(url),
            artist = "Online radio",
            durationSeconds = -1L,
            uri = url
        )

    private fun validateHttpUrl(value: String): String {
        val normalized = normalizeHttpUrl(value)
        require(isHttpUrl(normalized)) { "Enter an HTTP or HTTPS stream URL" }
        return normalized
    }

    private fun normalizeHttpUrl(value: String): String = URI(value.trim()).normalize().toString()

    private fun isHttpUrl(value: String): Boolean =
        runCatching { URI(value).scheme?.lowercase() in HTTP_SCHEMES && !URI(value).host.isNullOrBlank() }
            .getOrDefault(false)

    private fun isM3uUrl(url: String): Boolean =
        URI(url).path?.substringAfterLast('.', "")?.lowercase() in M3U_EXTENSIONS

    private fun hostName(url: String): String = URI(url).host ?: "Online stream"

    private companion object {
        val HTTP_SCHEMES = setOf("http", "https")
        val M3U_EXTENSIONS = setOf("m3u", "m3u8")
        const val TOTAL_TIMEOUT_MILLIS = 30_000L
        const val CONNECT_TIMEOUT_MILLIS = 10_000
        const val READ_TIMEOUT_MILLIS = 15_000
        const val MAX_PLAYLIST_CHARACTERS = 1_000_000
    }
}