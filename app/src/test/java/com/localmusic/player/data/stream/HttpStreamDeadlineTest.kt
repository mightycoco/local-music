package com.localmusic.player.data.stream

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

class HttpStreamDeadlineTest {
    @Test
    fun slowResponsesHitTotalDeadlineAndDisconnect() = runTest {
        var now = 0L
        val connection = Connection(object : ByteArrayInputStream("https://radio.example/live\n".toByteArray()) {
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                now = 31_000_000_000L
                return super.read(bytes, offset, length)
            }
        })
        val resolver = HttpStreamSourceResolver(connectionFactory = { connection },
            ioDispatcher = Dispatchers.Unconfined, monotonicClockNanos = { now })
        try {
            resolver.resolve("https://radio.example/list.m3u")
            fail("Expected total deadline")
        } catch (_: SocketTimeoutException) { }
        assertTrue(connection.disconnected)
    }

    @Test
    fun oversizedPlaylistIsRejectedRatherThanPartiallyImported() = runTest {
        val connection = Connection(ByteArrayInputStream(ByteArray(1_000_001) { 'x'.code.toByte() }))
        try {
            HttpStreamSourceResolver(connectionFactory = { connection }, ioDispatcher = Dispatchers.Unconfined)
                .resolve("https://radio.example/list.m3u")
            fail("Expected size rejection")
        } catch (error: IOException) { assertTrue(error.message!!.contains("too large")) }
        assertTrue(connection.disconnected)
    }

    @Test
    fun cancellationStopsReadingAndDisconnects() = runTest {
        val job = Job()
        val connection = Connection(object : ByteArrayInputStream("https://radio.example/live\n".toByteArray()) {
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                job.cancel()
                return super.read(bytes, offset, length)
            }
        })
        try {
            withContext(job) {
                HttpStreamSourceResolver(connectionFactory = { connection }, ioDispatcher = Dispatchers.Unconfined)
                    .resolve("https://radio.example/list.m3u")
            }
            fail("Expected cancellation")
        } catch (_: CancellationException) { }
        assertTrue(connection.disconnected)
    }

    @Test
    fun httpsRedirectCannotDowngradeToHttp() = runTest {
        val connection = Connection(ByteArrayInputStream(byteArrayOf()), 302, "http://radio.example/list.m3u")
        try {
            HttpStreamSourceResolver(connectionFactory = { connection }, ioDispatcher = Dispatchers.Unconfined)
                .resolve("https://radio.example/list.m3u")
            fail("Expected insecure redirect rejection")
        } catch (error: IOException) { assertTrue(error.message!!.contains("Insecure")) }
        assertTrue(connection.disconnected)
    }

    private class Connection(private val data: InputStream, private val status: Int = 200,
        private val location: String? = null) : HttpURLConnection(URL("https://radio.example/list.m3u")) {
        var disconnected = false
        override fun connect() = Unit
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getInputStream() = data
        override fun getHeaderField(name: String?) = if (name == "Location") location else null
    }
}
