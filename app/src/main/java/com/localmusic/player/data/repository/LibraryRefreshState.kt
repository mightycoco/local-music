package com.localmusic.player.data.repository

import android.content.SharedPreferences

data class LibraryRefreshSnapshot(val completedAtMillis: Long, val sourceToken: String?)

interface LibraryRefreshState {
    fun read(): LibraryRefreshSnapshot?
    fun completed(snapshot: LibraryRefreshSnapshot)
}

/** Only complete reconciliations may suppress a subsequent automatic scan. */
class SharedPreferencesLibraryRefreshState(private val preferences: SharedPreferences) : LibraryRefreshState {
    override fun read(): LibraryRefreshSnapshot? {
        val completedAt = preferences.getLong("completed_at", 0L)
        return completedAt.takeIf { it > 0 }?.let {
            LibraryRefreshSnapshot(it, preferences.getString("source_token", null))
        }
    }

    override fun completed(snapshot: LibraryRefreshSnapshot) {
        preferences.edit().putLong("completed_at", snapshot.completedAtMillis)
            .putString("source_token", snapshot.sourceToken).apply()
    }
}
