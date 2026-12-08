package com.localmusic.player.domain.usecase

import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.domain.model.Song
import com.localmusic.player.domain.repository.MusicRepository
import com.localmusic.player.domain.repository.StreamSourceResolver

/** Streams the whole persisted library, independent of the visible paging window. */
class ExportMusicLibraryUseCase(private val repository: MusicRepository) {
    suspend operator fun invoke(output: Appendable) {
        output.appendLine("#EXTM3U")
        repository.forEachSongBatch { songs ->
            songs.forEach { song ->
                val artist = song.artist.replace('\n', ' ').replace('\r', ' ')
                val title = song.title.replace('\n', ' ').replace('\r', ' ')
                output.appendLine("#EXTINF:${song.durationMillis / 1000},$artist - $title")
                output.appendLine(song.uri)
            }
        }
    }
}

/** Resolves a direct stream or playlist URL before persisting its playable entries. */
class ImportStreamSourceUseCase(
    private val resolver: StreamSourceResolver,
    private val repository: MusicRepository
) {
    suspend operator fun invoke(sourceUrl: String): List<Song> =
        repository.upsertStreamStations(resolver.resolve(sourceUrl))
}

/** Converts a radio-directory result into a persisted, playable stream. */
class SaveRadioStationUseCase(private val repository: MusicRepository) {
    suspend operator fun invoke(station: RadioStation): Song =
        repository.upsertStreamStations(listOf(station.toStreamStation())).first()
}
