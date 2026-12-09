package com.localmusic.player.playback

/** Orders in-process intents before asynchronous session connection, not after delivery. */
internal class PendingPlaybackCommands<T> {
    private data class Pending<T>(val owner: Any, val epoch: Long, val value: T)
    private val pending = linkedMapOf<Long, Pending<T>>()
    private var epoch = 0L
    private var nextId = 0L

    @Synchronized fun submit(owner: Any, supersedesPlayback: Boolean, value: T): Long {
        if (supersedesPlayback) invalidate()
        check(pending.size < 256) { "Too many pending playback commands" }
        return (++nextId).also { pending[it] = Pending(owner, epoch, value) }
    }

    @Synchronized fun contains(id: Long): Boolean = pending[id]?.epoch == epoch
    @Synchronized fun take(id: Long): T? = pending.remove(id)?.takeIf { it.epoch == epoch }?.value
    @Synchronized fun cancelOwner(owner: Any) { pending.entries.removeAll { it.value.owner === owner } }
    @Synchronized fun invalidate() { epoch++; pending.clear() }
}
