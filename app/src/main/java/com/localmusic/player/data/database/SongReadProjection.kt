package com.localmusic.player.data.database

import androidx.room.TypeConverter
import com.localmusic.player.domain.model.SongSource

/** Room constructs Song directly while storage bookkeeping stays in SongEntity. */
internal const val SONG_READ_COLUMNS =
    "id, fileName, title, artist, album, genre, albumArtist, composer, year, comments, " +
        "description, durationMillis, dateAddedEpochSeconds, folderName, uri, mimeType, " +
        "sizeBytes, playCount, lastPlayedEpochMillis, isFavourite, sourceType AS source, artworkUri"

/** Preserve the fallback used by older persisted data without annotating the domain model. */
class SongSourceConverter {
    @TypeConverter
    fun fromStorage(value: String): SongSource =
        SongSource.entries.firstOrNull { it.name == value } ?: SongSource.LOCAL
}
