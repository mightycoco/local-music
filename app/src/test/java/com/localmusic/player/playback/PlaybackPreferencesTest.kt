package com.localmusic.player.playback

import com.localmusic.player.playlist.FakeSharedPreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackPreferencesTest {
    @Test fun defaultsAndLastPlayedSelectionRemainIndependent() {
        val preferences = PlaybackPreferences(FakeSharedPreferences())
        assertEquals(CrossfadeSettings(false, 5), preferences.crossfadeSettings())
        preferences.setLastPlayedSongUri("content://music/one")
        preferences.setCrossfadeSettings(CrossfadeSettings(true, 30))
        assertEquals("content://music/one", preferences.lastPlayedSongUri())
        preferences.setLastPlayedSongUri(null)
        assertEquals(CrossfadeSettings(true, 30), preferences.crossfadeSettings())
    }

    @Test fun validDurationsPersistAcrossPreferenceInstancesAndDisablingRetainsThem() {
        listOf(0, 1, 30).forEach { seconds ->
            val storage = FakeSharedPreferences()
            val preferences = PlaybackPreferences(storage)
            preferences.setCrossfadeSettings(CrossfadeSettings(true, seconds))
            preferences.setCrossfadeEnabled(false)
            assertEquals(CrossfadeSettings(false, seconds), PlaybackPreferences(storage).crossfadeSettings())
        }
    }

    @Test fun invalidSettingsAreClampedAndMalformedStoredTypesUseDefaults() {
        val storage = FakeSharedPreferences()
        val preferences = PlaybackPreferences(storage)
        preferences.setCrossfadeDurationSeconds(-1)
        assertEquals(0, preferences.crossfadeSettings().durationSeconds)
        preferences.setCrossfadeDurationSeconds(Int.MAX_VALUE)
        assertEquals(30, preferences.crossfadeSettings().durationSeconds)
        storage.edit().putString("crossfade_enabled", "true").putString("crossfade_duration_seconds", "9").apply()
        assertEquals(CrossfadeSettings(), preferences.crossfadeSettings())
        storage.edit().putInt("crossfade_duration_seconds", -4).apply()
        assertEquals(0, preferences.crossfadeSettings().durationSeconds)
    }

    @Test fun observingReadsAtomicSettingsAndReleasesItsListenerOnCancellation() = runTest {
        val storage = FakeSharedPreferences()
        val preferences = PlaybackPreferences(storage)
        val observed = mutableListOf<CrossfadeSettings>()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            preferences.observeCrossfadeSettings().collect(observed::add)
        }
        runCurrent()
        assertEquals(1, storage.listenerCount)
        PlaybackPreferences(storage).setCrossfadeSettings(CrossfadeSettings(true, 23))
        runCurrent()
        preferences.setLastPlayedSongUri("content://music/one")
        runCurrent()
        assertEquals(listOf(CrossfadeSettings(), CrossfadeSettings(true, 23)), observed)
        job.cancel()
        runCurrent()
        assertEquals(0, storage.listenerCount)
    }

    @Test fun outstandingCastOwnershipPersistsAndMalformedMarkersFailClosed() {
        val storage = FakeSharedPreferences()
        val preferences = PlaybackPreferences(storage)
        assertFalse(preferences.castSessionTerminationUnconfirmed())
        assertTrue(preferences.setCastSessionTerminationUnconfirmed(true))
        assertTrue(PlaybackPreferences(storage).castSessionTerminationUnconfirmed())
        assertTrue(preferences.setCastSessionTerminationUnconfirmed(false))
        assertFalse(PlaybackPreferences(storage).castSessionTerminationUnconfirmed())
        storage.edit().putString("cast_session_termination_unconfirmed", "invalid").apply()
        assertTrue(preferences.castSessionTerminationUnconfirmed())
    }
}
