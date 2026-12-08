package com.localmusic.player.artwork

import com.localmusic.player.domain.model.Song
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ArtworkCoordinatorTest {
    @Test fun visibleAndCurrentSongRequestsAreMergedBeforeTheWorkerRuns() = runTest {
        val requested = mutableListOf<String>()
        val coordinator = ArtworkCoordinator(backgroundScope,
            local = { requested += it.id; "cover:${it.id}" }, remote = { null }, allowRemote = { false },
            dispatcher = StandardTestDispatcher(testScheduler))
        coordinator.request((1..8).map(::song))
        coordinator.request(listOf(song(9)))
        runCurrent()
        assertEquals((1..9).map(Int::toString), requested)
        assertEquals(9, coordinator.artwork.value.size)
    }

    @Test fun everyVisibleLocalMissCanReceiveARemoteAttempt() = runTest {
        val remoteIds = mutableListOf<String>()
        val coordinator = ArtworkCoordinator(backgroundScope,
            local = { null }, remote = { remoteIds += it.id; "cover:${it.id}" }, allowRemote = { true },
            dispatcher = StandardTestDispatcher(testScheduler))
        coordinator.request((1..12).map(::song))
        runCurrent()
        assertEquals((1..12).map(Int::toString), remoteIds)
        assertEquals(12, coordinator.artwork.value.size)
    }

    @Test fun evictedRemoteCandidatesRemainEligibleWhenRequestedAgain() = runTest {
        val remoteIds = mutableListOf<String>()
        val coordinator = ArtworkCoordinator(backgroundScope,
            local = { null }, remote = { remoteIds += it.id; null }, allowRemote = { true },
            dispatcher = StandardTestDispatcher(testScheduler))
        coordinator.request((1..100).map(::song))
        runCurrent()
        assertEquals(64, remoteIds.size)
        assertFalse("1" in remoteIds)
        coordinator.request(listOf(song(1)))
        runCurrent()
        assertEquals("1", remoteIds.last())
        assertEquals(65, remoteIds.size)
    }

    @Test fun resetDuringLocalWorkRejectsOldCoverAndKeepsNewRequest() = runTest {
        lateinit var coordinator: ArtworkCoordinator
        coordinator = ArtworkCoordinator(backgroundScope,
            local = {
                if (it.id == "1") {
                    coordinator.reset()
                    coordinator.request(listOf(song(2)))
                }
                "cover:${it.id}"
            }, remote = { null }, allowRemote = { false },
            dispatcher = StandardTestDispatcher(testScheduler))
        coordinator.request(listOf(song(1)))
        runCurrent()
        assertEquals(mapOf("2" to "cover:2"), coordinator.artwork.value)
    }

    @Test fun resetDuringRemoteWorkPreservesTheNextGeneration() = runTest {
        lateinit var coordinator: ArtworkCoordinator
        coordinator = ArtworkCoordinator(backgroundScope,
            local = { null }, remote = {
                if (it.id == "1") {
                    coordinator.reset()
                    coordinator.request(listOf(song(2)))
                }
                "cover:${it.id}"
            }, allowRemote = { true }, dispatcher = StandardTestDispatcher(testScheduler))
        coordinator.request(listOf(song(1)))
        runCurrent()
        assertEquals(mapOf("2" to "cover:2"), coordinator.artwork.value)
    }

    @Test fun disabledRemoteCandidateCanBeRetriedWhenEnabled() = runTest {
        var enabled = false
        var localCalls = 0
        val coordinator = ArtworkCoordinator(backgroundScope,
            local = { localCalls++; null }, remote = { "remote:${it.id}" }, allowRemote = { enabled },
            dispatcher = StandardTestDispatcher(testScheduler))
        coordinator.request(listOf(song(1)))
        runCurrent()
        assertTrue(coordinator.artwork.value.isEmpty())
        enabled = true
        coordinator.request(listOf(song(1)))
        runCurrent()
        assertEquals("remote:1", coordinator.artwork.value["1"])
        assertEquals(1, localCalls)
    }

    @Test fun earlierMissingCoversDoNotStarveLaterCandidates() = runTest {
        val requested = mutableListOf<String>()
        val coordinator = ArtworkCoordinator(backgroundScope,
            local = { requested += it.id; null }, remote = { null }, allowRemote = { false },
            dispatcher = StandardTestDispatcher(testScheduler))
        val songs = (1..100).map(::song)
        coordinator.request(songs)
        runCurrent()
        coordinator.request(songs)
        runCurrent()
        assertEquals(songs.map(Song::id), requested)
    }

    @Test fun cachedStateIsBoundedAndEvictedVisibleCoversCanBeLoadedAgain() = runTest {
        var loads = 0
        val coordinator = ArtworkCoordinator(backgroundScope,
            local = { loads++; "cover:${it.id}" }, remote = { error("No remote lookup expected") },
            allowRemote = { false }, dispatcher = StandardTestDispatcher(testScheduler))
        (1..576).map(::song).chunked(64).forEach {
            coordinator.request(it)
            runCurrent()
        }
        assertEquals(512, coordinator.artwork.value.size)
        assertFalse(coordinator.artwork.value.containsKey("1"))
        coordinator.request(listOf(song(1)))
        runCurrent()
        assertEquals("cover:1", coordinator.artwork.value["1"])
        assertEquals(577, loads)
    }

    @Test fun resetRejectsAnOldRemoteResult() = runTest {
        lateinit var coordinator: ArtworkCoordinator
        coordinator = ArtworkCoordinator(backgroundScope,
            local = { null }, remote = { coordinator.reset(); "stale-cover" }, allowRemote = { true },
            dispatcher = StandardTestDispatcher(testScheduler))
        coordinator.request(listOf(song(1)))
        runCurrent()
        assertTrue(coordinator.artwork.value.isEmpty())
    }

    @Test fun localCacheIdentitySeparatesUnknownAlbumsAndSourceChanges() {
        val lookup = ArtworkLookup()
        val first = song(1)
        assertNotEquals(lookup.sourceCacheKey(first), lookup.sourceCacheKey(song(2)))
        assertNotEquals(lookup.sourceCacheKey(first), lookup.sourceCacheKey(first.copy(sizeBytes = 12)))
        assertEquals(lookup.sourceCacheKey(first), lookup.sourceCacheKey(first.copy(isFavourite = true)))
    }

    private fun song(number: Int) = Song(number.toString(), title = "Track", artist = "Unknown Artist",
        album = "Unknown Album", durationMillis = 0, dateAddedEpochSeconds = 0,
        folderName = "Music", uri = "content://music/$number")
}
