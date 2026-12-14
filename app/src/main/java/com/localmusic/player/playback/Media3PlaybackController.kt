package com.localmusic.player.playback

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.repository.PlaybackController
import com.localmusic.player.domain.repository.PlaybackSnapshot
import com.localmusic.player.domain.repository.RepeatMode
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Sends local queue playback commands to the app Media3 session service. */
@UnstableApi
class Media3PlaybackController(
    private val context: Context,
    private val queueFactory: PlaybackQueueFactory = PlaybackQueueFactory()
) : PlaybackController {
    private val connection = PlaybackSessionConnection(context)

    override fun observePlayback(): Flow<PlaybackSnapshot> =
        callbackFlow {
            var controller: MediaController? = null
            var listener: Player.Listener? = null
            val visualizerLevels = AtomicReference<List<Float>>(emptyList())
            val queue = PlaybackQueueSnapshotCache()

            fun emitSnapshot() {
                controller?.let { mediaController ->
                    trySend(
                        mediaController.toPlaybackSnapshot(
                            visualizerLevels.get(),
                            queue.get(mediaController.mediaItemCount) { mediaController.queueSongIds() }
                        )
                    )
                }
            }

            withController { mediaController ->
                controller = mediaController

                listener =
                    object : Player.Listener {
                        override fun onEvents(
                            player: Player,
                            events: Player.Events
                        ) {
                            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) queue.invalidate()
                            emitSnapshot()
                        }

                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            emitSnapshot()
                        }
                    }
                mediaController.addListener(listener!!)
                emitSnapshot()
            }

            val visualizerCollector = launch {
                PlaybackVisualizer.levels.collect { levels ->
                    visualizerLevels.set(levels)
                    emitSnapshot()
                }
            }

            val ticker = launch {
                while (true) {
                    emitSnapshot()
                    delay(500L)
                }
            }

            val errorCollector = launch {
                PlaybackServiceCommands.error.collect { error ->
                    if (controller == null && error != null) trySend(PlaybackSnapshot(errorMessage = error))
                    else emitSnapshot()
                }
            }

            awaitClose {
                ticker.cancel()
                visualizerCollector.cancel()
                errorCollector.cancel()
                listener?.let { controller?.removeListener(it) }
            }
        }
            .buffer(Channel.CONFLATED)

    override fun play(songs: List<Song>, startSongId: String) {
        val queue = queueFactory.createQueue(songs)
        if (queue.isEmpty()) return
        val startIndex = songs.indexOfFirst { it.id == startSongId }.coerceAtLeast(0)

        sendMainCommand { controller ->
            controller.setMediaItems(queue, startIndex, 0L)
            controller.prepare()
            controller.play()
        }
    }

    override fun restoreQueue(songs: List<Song>, startSongId: String) {
        val queue = queueFactory.createQueue(songs)
        if (queue.isEmpty()) return
        val startIndex = songs.indexOfFirst { it.id == startSongId }.coerceAtLeast(0)

        sendMainCommand { controller ->
            controller.setMediaItems(queue, startIndex, 0L)
            controller.prepare()
            controller.pause()
        }
    }

    override fun synchronizeQueue(songs: List<Song>, currentSongId: String?) {
        val queue = queueFactory.createQueue(songs)
        sendMainCommand { controller ->
            if (queue.isEmpty()) {
                controller.clearMediaItems()
                return@sendMainCommand
            }
            val retainedSongId = currentSongId?.takeIf { id -> songs.any { it.id == id } }
            val startIndex = songs.indexOfFirst { it.id == retainedSongId }.coerceAtLeast(0)
            val startPosition =
                if (controller.currentMediaItem?.mediaId == retainedSongId) {
                    controller.currentPosition.coerceAtLeast(0L)
                } else {
                    0L
                }
            val shouldPlay = controller.playWhenReady
            controller.setMediaItems(queue, startIndex, startPosition)
            controller.prepare()
            controller.playWhenReady = shouldPlay
        }
    }

    override fun enqueue(song: Song) {
        val item = queueFactory.createQueue(listOf(song)).singleOrNull() ?: return
        sendMainCommand(supersedesPlayback = false) { controller -> controller.addMediaItem(item) }
    }

    override fun enqueueAndSelect(song: Song, startPlayback: Boolean) {
        val item = queueFactory.createQueue(listOf(song)).singleOrNull() ?: return
        sendMainCommand { controller ->
            val existingIndex =
                (0 until controller.mediaItemCount).firstOrNull { index ->
                    controller.getMediaItemAt(index).mediaId == song.id
                }
            val targetIndex = existingIndex ?: controller.mediaItemCount.also {
                controller.addMediaItem(item)
            }
            controller.seekTo(targetIndex, 0L)
            if ((startPlayback || controller.playWhenReady) && controller.playbackState == Player.STATE_IDLE) {
                controller.prepare()
            }
            if (startPlayback) controller.play()
        }
    }

    override fun clearQueue() {
        sendMainCommand { controller -> controller.clearMediaItems() }
    }

    override fun resume() {
        sendMainCommand { controller -> controller.play() }
    }

    override fun pause() {
        sendMainCommand { controller -> controller.pause() }
    }

    override fun skipToNext() {
        sendMainCommand { controller -> controller.seekToNextMediaItem() }
    }

    override fun skipToPrevious() {
        sendMainCommand { controller -> controller.seekToPreviousMediaItem() }
    }

    override fun seekTo(progress: Float) {
        sendMainCommand { controller ->
            val duration = controller.duration.takeIf { it > 0 } ?: return@sendMainCommand
            controller.seekTo((duration * progress.coerceIn(0f, 1f)).toLong())
        }
    }

    override fun setShuffleEnabled(enabled: Boolean) {
        sendMainCommand(supersedesPlayback = false) { controller -> controller.shuffleModeEnabled = enabled }
    }

    override fun setRepeatMode(mode: RepeatMode) {
        sendMainCommand(supersedesPlayback = false) { controller ->
            controller.repeatMode =
                when (mode) {
                    RepeatMode.Off -> Player.REPEAT_MODE_OFF
                    RepeatMode.One -> Player.REPEAT_MODE_ONE
                    RepeatMode.All -> Player.REPEAT_MODE_ALL
                }
        }
    }

    override fun setVisualizerEnabled(enabled: Boolean) {
        PlaybackVisualizer.setEnabled(enabled)
    }

    override fun close() = connection.close()

    private fun withController(command: (MediaController) -> Unit) = connection.withController(action = command)

    private fun sendMainCommand(supersedesPlayback: Boolean = true, command: (Player) -> Unit) {
        connection.send(supersedesPlayback) { service -> service.applyMainCommand(command) }
    }
    private fun MediaController.toPlaybackSnapshot(
        visualizerLevels: List<Float>,
        queueIds: List<String>
    ): PlaybackSnapshot =
        PlaybackSnapshot(
            songId = currentMediaItem?.mediaId,
            queueSongIds = queueIds,
            title = mediaMetadata.title?.toString(),
            artist = mediaMetadata.artist?.toString(),
            isPlaying = isPlaying,
            positionMillis = currentPosition.coerceAtLeast(0L),
            durationMillis = duration.takeIf { it > 0L } ?: 0L,
            isShuffleEnabled = shuffleModeEnabled,
            repeatMode =
                when (repeatMode) {
                    Player.REPEAT_MODE_ONE -> RepeatMode.One
                    Player.REPEAT_MODE_ALL -> RepeatMode.All
                    else -> RepeatMode.Off
                },
            visualizerLevels = visualizerLevels,
            errorMessage = PlaybackServiceCommands.error.value ?: playerError?.cause?.message ?: playerError?.message
        )

    private fun Player.queueSongIds(): List<String> =
        List(mediaItemCount) { index -> getMediaItemAt(index).mediaId }
}
