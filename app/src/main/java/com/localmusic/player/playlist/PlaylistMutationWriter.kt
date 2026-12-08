package com.localmusic.player.playlist

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** One ordered persistence queue for every playlist mutation, including initialization. */
class PlaylistMutationWriter(
    scope: CoroutineScope,
    private val store: PlaylistStore?,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onError: (Throwable) -> Unit
) {
    private sealed interface Command {
        data class Load(val result: CompletableDeferred<List<M3uPlaylist>>) : Command
        data class Save(val playlist: M3uPlaylist) : Command
        data class Delete(val name: String) : Command
        data class Rename(val oldName: String, val playlist: M3uPlaylist) : Command
    }

    private val commands = Channel<Command>(Channel.UNLIMITED)

    init {
        val worker = scope.launch(dispatcher) {
            for (command in commands) {
                try {
                    when (command) {
                        is Command.Load -> command.result.complete(store?.playlists().orEmpty())
                        is Command.Save -> store?.save(command.playlist)
                        is Command.Delete -> store?.delete(command.name)
                        is Command.Rename -> store?.rename(command.oldName, command.playlist)
                    }
                } catch (cancelled: CancellationException) {
                    if (command is Command.Load) command.result.cancel(cancelled)
                    throw cancelled
                } catch (error: Exception) {
                    if (command is Command.Load) command.result.completeExceptionally(error)
                    else onError(error)
                }
            }
        }
        worker.invokeOnCompletion { cause ->
            commands.close(cause)
            while (true) {
                val pending = commands.tryReceive().getOrNull() ?: break
                if (pending is Command.Load) pending.result.cancel()
            }
        }
    }

    suspend fun load(): List<M3uPlaylist> {
        val result = CompletableDeferred<List<M3uPlaylist>>()
        commands.send(Command.Load(result))
        return result.await()
    }

    fun save(playlist: M3uPlaylist) = submit(Command.Save(playlist))
    fun delete(name: String) = submit(Command.Delete(name))
    fun rename(oldName: String, playlist: M3uPlaylist) = submit(Command.Rename(oldName, playlist))

    private fun submit(command: Command) {
        if (commands.trySend(command).isFailure) {
            onError(IllegalStateException("Playlist storage is no longer available"))
        }
    }
}
