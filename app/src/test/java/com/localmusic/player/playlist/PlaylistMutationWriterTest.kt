package com.localmusic.player.playlist

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistMutationWriterTest {
    @Test fun deleteWaitsForPendingSaveAndCannotResurrectPlaylist() = runTest {
        val store = GatedStore()
        val writer = PlaylistMutationWriter(backgroundScope, store, StandardTestDispatcher(testScheduler)) { throw it }
        writer.save(playlist("Original"))
        runCurrent()
        writer.delete("Original")
        runCurrent()
        assertEquals(listOf("save-start:Original"), store.operations)
        store.gate.complete(Unit)
        runCurrent()
        assertTrue(store.values.isEmpty())
        assertEquals(listOf("save-start:Original", "save-end:Original", "delete:Original"), store.operations)
    }

    @Test fun renameWaitsForSaveAndUsesAtomicStoreOperation() = runTest {
        val store = GatedStore()
        val writer = PlaylistMutationWriter(backgroundScope, store, StandardTestDispatcher(testScheduler)) { throw it }
        writer.save(playlist("Original"))
        runCurrent()
        writer.rename("Original", playlist("Renamed"))
        store.gate.complete(Unit)
        runCurrent()
        assertEquals(setOf("Renamed"), store.values.keys)
        assertEquals("rename:Original:Renamed", store.operations.last())
    }

    @Test fun failedMutationReportsErrorButLaterCommandsStillRun() = runTest {
        val store = GatedStore().apply { gate.complete(Unit); failNextSave = true }
        val errors = mutableListOf<Throwable>()
        val writer = PlaylistMutationWriter(backgroundScope, store, StandardTestDispatcher(testScheduler), errors::add)
        writer.save(playlist("Failed"))
        writer.save(playlist("Saved"))
        runCurrent()
        assertEquals(1, errors.size)
        assertEquals(setOf("Saved"), store.values.keys)
    }

    @Test fun loadIsOrderedAfterMutationsAndPropagatesReadErrors() = runTest {
        val store = GatedStore().apply { gate.complete(Unit) }
        val writer = PlaylistMutationWriter(backgroundScope, store, StandardTestDispatcher(testScheduler)) { throw it }
        writer.save(playlist("Saved"))
        val loaded = async { writer.load() }
        runCurrent()
        assertEquals(listOf("Saved"), loaded.await().map { it.name })
        store.failLoad = true
        val failure = async { runCatching { writer.load() }.exceptionOrNull() }
        runCurrent()
        assertTrue(failure.await() is IOException)
        store.failLoad = false
        writer.delete("Saved")
        runCurrent()
        assertTrue(store.values.isEmpty())
    }

    private class GatedStore : PlaylistStore {
        val gate = CompletableDeferred<Unit>()
        val values = linkedMapOf<String, M3uPlaylist>()
        val operations = mutableListOf<String>()
        var failNextSave = false
        var failLoad = false
        override suspend fun playlists(): List<M3uPlaylist> {
            if (failLoad) throw IOException("Read failed")
            return values.values.toList()
        }
        override suspend fun save(playlist: M3uPlaylist) {
            operations += "save-start:${playlist.name}"
            gate.await()
            if (failNextSave) { failNextSave = false; throw IOException("Write failed") }
            values[playlist.name] = playlist
            operations += "save-end:${playlist.name}"
        }
        override suspend fun delete(name: String) { operations += "delete:$name"; values.remove(name) }
        override suspend fun rename(oldName: String, playlist: M3uPlaylist) {
            operations += "rename:$oldName:${playlist.name}"
            values.remove(oldName)
            values[playlist.name] = playlist
        }
    }

    private fun playlist(name: String) = M3uPlaylist(name, emptyList())
}
