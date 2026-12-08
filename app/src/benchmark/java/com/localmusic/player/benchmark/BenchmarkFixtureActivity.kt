package com.localmusic.player.benchmark

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Log
import android.widget.TextView
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.util.UnstableApi
import androidx.room.withTransaction
import com.localmusic.player.AppGraph
import com.localmusic.player.data.database.PlaylistEntity
import com.localmusic.player.data.database.SongEntity
import com.localmusic.player.data.mediastore.CompositeMusicScanner
import com.localmusic.player.data.mediastore.MediaStoreMusicScanner
import com.localmusic.player.data.saf.SafFolderMusicScanner
import com.localmusic.player.data.saf.SharedPreferencesSafFolderSourceStore
import com.localmusic.player.playlist.M3uPlaylist
import com.localmusic.player.playlist.M3uPlaylistCodec
import com.localmusic.player.playlist.M3uPlaylistEntry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Test fixture compiled exclusively into the isolated .benchmark application. */
@UnstableApi
class BenchmarkFixtureActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply { text = "Preparing benchmark fixture…" }
        setContentView(status)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { seedFixture() }
                status.text = "Benchmark fixture ready"
                status.contentDescription = "benchmark-fixture-ready"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("BenchmarkFixture", "Fixture preparation failed", error)
                status.text = "Benchmark fixture failed: ${error.message}"
                status.contentDescription = "benchmark-fixture-failed"
            }
        }
    }

    private suspend fun seedFixture() {
        check(packageName.endsWith(".benchmark")) { "Fixture must use its isolated application ID" }
        val count = intent.getIntExtra("songs", 0).also { require(it in 0..50_000) }
        val queueSize = intent.getIntExtra("queue", 0).also { require(it in 0..minOf(count, 1_000)) }
        val coverCount = intent.getIntExtra("covers", 0).also { require(it in 0..2_000) }
        val application = applicationContext
        listOf("local-music-sources", "local-music-library", "local-music-playlists",
            "local-music-playback", "local-music-artwork", "local-music-car-mode", "local-music-refresh")
            .forEach { check(getSharedPreferences(it, MODE_PRIVATE).edit().clear().commit()) }
        check(getSharedPreferences("local-music-artwork", MODE_PRIVATE).edit()
            .putBoolean("external_artwork_download_enabled", false).commit())
        val coverDirectory = File(filesDir, "artwork").apply { mkdirs() }
        coverDirectory.listFiles().orEmpty().forEach { it.delete() }
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        val covers = try {
            List(coverCount) { index -> File(coverDirectory, "benchmark-$index.art").also { file ->
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } }
        } finally { bitmap.recycle() }
        val audio = File(filesDir, "benchmark-silence.wav").also(::writeSilence)
        val baseUri = Uri.fromFile(audio).toString()
        fun song(index: Int) = SongEntity(
            id = "benchmark:$index", fileName = "track-$index.wav",
            title = "Benchmark song ${index.toString().padStart(5, '0')}",
            artist = "Artist ${index % 500}", album = "Album ${index / 10}",
            genre = "Genre ${index % 10}", albumArtist = "Artist ${index % 500}",
            composer = "Composer ${index % 50}", year = 2025, comments = "", description = "",
            durationMillis = 1_000, dateAddedEpochSeconds = 1_700_000_000L + index,
            folderName = "Folder ${index / 100}", uri = "$baseUri#track-$index", mimeType = "audio/wav",
            sizeBytes = audio.length(), playCount = index % 10, lastPlayedEpochMillis = null,
            isFavourite = index % 10 == 0,
            artworkUri = covers.takeIf { it.isNotEmpty() }?.let { Uri.fromFile(it[index % it.size]).toString() }
        )
        val database = AppGraph.database(application)
        database.withTransaction {
            database.songDao().deleteAll()
            database.playlistDao().all().forEach { database.playlistDao().delete(it.name) }
            for (first in 0 until count step 500) {
                database.songDao().upsertAll((first until minOf(first + 500, count)).map(::song))
            }
            val queue = M3uPlaylist(M3uPlaylist.QUEUE_NAME, (0 until queueSize).map { index ->
                val item = song(index)
                M3uPlaylistEntry(item.title, item.artist, 1, item.uri)
            })
            database.playlistDao().upsert(PlaylistEntity(queue.name, M3uPlaylistCodec().export(queue)))
        }
        // A configured, readable SAF source exercises the real nullable-token cache path.
        // Macrobenchmark's own Android/media files change MediaStore's global generation,
        // so a MediaStore-only cache would correctly rescan and remove synthetic rows.
        val treeUri = DocumentsContract.buildTreeDocumentUri(
            "$packageName.benchmark.documents", BenchmarkDocumentsProvider.ROOT_ID
        )
        application.grantUriPermission(packageName, treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        check(DocumentFile.fromTreeUri(application, treeUri)?.canRead() == true) {
            "The benchmark SAF directory is not readable"
        }
        check(getSharedPreferences("local-music-sources", MODE_PRIVATE).edit()
            .putStringSet("saf_folder_uris", setOf(treeUri.toString())).commit())
        val sources = SharedPreferencesSafFolderSourceStore(getSharedPreferences("local-music-sources", MODE_PRIVATE))
        val scanner = CompositeMusicScanner(listOf(
            MediaStoreMusicScanner(contentResolver, applicationContext = application),
            SafFolderMusicScanner(application, sources)
        ))
        // Exercise production cached SAF launch without a rescan deleting synthetic rows.
        // Commit synchronously because the harness stops this process after the ready signal.
        check(getSharedPreferences("local-music-refresh", MODE_PRIVATE).edit()
            .putLong("completed_at", System.currentTimeMillis())
            .putString("source_token", scanner.changeToken()).commit())
    }

    private fun writeSilence(file: File) {
        val sampleBytes = 8_000 * 2
        val bytes = ByteBuffer.allocate(44 + sampleBytes).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + sampleBytes).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8_000).putInt(16_000)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(sampleBytes)
        file.writeBytes(bytes.array())
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
