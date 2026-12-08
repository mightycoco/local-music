package com.localmusic.player.artwork

import com.localmusic.player.domain.model.Song
import java.io.ByteArrayOutputStream
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Downloads artwork metadata only after local artwork sources have been exhausted. */
interface ExternalArtworkProvider {
    fun artworkFor(song: Song): ByteArray?
}

/** MusicBrainz release search with Cover Art Archive downloads and an artist-release fallback. */
class MusicBrainzCoverArtProvider(
        private val transport: ArtworkHttpTransport = UrlConnectionArtworkHttpTransport()
) : ExternalArtworkProvider {
    override fun artworkFor(song: Song): ByteArray? {
        if (song.artist.isUnknown() || song.album.isUnknown()) return null

        releaseId("release:\"${song.album}\" AND artist:\"${song.artist}\"")
                ?.let(::coverArtForRelease)
                ?.let {
                    return it
                }

        return releaseId("artist:\"${song.artist}\" AND primarytype:album")
                ?.let(::coverArtForRelease)
    }

    private fun releaseId(query: String): String? {
        val encodedQuery = URLEncoder.encode(query, Charsets.UTF_8.name())
        val response =
                transport.get(
                        "https://musicbrainz.org/ws/2/release?fmt=json&limit=1&query=$encodedQuery"
                )
                        ?: return null
        return RELEASE_ID_PATTERN
                .find(response.toString(Charsets.UTF_8))
                ?.groupValues
                ?.getOrNull(1)
                ?.takeIf { it.isNotBlank() }
    }

    private fun coverArtForRelease(releaseId: String): ByteArray? =
            transport.get("https://coverartarchive.org/release/$releaseId/front-250")

    private fun String.isUnknown(): Boolean = isBlank() || startsWith("Unknown", ignoreCase = true)

    private companion object {
        val RELEASE_ID_PATTERN = Regex("\\\"id\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"")
    }
}

interface ArtworkHttpTransport {
    fun get(url: String): ByteArray?
}

class UrlConnectionArtworkHttpTransport(
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val monotonicClockNanos: () -> Long = System::nanoTime,
    private val limiter: ArtworkRequestRateLimiter = rateLimiter
) : ArtworkHttpTransport {
    override fun get(url: String): ByteArray? {
        val deadline = monotonicClockNanos() + 30_000_000_000L
        fun remainingTimeout(maximum: Int): Int {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Artwork request cancelled")
            val remaining = (deadline - monotonicClockNanos()) / 1_000_000
            if (remaining <= 0) throw SocketTimeoutException("Artwork request timed out")
            return minOf(maximum.toLong(), remaining).toInt().coerceAtLeast(1)
        }
        limiter.awaitTurn()
        val connection =
                connectionFactory(URL(url)).apply {
                    connectTimeout = remainingTimeout(10_000)
                    readTimeout = remainingTimeout(15_000)
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "LocalMusic/0.1.0 (local artwork lookup)")
                    setRequestProperty("Accept", "application/json, image/*")
                }
        return try {
            if (connection.responseCode !in 200..299 ||
                            connection.contentLengthLong > MAX_RESPONSE_BYTES
            ) {
                null
            } else {
                connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream(DEFAULT_BUFFER_SIZE)
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0
                    while (true) {
                        connection.readTimeout = remainingTimeout(15_000)
                        val read = input.read(buffer)
                        remainingTimeout(15_000)
                        if (read < 0) break
                        total += read
                        if (total > MAX_RESPONSE_BYTES) return null
                        output.write(buffer, 0, read)
                    }
                    output.toByteArray()
                }
            }
        } catch (error: Exception) {
            if (Thread.currentThread().isInterrupted) throw error
            null
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        val rateLimiter = ArtworkRequestRateLimiter()
        const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
    }
}

class ArtworkRequestRateLimiter(
        private val minimumIntervalMillis: Long = 1_100L,
        private val clock: () -> Long = System::currentTimeMillis,
        private val sleep: (Long) -> Unit = Thread::sleep
) {
    private var lastRequestMillis = Long.MIN_VALUE

    @Synchronized
    fun awaitTurn() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Artwork request cancelled")
        val elapsed = clock() - lastRequestMillis
        if (lastRequestMillis != Long.MIN_VALUE && elapsed < minimumIntervalMillis) {
            sleep(minimumIntervalMillis - elapsed)
        }
        lastRequestMillis = clock()
    }
}
