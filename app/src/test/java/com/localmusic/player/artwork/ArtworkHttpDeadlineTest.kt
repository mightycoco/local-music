package com.localmusic.player.artwork

import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class ArtworkHttpDeadlineTest {
    @Test
    fun totalDeadlineStopsSlowArtworkResponseAndDisconnects() {
        var now = 0L
        var disconnected = false
        val connection = object : HttpURLConnection(URL("https://example.org/art")) {
            override fun connect() = Unit
            override fun disconnect() { disconnected = true }
            override fun usingProxy() = false
            override fun getResponseCode() = 200
            override fun getContentLengthLong() = -1L
            override fun getInputStream() = object : ByteArrayInputStream(byteArrayOf(1, 2, 3)) {
                override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                    now = 31_000_000_000L
                    return super.read(bytes, offset, length)
                }
            }
        }
        val transport = UrlConnectionArtworkHttpTransport({ connection }, { now }, ArtworkRequestRateLimiter(0))
        assertNull(transport.get("https://example.org/art"))
        assertTrue(disconnected)
    }
}
