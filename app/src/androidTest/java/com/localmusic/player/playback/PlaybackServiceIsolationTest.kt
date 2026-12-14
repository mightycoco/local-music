package com.localmusic.player.playback

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.localmusic.player.MainActivity
import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.domain.model.Song
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real session/engine ordering tests; these do not verify audible output isolation. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackServiceIsolationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val commandOwner = Any()
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var controller: MediaController
    private lateinit var waveform: File
    private lateinit var logicalPlayer: Player

    @Before fun connectWhileAppIsForeground() {
        // Audio focus on API 35 requires the app to be foreground or have an active media FGS.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.BLUETOOTH_CONNECT)
        }
        val preferences = PlaybackPreferences(context.getSharedPreferences("local-music-playback", Context.MODE_PRIVATE))
        preferences.setCrossfadeSettings(CrossfadeSettings())
        check(preferences.setCastSessionTerminationUnconfirmed(false))
        waveform = File(context.cacheDir, "service-isolation.wav").apply { writeBytes(silentWaveform()) }
        activity = ActivityScenario.launch(MainActivity::class.java)
        val connection = onMain {
            MediaController.Builder(context, SessionToken(context,
                ComponentName(context, LocalMusicPlaybackService::class.java))).buildAsync()
        }
        controller = connection.get(10, TimeUnit.SECONDS)
        send { service ->
            service.stopPreview()
            service.applyMainCommand { player ->
                logicalPlayer = player
                player.stop()
                player.clearMediaItems()
            }
        }
        await("Initial playback did not stop") { !logicalPlayer.isPlaying && RadioPreviewEvents.state.value.station == null }
    }

    @After fun closeSessionAndActivity() {
        if (::controller.isInitialized) {
            try {
                send { service ->
                    service.stopPreview()
                    service.applyMainCommand { it.stop(); it.clearMediaItems() }
                }
            } finally {
                onMain { controller.release() }
            }
        }
        onMain { PlaybackServiceCommands.pending.cancelOwner(commandOwner) }
        if (::activity.isInitialized) activity.close()
        if (::waveform.isInitialized) waveform.delete()
    }

    @Test fun previewPublicationFollowsMainStopAndPreservesTheLogicalQueue() {
        startMain()
        val observations = mutableListOf<Boolean>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        onMain {
            scope.launch {
                RadioPreviewEvents.state.collect { state ->
                    if (state.station != null) {
                        observations += !logicalPlayer.isPlaying && !logicalPlayer.playWhenReady &&
                            logicalPlayer.playbackState == Player.STATE_IDLE
                    }
                }
            }
        }
        try {
            val station = station("preview")
            send { it.startPreview("preview-owner", station) }
            await("Preview did not start after stopping main") { RadioPreviewEvents.state.value.station == station }
            onMain {
                assertTrue("Preview was published before main stopped", observations.isNotEmpty() && observations.all { it })
                assertEquals("main-test-song", logicalPlayer.currentMediaItem?.mediaId)
                assertEquals(1, logicalPlayer.mediaItemCount)
                assertNull(RadioPreviewEvents.state.value.error)
            }
        } finally {
            onMain { scope.cancel() }
        }
    }

    @Test fun externalPauseStopsPreviewEvenWhenMainIsAlreadyIdle() {
        send { it.startPreview("preview-owner", station("preview")) }
        await("Preview did not become active") { RadioPreviewEvents.state.value.station != null }
        onMain {
            assertEquals(Player.STATE_IDLE, logicalPlayer.playbackState)
            assertFalse(logicalPlayer.playWhenReady)
            controller.pause()
        }
        await("External pause left preview active while main was idle") { RadioPreviewEvents.state.value.station == null }
        onMain { assertFalse(logicalPlayer.isPlaying) }
    }

    @Test fun delayedMainPlayIsRejectedAfterNewerPreviewRequest() {
        var oldMainExecuted = false
        val oldPlay = onMain {
            PlaybackServiceCommands.pending.submit(commandOwner, true) { service ->
                oldMainExecuted = true
                service.applyMainCommand { it.play() }
            }
        }
        val station = station("newer-preview")
        send { it.startPreview("preview-owner", station) }
        val staleResult = dispatch(oldPlay)
        // A superseded operation is an acknowledged no-op. Media3 1.5.1 cannot round-trip
        // RESULT_INFO_SKIPPED through a Bundle, so it must not be used as this wire result.
        assertEquals(SessionResult.RESULT_SUCCESS, staleResult.resultCode)
        assertTrue(staleResult.extras.getBoolean("superseded"))
        await("Newer preview request did not win") { RadioPreviewEvents.state.value.station == station }
        onMain {
            assertFalse(oldMainExecuted)
            assertFalse(logicalPlayer.isPlaying)
        }
    }

    @Test fun previousPreviewOwnerCannotStopANewerOwnersStation() {
        val first = station("first")
        val second = station("second")
        send { it.startPreview("old-owner", first) }
        await("First preview did not start") { RadioPreviewEvents.state.value.station == first }
        send { it.startPreview("new-owner", second) }
        await("Replacement preview did not start") { RadioPreviewEvents.state.value.station == second }
        send(supersedesPlayback = false) { it.stopPreview("old-owner") }
        onMain {
            assertEquals("new-owner", RadioPreviewEvents.state.value.owner)
            assertEquals(second, RadioPreviewEvents.state.value.station)
            assertFalse(logicalPlayer.isPlaying)
        }
    }

    @Test fun externalPlayCanStartAPreparedQueueAfterTheActivityBackgrounds() {
        send { service ->
            service.applyMainCommand { player ->
                player.setMediaItem(MediaItem.Builder().setMediaId("main-test-song")
                    .setUri(waveform.toURI().toString()).build())
                player.prepare()
            }
        }
        await("Local queue never finished preparing") { logicalPlayer.playbackState == Player.STATE_READY }
        onMain { assertFalse(logicalPlayer.playWhenReady) }
        // No main audio has run yet, so foreground eligibility cannot rely on recent playback.
        activity.moveToState(Lifecycle.State.CREATED)
        try {
            onMain { controller.play() }
            await("Background media Play did not acquire focus and start the queue") { logicalPlayer.isPlaying }
            onMain { assertEquals("main-test-song", logicalPlayer.currentMediaItem?.mediaId) }
        } finally {
            activity.moveToState(Lifecycle.State.RESUMED)
        }
    }

    @Test fun librarySelectionThroughAppControllerRetainsQueueAndServicePlaybackIntent() {
        val first = song("first")
        val second = song("second")
        val third = song("third")
        val fourth = song("fourth")
        val appController = Media3PlaybackController(context)
        try {
            onMain { appController.play(listOf(first, second), first.id) }
            await("Initial app queue did not play") {
                logicalPlayer.currentMediaItem?.mediaId == first.id && logicalPlayer.isPlaying
            }
            onMain { appController.pause() }
            await("App pause did not reach the service") { !logicalPlayer.playWhenReady }

            onMain { appController.enqueueAndSelect(second, startPlayback = false) }
            await("Paused selection did not choose the existing queue item") {
                logicalPlayer.currentMediaItem?.mediaId == second.id
            }
            onMain {
                assertFalse(logicalPlayer.playWhenReady)
                assertFalse(logicalPlayer.isPlaying)
                assertEquals(listOf(first.id, second.id), queueIds())
                appController.enqueueAndSelect(third, startPlayback = false)
            }
            await("Paused selection did not append the new library item") {
                logicalPlayer.currentMediaItem?.mediaId == third.id
            }
            onMain {
                assertFalse(logicalPlayer.playWhenReady)
                assertFalse(logicalPlayer.isPlaying)
                assertEquals(listOf(first.id, second.id, third.id), queueIds())
                appController.resume()
            }
            await("Selected paused item did not resume") { logicalPlayer.isPlaying }

            onMain { appController.enqueueAndSelect(first, startPlayback = false) }
            await("Selecting an existing item did not preserve playing intent") {
                logicalPlayer.currentMediaItem?.mediaId == first.id && logicalPlayer.isPlaying
            }
            onMain { appController.enqueueAndSelect(fourth, startPlayback = false) }
            await("Selecting a new item did not preserve playing intent") {
                logicalPlayer.currentMediaItem?.mediaId == fourth.id && logicalPlayer.isPlaying
            }
            onMain {
                assertEquals(listOf(first.id, second.id, third.id, fourth.id), queueIds())
                // A suppressed player still intends to play. Selection must not turn it into
                // an explicit Play that reacquires focus and clears the existing suppression.
                (logicalPlayer as CrossfadePlayer).setFocusSuppressed(true)
                appController.enqueueAndSelect(second, startPlayback = false)
            }
            await("Suppressed selection did not reach the requested item") {
                logicalPlayer.currentMediaItem?.mediaId == second.id
            }
            onMain {
                assertTrue(logicalPlayer.playWhenReady)
                assertFalse(logicalPlayer.isPlaying)
                assertEquals(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
                    logicalPlayer.playbackSuppressionReason)
                assertEquals(listOf(first.id, second.id, third.id, fourth.id), queueIds())
            }
        } finally {
            onMain { appController.close() }
        }
    }

    private fun startMain() {
        send { service ->
            service.applyMainCommand { player ->
                player.setMediaItem(MediaItem.Builder().setMediaId("main-test-song")
                    .setUri(waveform.toURI().toString()).build())
                player.prepare()
                player.play()
            }
        }
        await("Generated local WAV never started main playback") { logicalPlayer.isPlaying }
    }

    private fun station(id: String) = RadioStation(id, "Preview $id", waveform.toURI().toString(), null)

    private fun song(id: String) = Song(
        id = id, title = id, artist = "Service test", album = "Generated audio",
        durationMillis = 30_000, dateAddedEpochSeconds = 0, folderName = "Test",
        uri = waveform.toURI().toString()
    )

    private fun queueIds(): List<String> =
        List(logicalPlayer.mediaItemCount) { logicalPlayer.getMediaItemAt(it).mediaId }

    private fun send(supersedesPlayback: Boolean = true, action: (LocalMusicPlaybackService) -> Unit) {
        val id = onMain { PlaybackServiceCommands.pending.submit(commandOwner, supersedesPlayback, action) }
        assertEquals(SessionResult.RESULT_SUCCESS, dispatch(id).resultCode)
    }

    private fun dispatch(id: Long): SessionResult = onMain {
        controller.sendCustomCommand(PlaybackServiceCommands.command, Bundle().apply { putLong("id", id) })
    }.get(10, TimeUnit.SECONDS)

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (onMain(condition)) return
            Thread.sleep(20)
        }
        fail(message)
    }

    private fun <T> onMain(action: () -> T): T {
        val task = FutureTask(Callable { action() })
        instrumentation.runOnMainSync(task)
        return task.get(10, TimeUnit.SECONDS)
    }

    private fun silentWaveform(): ByteArray {
        val rate = 8_000
        val pcmBytes = rate * 30 * 2
        return ByteBuffer.allocate(44 + pcmBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII)); putInt(36 + pcmBytes)
            put("WAVEfmt ".toByteArray(Charsets.US_ASCII)); putInt(16)
            putShort(1.toShort()); putShort(1.toShort()); putInt(rate); putInt(rate * 2)
            putShort(2.toShort()); putShort(16.toShort())
            put("data".toByteArray(Charsets.US_ASCII)); putInt(pcmBytes)
        }.array()
    }
}
