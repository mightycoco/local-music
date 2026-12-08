package com.localmusic.player.data.repository

import com.localmusic.player.domain.model.Song

/** Only complete metadata may identify duplicates across different source URIs. */
class DuplicateSongResolver {
    fun resolve(songs: List<Song>): List<Song> {
        val seenUris = mutableSetOf<String>()
        val seenMetadata = mutableSetOf<String>()

        return songs
            .sortedByDescending { it.dateAddedEpochSeconds }
            .filter { song ->
                // Document paths/IDs can be case-sensitive; do not lowercase a URI.
                val uriKey = song.uri.trim()
                val metadataKey = if (song.hasCompleteIdentity()) listOf(
                    song.title.normalizedKey(),
                    song.artist.normalizedKey(),
                    song.album.normalizedKey(),
                    song.durationMillis,
                    song.sizeBytes
                ).joinToString("|") else null

                val isDuplicate = uriKey in seenUris || (metadataKey != null && metadataKey in seenMetadata)
                if (!isDuplicate) {
                    seenUris += uriKey
                    if (metadataKey != null) seenMetadata += metadataKey
                }
                !isDuplicate
            }
    }

    private fun String.normalizedKey(): String = trim().lowercase()

    private fun Song.hasCompleteIdentity(): Boolean = durationMillis > 0 && sizeBytes > 0 &&
        title.isNotBlank() && artist.isKnownMetadata() && album.isKnownMetadata()

    private fun String.isKnownMetadata(): Boolean = normalizedKey().let {
        it.isNotEmpty() && it != "<unknown>" && !it.startsWith("unknown ") && it != "unknown"
    }
}
