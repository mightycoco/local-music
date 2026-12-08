package com.localmusic.player.artwork

import com.localmusic.player.domain.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** Merges bounded candidates from independent surfaces; local I/O never waits for network I/O. */
class ArtworkCoordinator(
    scope: CoroutineScope,
    private val local: (Song) -> String?,
    private val remote: (Song) -> String?,
    private val allowRemote: () -> Boolean,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private data class Request(val song: Song, val generation: Long)
    private val lock = Any()
    // Only wake-up signals are conflated. Candidate sets retain both visible and current-song requests.
    private val localSignal = Channel<Unit>(Channel.CONFLATED)
    private val remoteSignal = Channel<Unit>(Channel.CONFLATED)
    private val localPending = linkedMapOf<String, Request>()
    private val remotePending = linkedMapOf<String, Request>()
    private val localMisses = linkedSetOf<String>()
    private val remoteMisses = linkedSetOf<String>()
    private var localInFlight: Request? = null
    private var remoteInFlight: Request? = null
    private var generation = 0L
    private val covers = MutableStateFlow<Map<String, String>>(emptyMap())
    val artwork = covers.asStateFlow()

    init {
        scope.launch(dispatcher) {
            for (signal in localSignal) {
                while (true) {
                    val request = synchronized(lock) {
                        localPending.removeFirst()?.also { localInFlight = it }
                    } ?: break
                    try {
                        val uri = request.song.artworkUri ?: safely { local(request.song) }
                        synchronized(lock) {
                            if (request.generation == generation) {
                                if (uri != null) publish(request, uri)
                                else {
                                    localMisses.remember(request.song.id)
                                    if (allowRemote()) enqueueRemote(request)
                                }
                            }
                        }
                    } finally {
                        synchronized(lock) { if (localInFlight === request) localInFlight = null }
                    }
                }
            }
        }
        scope.launch(dispatcher) {
            for (signal in remoteSignal) {
                while (true) {
                    val request = synchronized(lock) {
                        remotePending.removeFirst()?.also { remoteInFlight = it }
                    } ?: break
                    try {
                        if (!allowRemote()) continue
                        val current = synchronized(lock) { request.generation == generation }
                        if (!current) continue
                        val uri = runInterruptible { safely { remote(request.song) } }
                        synchronized(lock) {
                            if (request.generation == generation) {
                                if (uri != null) publish(request, uri)
                                // Evicted or skipped candidates are never negative-cached.
                                else remoteMisses.remember(request.song.id)
                            }
                        }
                    } finally {
                        synchronized(lock) { if (remoteInFlight === request) remoteInFlight = null }
                    }
                }
            }
        }
    }

    fun request(songs: List<Song>) = synchronized(lock) {
        for (song in songs) {
            if (song.id in covers.value) continue
            val request = Request(song, generation)
            if (song.id in localMisses) {
                if (allowRemote()) enqueueRemote(request)
            } else if (localInFlight?.let { it.generation == generation && it.song.id == song.id } != true) {
                localPending.enqueue(request, MAX_LOCAL_PENDING)
            }
        }
        if (localPending.isNotEmpty()) localSignal.trySend(Unit)
        Unit
    }

    fun reset() = synchronized(lock) {
        generation++
        localPending.clear()
        remotePending.clear()
        localMisses.clear()
        remoteMisses.clear()
        covers.value = emptyMap()
    }

    /** All helpers below are called with lock held; no disk or network work holds it. */
    private fun enqueueRemote(request: Request) {
        if (request.song.id in remoteMisses || request.song.id in covers.value ||
            remoteInFlight?.let { it.generation == generation && it.song.id == request.song.id } == true) return
        remotePending.enqueue(request, MAX_REMOTE_PENDING)
        remoteSignal.trySend(Unit)
    }

    private fun publish(request: Request, uri: String) {
        val id = request.song.id
        localMisses.remove(id)
        remoteMisses.remove(id)
        localPending.remove(id)
        remotePending.remove(id)
        covers.value = (covers.value - id + (id to uri)).entries.toList().takeLast(512).associate { it.toPair() }
    }

    private fun LinkedHashMap<String, Request>.enqueue(request: Request, limit: Int) {
        remove(request.song.id)
        put(request.song.id, request)
        while (size > limit) remove(keys.first())
    }

    private fun LinkedHashMap<String, Request>.removeFirst(): Request? =
        keys.firstOrNull()?.let(::remove)

    private fun LinkedHashSet<String>.remember(id: String) {
        remove(id)
        add(id)
        while (size > 1024) remove(first())
    }

    private inline fun <T> safely(block: () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val MAX_LOCAL_PENDING = 256
        const val MAX_REMOTE_PENDING = 64
    }
}
