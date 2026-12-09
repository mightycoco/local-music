package com.localmusic.player.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real renderer/session-facing behavior; no production microphone or recording permission. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class CrossfadePlayerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val files = mutableListOf<File>()
    private val engines = mutableListOf<ExoPlayer>()
    private var player: CrossfadePlayer? = null

    @After fun close() {
        main { player?.release(); player = null }
        files.forEach(File::delete)
    }

    @Test fun ownershipGatePreventsAllocationAndReleaseRetainsTheLogicalQueue() {
        val items = listOf(tone("one", 1_000), tone("two", 1_000))
        main {
            val logical = create()
            logical.setLocalPlaybackAllowed(false)
            logical.setMediaItems(items)
            logical.prepare()
            logical.play()
            assertTrue(engines.isEmpty())
            assertFalse(logical.playWhenReady)
            assertEquals(2, logical.mediaItemCount)
            logical.setLocalPlaybackAllowed(true)
            logical.play()
            assertEquals(1, engines.size)
            assertTrue(logical.stopAndReleaseEngines())
            assertEquals(Player.STATE_IDLE, logical.playbackState)
            assertEquals("one", logical.currentMediaItem?.mediaId)
            assertEquals(2, logical.mediaItemCount)
            assertFalse(logical.playWhenReady)
        }
    }

    @Test fun failedReleaseRemainsBlockedAfterEngineReferencesAndRouteGatesAreCleared() {
        val item = tone("one", 4_000)
        var delegate: ExoPlayer? = null
        var allocations = 0
        var releaseAttempts = 0
        try {
            main {
                val logical = CrossfadePlayer(Looper.getMainLooper(), {
                    allocations++
                    val native = ExoPlayer.Builder(context).setReleaseTimeoutMs(1_000).build()
                    delegate = native
                    Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, args ->
                        if (method.name == "release") {
                            releaseAttempts++
                            throw IllegalStateException("Injected playback-thread release failure")
                        }
                        method.invoke(native, *(args ?: emptyArray()))
                    } as ExoPlayer
                }).also { player = it }
                logical.setMediaItem(item)
                logical.prepare()
                assertFalse(logical.stopAndReleaseEngines())
                assertEquals(1, releaseAttempts)
                assertNotNull(logical.playerError)
                assertEquals(Player.STATE_IDLE, logical.playbackState)
                assertFalse("An empty engine list cannot erase a previous release failure", logical.stopAndReleaseEngines())
                logical.setLocalPlaybackAllowed(true)
                logical.setCrossfadeSuppressed(false)
                logical.updateSettings(true, 5)
                logical.setFocusSuppressed(false)
                logical.prepare()
                logical.play()
                assertEquals("No engine may be allocated after an unconfirmed release", 1, allocations)
                assertFalse(logical.playWhenReady)
                assertNotNull(logical.playerError)
                assertTrue(logical.playerError!!.message!!.contains("Restart the app"))
            }
        } finally {
            // The proxy intentionally withheld release; test cleanup owns the actual delegate.
            main { delegate?.release() }
        }
    }

    @Test fun failedStandbyReleaseStopsTheRemainingEngineAndCleanupStillReleasesIt() {
        val items = listOf(tone("one", 4_000), tone("two", 4_000))
        val delegates = mutableListOf<ExoPlayer>()
        val attemptedReleases = mutableListOf<Int>()
        try {
            main {
                val logical = CrossfadePlayer(Looper.getMainLooper(), {
                    val index = delegates.size
                    val native = ExoPlayer.Builder(context).setReleaseTimeoutMs(1_000).build()
                    delegates += native
                    Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, args ->
                        if (method.name == "release") {
                            attemptedReleases += index
                            if (index == 0) throw IllegalStateException("Injected outgoing release failure")
                        }
                        if (index == 0 && method.name in setOf("removeListener", "removeAnalyticsListener")) {
                            throw IllegalStateException("Injected listener cleanup failure")
                        }
                        method.invoke(native, *(args ?: emptyArray()))
                    } as ExoPlayer
                }).also { player = it }
                logical.updateSettings(true, 2)
                logical.setMediaItems(items)
                logical.play()
            }
            await { player!!.currentMediaItem?.mediaId == "two" && delegates.count { it.isPlaying } == 2 }
            main {
                player!!.updateSettings(false, 2)
                assertNotNull(player!!.playerError)
                assertFalse(player!!.playWhenReady)
                assertTrue("The healthy engine must also stop after a failed tail release", delegates.none { it.playWhenReady })
                assertFalse(player!!.stopAndReleaseEngines())
                assertEquals("Cleanup must continue after release and listener removal fail", listOf(0, 1), attemptedReleases)
                player!!.setLocalPlaybackAllowed(true)
                player!!.prepare()
                player!!.play()
                assertEquals(2, delegates.size)
                assertFalse(player!!.playWhenReady)
            }
        } finally {
            main { delegates.forEach { runCatching { it.release() } } }
        }
    }

    @Test fun disabledCrossfadeUsesOneNativeQueueAndKeepsShuffleOrder() {
        val items = (0..3).map { tone("track-$it", 700) }
        main {
            val logical = create()
            logical.setMediaItems(items)
            logical.shuffleModeEnabled = true
            logical.repeatMode = Player.REPEAT_MODE_ALL
            logical.prepare()
            assertEquals(engines.single().nextMediaItemIndex, logical.nextMediaItemIndex)
            logical.seekToNextMediaItem()
            assertEquals(engines.single().currentMediaItemIndex, logical.currentMediaItemIndex)
            logical.shuffleModeEnabled = false
            logical.repeatMode = Player.REPEAT_MODE_OFF
            logical.seekTo(0, 0)
            logical.play()
        }
        await { player!!.currentMediaItemIndex >= 1 }
        main { assertEquals(1, engines.size); assertEquals(4, player!!.mediaItemCount) }
    }

    @Test fun releasedQueueEditsRetainSelectedEntryAndItsPosition() {
        val items = listOf(tone("one", 1_000), tone("two", 1_000), tone("three", 1_000))
        main {
            val logical = create()
            logical.setMediaItems(items, 1, 250)
            logical.prepare()
            assertTrue(logical.stopAndReleaseEngines())
            logical.moveMediaItem(0, 2)
            assertEquals("two", logical.currentMediaItem?.mediaId)
            assertEquals(0, logical.currentMediaItemIndex)
            assertEquals(250L, logical.currentPosition)
            logical.removeMediaItem(1)
            assertEquals("two", logical.currentMediaItem?.mediaId)
            assertEquals(250L, logical.currentPosition)
            assertEquals(1, engines.size)
        }
    }

    @Test fun realOverlapPublishesIncomingOnceAndPausesBothEngines() {
        val items = listOf(tone("one", 4_000), tone("two", 4_000))
        val transitions = mutableListOf<String>()
        main {
            val logical = create()
            logical.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    mediaItem?.mediaId?.let(transitions::add)
                }
            })
            logical.updateSettings(true, 2)
            logical.setMediaItems(items)
            logical.prepare()
            logical.play()
        }
        await { player!!.currentMediaItem?.mediaId == "two" && engines.count { it.isPlaying } == 2 }
        var pausedVolumes = emptyList<Float>()
        var pausedPosition = 0L
        main {
            assertEquals(2, engines.size)
            assertTrue(player!!.currentPosition < 1_500)
            assertEquals(1f, engines.sumOf { it.volume.toDouble() }.toFloat(), 0.02f)
            player!!.volume = 0.4f
            player!!.setFocusMultiplier(0.5f)
            assertEquals(0.4f, player!!.volume, 0f)
            assertEquals(0.2f, engines.sumOf { it.volume.toDouble() }.toFloat(), 0.01f)
            player!!.volume = 1f
            player!!.setFocusMultiplier(1f)
            player!!.pause()
            pausedVolumes = engines.map { it.volume }
            pausedPosition = player!!.currentPosition
        }
        SystemClock.sleep(300)
        main {
            assertTrue(engines.none { it.playWhenReady })
            assertEquals(pausedVolumes, engines.map { it.volume })
            assertTrue(player!!.currentPosition - pausedPosition < 100)
            player!!.play()
        }
        await {
            engines.count { it.isPlaying } == 1 && player!!.currentMediaItem?.mediaId == "two" &&
                engines.single { it.isPlaying }.volume == 1f
        }
        main {
            assertEquals(listOf("one", "two"), transitions)
            assertTrue(player!!.currentPosition >= 1_000)
            assertEquals(1f, engines.single { it.isPlaying }.volume, 0f)
            assertTrue(player!!.stopAndReleaseEngines())
            assertFalse(player!!.isPlaying)
        }
    }

    @Test fun disableDuringOverlapKeepsTheIncomingSongAndStopsTheTail() {
        val items = listOf(tone("one", 4_000), tone("two", 4_000))
        main {
            val logical = create()
            logical.updateSettings(true, 2)
            logical.setMediaItems(items)
            logical.play()
        }
        await { player!!.currentMediaItem?.mediaId == "two" && engines.count { it.isPlaying } == 2 }
        main {
            player!!.updateSettings(false, 2)
            assertEquals("two", player!!.currentMediaItem?.mediaId)
            assertEquals(1, engines.count { it.playWhenReady })
        }
        await { engines.single { it.playWhenReady }.volume == 1f }
    }

    @Test fun stoppingDuringOverlapReleasesBothEnginesAndCannotRestartFromLateCallbacks() {
        val items = listOf(tone("one", 4_000), tone("two", 4_000))
        main {
            val logical = create()
            logical.updateSettings(true, 2)
            logical.setMediaItems(items)
            logical.play()
        }
        await { player!!.currentMediaItem?.mediaId == "two" && engines.count { it.isPlaying } == 2 }
        main {
            assertTrue(player!!.stopAndReleaseEngines())
            assertEquals("two", player!!.currentMediaItem?.mediaId)
            assertEquals(2, player!!.mediaItemCount)
            assertTrue(engines.all { it.playbackState == Player.STATE_IDLE && !it.playWhenReady })
        }
        SystemClock.sleep(300)
        main {
            assertFalse(player!!.playWhenReady)
            assertEquals(2, engines.size)
            assertTrue(engines.none { it.isPlaying })
        }
    }

    @Test fun thirtySecondOverlapKeepsTheIncomingPositionWithoutExtraEngines() {
        val items = listOf(tone("one", 64_000), tone("two", 64_000))
        var committedAt = 0L
        main {
            val logical = create()
            logical.updateSettings(true, 30)
            // Start outside the ending window; this is queue setup, not a user seek into a fade.
            logical.setMediaItems(items, 0, 33_000)
            logical.play()
        }
        await { player!!.currentMediaItem?.mediaId == "two" && engines.count { it.isPlaying } == 2 }
        main { committedAt = SystemClock.elapsedRealtime() }
        await(timeoutMillis = 35_000) {
            player!!.currentMediaItem?.mediaId == "two" && engines.count { it.isPlaying } == 1 &&
                engines.single { it.isPlaying }.volume == 1f
        }
        main {
            val elapsed = SystemClock.elapsedRealtime() - committedAt
            assertTrue("The configured 30-second envelope was shortened: $elapsed", elapsed >= 28_000)
            assertTrue(player!!.currentPosition >= 28_000)
            assertEquals(2, engines.size)
            assertEquals(1f, engines.single { it.isPlaying }.volume, 0f)
        }
    }

    @Test fun nonFinalTailEndCompletesFadeAndAllowsTheFollowingOverlap() {
        val items = listOf(tone("one", 4_000), tone("two", 6_000), tone("three", 4_000))
        val transitions = mutableListOf<String>()
        var explicitStarts = 0
        main {
            val logical = create(beforePlay = { explicitStarts++; true })
            logical.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    mediaItem?.mediaId?.let(transitions::add)
                }
            })
            logical.updateSettings(true, 2)
            logical.setMediaItems(items)
            logical.play()
        }
        await { player!!.currentMediaItem?.mediaId == "two" && engines.count { it.isPlaying } == 2 }
        await {
            player!!.currentMediaItem?.mediaId == "two" && engines.count { it.isPlaying } == 1 &&
                engines.single { it.isPlaying }.volume == 1f
        }
        main {
            // The outgoing engine ended a non-final native queue item; it must now be cleared.
            assertEquals(0, engines.single { !it.isPlaying }.mediaItemCount)
        }
        await { player!!.currentMediaItem?.mediaId == "three" && engines.count { it.isPlaying } == 2 }
        await {
            player!!.currentMediaItem?.mediaId == "three" && engines.count { it.isPlaying } == 1 &&
                engines.single { it.isPlaying }.volume == 1f
        }
        main {
            assertEquals(listOf("one", "two", "three"), transitions)
            assertEquals("The idle engine must be reused for the following overlap", 2, engines.size)
            assertEquals("Automatic transitions must not invoke the explicit-play side effects", 1, explicitStarts)
        }
    }

    private fun create(beforePlay: () -> Boolean = { true }): CrossfadePlayer = CrossfadePlayer(
        Looper.getMainLooper(),
        { ExoPlayer.Builder(context).setReleaseTimeoutMs(1_000).build().also(engines::add) },
        beforePlay = beforePlay
    ).also { player = it }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun await(timeoutMillis: Long = 10_000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (SystemClock.elapsedRealtime() < deadline) {
            var ready = false
            main { ready = condition() }
            if (ready) return
            SystemClock.sleep(20)
        }
        main { assertTrue("Playback condition was not reached", condition()) }
    }

    private fun tone(id: String, durationMillis: Int): MediaItem {
        val sampleRate = 16_000
        val sampleCount = sampleRate * durationMillis / 1_000
        val dataSize = sampleCount * 2
        val wav = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
        wav.putShort(2).putShort(16).put("data".toByteArray()).putInt(dataSize)
        val frequency = if (id == "two") 660 else 440
        repeat(sampleCount) { index ->
            wav.putShort((sin(2 * PI * frequency * index / sampleRate) * 2_000).toInt().toShort())
        }
        val file = File.createTempFile("crossfade-$id-", ".wav", context.cacheDir).also(files::add)
        file.writeBytes(wav.array())
        return MediaItem.Builder().setMediaId(id).setUri(Uri.fromFile(file)).setMediaMetadata(
            MediaMetadata.Builder().setTitle(id).setExtras(Bundle().apply {
                putString(CrossfadePlayer.SOURCE_EXTRA, "LOCAL")
                putLong(CrossfadePlayer.DURATION_EXTRA, durationMillis.toLong())
            }).build()
        ).build()
    }
}
