package com.localmusic.player.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Private same-process mailbox avoids putting large song queues in Binder bundles. */
@UnstableApi
internal object PlaybackServiceCommands {
    val command = SessionCommand("com.localmusic.player.APPLY_PLAYBACK_INTENT", Bundle.EMPTY)
    val pending = PendingPlaybackCommands<(LocalMusicPlaybackService) -> Unit>()
    private val mutableError = MutableStateFlow<String?>(null)
    val error = mutableError.asStateFlow()
    fun report(error: String?) { mutableError.value = error }
}

@UnstableApi
internal class PlaybackSessionConnection(private val context: Context) {
    private data class Waiting(val ready: (MediaController) -> Unit, val failed: () -> Unit)
    private val owner = Any()
    private val executor = ContextCompat.getMainExecutor(context)
    private val handler = Handler(Looper.getMainLooper())
    private val waiting = ArrayDeque<Waiting>()
    private var future: ListenableFuture<MediaController>? = null
    @Volatile private var closed = false

    fun withController(action: (MediaController) -> Unit) = enqueue(action, {
        if (!closed) PlaybackServiceCommands.report("Could not connect to playback service")
    })

    private fun enqueue(action: (MediaController) -> Unit, failed: () -> Unit) {
        executor.execute {
            if (closed) { failed(); return@execute }
            waiting.addLast(Waiting(action, failed))
            connect()
        }
    }

    private fun connect(retries: Int = 1) {
        val existing = future
        if (existing != null) {
            if (!existing.isDone) return
            val connected = runCatching(existing::get).getOrNull()?.takeIf { it.isConnected }
            if (connected != null) { deliver(connected); return }
            MediaController.releaseFuture(existing)
            future = null
        }
        val connecting = MediaController.Builder(context, SessionToken(context,
            ComponentName(context, LocalMusicPlaybackService::class.java))).buildAsync()
        future = connecting
        val timeout = Runnable { if (!connecting.isDone) connecting.cancel(true) }
        handler.postDelayed(timeout, 5_000)
        connecting.addListener({
            handler.removeCallbacks(timeout)
            if (closed || future !== connecting) return@addListener
            val controller = runCatching(connecting::get).getOrNull()?.takeIf { it.isConnected }
            if (controller != null) deliver(controller)
            else {
                future = null
                MediaController.releaseFuture(connecting)
                if (retries > 0) connect(retries - 1)
                else {
                    val failed = waiting.toList()
                    waiting.clear()
                    failed.forEach { it.failed() }
                }
            }
        }, executor)
    }

    private fun deliver(controller: MediaController) {
        val ready = waiting.toList()
        waiting.clear()
        ready.forEach { request ->
            if (closed) request.failed()
            else runCatching { request.ready(controller) }.onFailure {
                PlaybackServiceCommands.report(it.message ?: "Playback command failed")
                request.failed()
            }
        }
    }

    fun cancelPending() = PlaybackServiceCommands.pending.cancelOwner(owner)

    fun send(supersedesPlayback: Boolean = true, closeAfter: Boolean = false,
        onError: (String) -> Unit = {}, action: (LocalMusicPlaybackService) -> Unit) {
        if (closed) return
        val id = runCatching { PlaybackServiceCommands.pending.submit(owner, supersedesPlayback, action) }.getOrElse {
            onError(it.message ?: "Could not queue playback command")
            return
        }
        enqueue({ controller ->
            if (!PlaybackServiceCommands.pending.contains(id)) {
                if (closeAfter) close()
            } else {
                val result = controller.sendCustomCommand(PlaybackServiceCommands.command,
                    Bundle().apply { putLong("id", id) })
                val timeout = Runnable { if (!result.isDone) result.cancel(true) }
                handler.postDelayed(timeout, 5_000)
                result.addListener({
                    handler.removeCallbacks(timeout)
                    runCatching(result::get).onFailure {
                        PlaybackServiceCommands.report("Playback command failed")
                        if (!closed) onError("Playback command failed")
                    }.onSuccess {
                        if (it.resultCode != SessionResult.RESULT_SUCCESS && it.resultCode != SessionResult.RESULT_INFO_SKIPPED) {
                            val message = it.extras.getString("error") ?: "Playback command failed"
                            PlaybackServiceCommands.report(message)
                            if (!closed) onError(message)
                        }
                    }
                    PlaybackServiceCommands.pending.take(id)
                    if (closeAfter) close()
                }, executor)
            }
        }, {
            if (PlaybackServiceCommands.pending.take(id) != null && !closed) {
                PlaybackServiceCommands.report("Could not connect to playback service")
                onError("Could not connect to playback service")
            }
            if (closeAfter) close()
        })
    }

    fun close() {
        closed = true
        cancelPending()
        executor.execute {
            handler.removeCallbacksAndMessages(null)
            waiting.clear()
            future?.let(MediaController::releaseFuture)
            future = null
        }
    }
}
