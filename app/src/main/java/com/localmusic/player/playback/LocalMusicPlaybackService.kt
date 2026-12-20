package com.localmusic.player.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.localmusic.player.AppGraph
import com.localmusic.player.MainActivity
import com.localmusic.player.cast.CastPlaybackGate
import com.localmusic.player.cast.SharedCastPlayback
import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.diagnostics.DiagnosticsLog
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Owns all local audio; only the logical main player is exposed to Android. */
@UnstableApi
class LocalMusicPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private lateinit var player: CrossfadePlayer
    private lateinit var preview: RadioPreviewEngine
    private var previewOwner: String? = null
    private var previewConnection: MediaSession.ControllerInfo? = null
    private var dispatchingController: MediaSession.ControllerInfo? = null
    private var previewBlocked = false
    private lateinit var cast: SharedCastPlayback
    private var destroyed = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val historyTracker = PlaybackHistoryTracker()
    private val historyRecords = Channel<Pair<String, Long>>(Channel.UNLIMITED)
    private val historyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var audioManager: AudioManager
    private lateinit var focusRequest: AudioFocusRequest
    private var hasFocus = false
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            PlaybackServiceCommands.pending.invalidate()
            stopPreview()
            player.pause()
            player.setCrossfadeSuppressed(true)
            abandonFocus()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val application = applicationContext
        historyScope.launch {
            try {
                for ((songId, playedAt) in historyRecords) {
                    try { AppGraph.database(application).songDao().recordPlayback(songId, playedAt) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { Log.w("LocalMusicPlayback", "Could not save playback history", error) }
                }
            } finally { historyScope.cancel() }
        }
        cast = SharedCastPlayback.get(this)
        preview = RadioPreviewEngine(this)
        audioManager = getSystemService(AudioManager::class.java)
        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            // Pause both engines on transient duck requests rather than double-applying system ducking.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                if (!destroyed) when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        hasFocus = true
                        player.setFocusSuppressed(false)
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        hasFocus = false
                        stopPreview()
                        player.setFocusSuppressed(true)
                    }
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        hasFocus = false
                        PlaybackServiceCommands.pending.invalidate()
                        stopPreview()
                        player.pause()
                    }
                }
            }, Handler(mainLooper)).build()
        player = CrossfadePlayer(mainLooper, ::createMainPlayer,
            beforePlay = ::beforeMainPlay,
            canContinuePlayback = {
                val route = cast.gate.state.value
                !destroyed && !previewBlocked && previewOwner == null && hasFocus &&
                    (!route.blocksLocalStart || route.allowExistingLocalFallback)
            },
            onExplicitPauseOrStop = {
                stopPreview()
            },
            onCurrentEngineChanged = { PlaybackVisualizer.currentEngine = it })
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                DiagnosticsLog.record("playback.media_item_transition reason=$reason")
                historyTracker.onTransition(mediaItem?.mediaId,
                    newVisit = reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (player.isPlaying) historyTracker.onPlaying(player.currentMediaItem?.mediaId)?.let {
                    historyRecords.trySend(it to System.currentTimeMillis())
                }
            }
        })
        mediaSession = MediaSession.Builder(this, player).setCallback(object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                if (isAppController(controller)) commands.add(PlaybackServiceCommands.command)
                return MediaSession.ConnectionResult.accept(commands.build(), MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
            }
            override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                if (!isAppController(controller) || customCommand.customAction != PlaybackServiceCommands.command.customAction) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                }
                val operation = PlaybackServiceCommands.pending.take(args.getLong("id"))
                    // Media3 1.5.1 cannot round-trip positive RESULT_INFO_SKIPPED through
                    // SessionResult.fromBundle. A superseded intent is an acknowledged no-op.
                    ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS,
                        Bundle().apply { putBoolean("superseded", true) }))
                return try {
                    dispatchingController = controller
                    PlaybackServiceCommands.report(null)
                    operation(this@LocalMusicPlaybackService)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                } catch (error: Exception) {
                    DiagnosticsLog.record("playback.command_failed type=${error.javaClass.simpleName}")
                    val message = error.message ?: "Playback command failed"
                    PlaybackServiceCommands.report(message)
                    Futures.immediateFuture(SessionResult(SessionError.ERROR_UNKNOWN,
                        Bundle().apply { putString("error", message) }))
                } finally { dispatchingController = null }
            }
            override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
                if (previewConnection == controller) stopPreview()
            }
            @Suppress("DEPRECATION")
            override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int {
                PlaybackServiceCommands.pending.invalidate()
                if (playerCommand == Player.COMMAND_PLAY_PAUSE || playerCommand == Player.COMMAND_STOP) stopPreview()
                return SessionResult.RESULT_SUCCESS
            }
        }).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(MAIN_NOTIFICATION_ID).setChannelId(MAIN_NOTIFICATION_CHANNEL).build())
        ContextCompat.registerReceiver(this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        val preferences = PlaybackPreferences(getSharedPreferences("local-music-playback", MODE_PRIVATE))
        serviceScope.launch {
            preferences.observeCrossfadeSettings().collect { player.updateSettings(it.enabled, it.durationSeconds) }
        }
        serviceScope.launch {
            combine(preview.previewStation, preview.previewError) { station, error -> station to error }.collect { (station, error) ->
                previewOwner?.let { RadioPreviewEvents.state.value = RadioPreviewState(it, station, error) }
            }
        }
        serviceScope.launch { cast.gate.state.collect(::applyCastState) }
        cast.reconcileOutstandingSession()
    }

    private fun isAppController(controller: MediaSession.ControllerInfo): Boolean =
        controller.uid == Process.myUid() && controller.packageName == packageName

    private fun createMainPlayer(): ExoPlayer {
        lateinit var native: ExoPlayer
        val publishedGain = AtomicReference(1f)
        val processor = PlaybackAudioProcessor { levels -> PlaybackVisualizer.publish(native, levels, publishedGain.get()) }
        processor.setEnabled(true)
        val factory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean): AudioSink = DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(processor)).build()
        }
        native = ExoPlayer.Builder(this, factory)
            .setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA).build(), false)
            .setReleaseTimeoutMs(1_000)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setLoadErrorHandlingPolicy(HttpStreamRetryPolicy()))
            .build()
        native.addListener(object : Player.Listener {
            override fun onVolumeChanged(volume: Float) { publishedGain.set(volume) }
        })
        return native
    }

    private fun beforeMainPlay(): Boolean {
        if (destroyed || previewBlocked) return false
        val route = cast.gate.state.value
        if (route.blocksLocalStart && !route.allowExistingLocalFallback) {
            PlaybackServiceCommands.report("Stop casting before starting local playback")
            return false
        }
        if (!stopPreview()) return false
        player.setLocalPlaybackAllowed(true)
        player.setCrossfadeSuppressed(false)
        return requestFocus(forMain = true)
    }

    internal fun applyMainCommand(command: (Player) -> Unit) {
        DiagnosticsLog.record("playback.local_command")
        check(stopPreview()) { "Could not finish stopping radio preview" }
        val route = cast.gate.state.value
        if ((!route.blocksLocalStart || route.allowExistingLocalFallback) && !previewBlocked) {
            player.setLocalPlaybackAllowed(true)
        }
        command(player)
    }

    internal fun startPreview(owner: String, station: RadioStation) {
        DiagnosticsLog.record("radio.preview_start_requested")
        if (cast.gate.state.value.blocksPreview) {
            RadioPreviewEvents.state.value = RadioPreviewState(owner, error = "Stop casting to preview radio.")
            return
        }
        if (!stopPreview()) {
            RadioPreviewEvents.state.value = RadioPreviewState(owner, error = "Could not finish stopping radio preview")
            return
        }
        player.setLocalPlaybackAllowed(false)
        player.setCrossfadeSuppressed(true)
        val started = SystemClock.elapsedRealtime()
        if (previewBlocked || !player.stopAndReleaseEngines() || SystemClock.elapsedRealtime() - started > 2_000) {
            previewBlocked = true
            RadioPreviewEvents.state.value = RadioPreviewState(owner, error = "Could not finish stopping playback. Restart the app and try again.")
            return
        }
        previewOwner = owner
        previewConnection = dispatchingController
        if (!requestFocus()) {
            RadioPreviewEvents.state.value = RadioPreviewState(owner, error = "Audio focus is unavailable")
            previewOwner = null
            return
        }
        preview.play(station)
        RadioPreviewEvents.state.value = RadioPreviewState(owner, preview.previewStation.value, preview.previewError.value)
    }

    internal fun stopPreview(owner: String? = null): Boolean {
        if (owner != null && previewOwner != owner) return true
        if (previewOwner == null) return !previewBlocked
        val stopped = preview.stopForTransfer()
        previewBlocked = previewBlocked || !stopped
        RadioPreviewEvents.state.value = RadioPreviewState(previewOwner, error = preview.previewError.value)
        previewOwner = null
        previewConnection = null
        abandonFocus()
        if (!stopped) PlaybackServiceCommands.report("Could not finish stopping radio preview. Restart the app.")
        return stopped
    }

    private fun applyCastState(state: CastPlaybackGate.State) {
        if (destroyed) return
        DiagnosticsLog.record("cast.gate_state phase=${state.phase} handoff_complete=${state.localHandoffComplete} handoff_failed=${state.handoffFailed}")
        player.setCrossfadeSuppressed(state.blocksPreview)
        if (state.blocksPreview) {
            PlaybackServiceCommands.pending.invalidate()
            stopPreview()
            if (!state.allowExistingLocalFallback) {
                // Keep local playback gated while ownership is unresolved, but do not
                // tear down engines until the receiver has actually taken ownership.
                player.setLocalPlaybackAllowed(false)
            }
            if (state.requiresLocalHandoff) {
                val started = SystemClock.elapsedRealtime()
                val stopped = try {
                    player.stopAndReleaseEngines() && SystemClock.elapsedRealtime() - started <= 2_000
                } catch (error: Exception) {
                    // A receiver-ready callback must not crash the whole media service.
                    // Keep the durable Cast ownership marker and fail closed instead.
                    DiagnosticsLog.recordFailure("cast.local_handoff_exception", error)
                    // If the release barrier itself threw, make a best-effort pause before
                    // retaining the fail-closed Cast ownership state.
                    runCatching { player.pause() }
                    false
                } finally {
                    runCatching { abandonFocus() }.onFailure { error ->
                        DiagnosticsLog.recordFailure("cast.local_handoff_focus_cleanup_exception", error)
                    }
                }
                if (stopped) cast.acknowledgeLocalStopped(state.generation)
                else cast.localStopFailed(state.generation, "Could not finish stopping local playback")
            }
        } else if (previewOwner == null && !previewBlocked) player.setLocalPlaybackAllowed(true)
    }

    private fun requestFocus(forMain: Boolean = false): Boolean {
        if (hasFocus) return true
        hasFocus = audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!hasFocus && forMain && player.mediaItemCount > 0) {
            // API 35+ requires a foreground service for an explicit background resume.
            // Use the same ID/channel as Media3; its regular notification replaces this immediately.
            try {
                val manager = getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(NotificationChannel(MAIN_NOTIFICATION_CHANNEL,
                    "Music playback", NotificationManager.IMPORTANCE_LOW))
                val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val notification = NotificationCompat.Builder(this, MAIN_NOTIFICATION_CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle(player.mediaMetadata.title ?: "Local Music")
                    .setContentText("Resuming playback")
                    .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build()
                startForeground(MAIN_NOTIFICATION_ID, notification)
                hasFocus = audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                if (!hasFocus) stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (error: Exception) {
                Log.w("LocalMusicPlayback", "Could not resume background playback", error)
            }
        }
        if (!hasFocus) PlaybackServiceCommands.report("Audio focus is unavailable")
        return hasFocus
    }

    private fun abandonFocus() {
        hasFocus = false
        audioManager.abandonAudioFocusRequest(focusRequest)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopPreview()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        destroyed = true
        PlaybackServiceCommands.pending.invalidate()
        serviceScope.cancel()
        unregisterReceiver(noisyReceiver)
        stopPreview()
        runCatching { preview.close() }.onFailure { Log.w("LocalMusicPlayback", "Preview release failed", it) }
        runCatching { player.release() }.onFailure { Log.w("LocalMusicPlayback", "Main player release failed", it) }
        runCatching { mediaSession?.release() }
        mediaSession = null
        abandonFocus()
        PlaybackVisualizer.clear()
        historyRecords.close()
        super.onDestroy()
    }

    private companion object {
        const val MAIN_NOTIFICATION_ID = 1001
        const val MAIN_NOTIFICATION_CHANNEL = "local_music_playback"
    }
}
