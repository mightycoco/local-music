package com.localmusic.player.playback

import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

data class CrossfadeSettings(
    val enabled: Boolean = false,
    val durationSeconds: Int = DEFAULT_DURATION_SECONDS
) {
    fun validated(): CrossfadeSettings = copy(durationSeconds = durationSeconds.coerceIn(0, MAX_DURATION_SECONDS))

    companion object {
        const val DEFAULT_DURATION_SECONDS = 5
        const val MAX_DURATION_SECONDS = 30
    }
}

/** Durable playback selection, settings, and outstanding remote ownership. */
class PlaybackPreferences(private val sharedPreferences: SharedPreferences) {
    fun lastPlayedSongUri(): String? = sharedPreferences.getString(KEY_LAST_PLAYED_SONG_URI, null)

    fun setLastPlayedSongUri(uri: String?) {
        sharedPreferences.edit().apply {
            if (uri == null) remove(KEY_LAST_PLAYED_SONG_URI)
            else putString(KEY_LAST_PLAYED_SONG_URI, uri)
        }.apply()
    }

    fun crossfadeSettings(): CrossfadeSettings {
        // One snapshot keeps related values consistent and tolerates malformed stored types.
        val values = sharedPreferences.all
        return CrossfadeSettings(
            enabled = values[KEY_CROSSFADE_ENABLED] as? Boolean ?: false,
            durationSeconds = values[KEY_CROSSFADE_DURATION_SECONDS] as? Int
                ?: CrossfadeSettings.DEFAULT_DURATION_SECONDS
        ).validated()
    }

    fun setCrossfadeSettings(settings: CrossfadeSettings) = synchronized(sharedPreferences) {
        val validated = settings.validated()
        sharedPreferences.edit()
            .putBoolean(KEY_CROSSFADE_ENABLED, validated.enabled)
            .putInt(KEY_CROSSFADE_DURATION_SECONDS, validated.durationSeconds)
            .apply()
    }

    fun setCrossfadeEnabled(enabled: Boolean) = synchronized(sharedPreferences) {
        setCrossfadeSettings(crossfadeSettings().copy(enabled = enabled))
    }

    fun setCrossfadeDurationSeconds(seconds: Int) = synchronized(sharedPreferences) {
        setCrossfadeSettings(crossfadeSettings().copy(durationSeconds = seconds))
    }

    /** Each subscriber owns its listener; cancelling the service/UI job removes it. */
    fun observeCrossfadeSettings(): Flow<CrossfadeSettings> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == KEY_CROSSFADE_ENABLED || key == KEY_CROSSFADE_DURATION_SECONDS) {
                trySend(crossfadeSettings())
            }
        }
        sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(crossfadeSettings())
        awaitClose { sharedPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().distinctUntilChanged()

    fun castSessionTerminationUnconfirmed(): Boolean {
        val values = sharedPreferences.all
        return if (KEY_CAST_TERMINATION_UNCONFIRMED in values) {
            values[KEY_CAST_TERMINATION_UNCONFIRMED] as? Boolean ?: true
        } else false
    }

    /** Confirm persistence before allowing a receiver operation; false means it must not start. */
    fun setCastSessionTerminationUnconfirmed(unconfirmed: Boolean): Boolean =
        sharedPreferences.edit().putBoolean(KEY_CAST_TERMINATION_UNCONFIRMED, unconfirmed).commit()

    private companion object {
        const val KEY_LAST_PLAYED_SONG_URI = "last_played_song_uri"
        const val KEY_CROSSFADE_ENABLED = "crossfade_enabled"
        const val KEY_CROSSFADE_DURATION_SECONDS = "crossfade_duration_seconds"
        const val KEY_CAST_TERMINATION_UNCONFIRMED = "cast_session_termination_unconfirmed"
    }
}
