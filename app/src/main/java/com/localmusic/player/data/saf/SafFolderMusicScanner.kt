package com.localmusic.player.data.saf

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.localmusic.player.data.mediastore.MusicScanResult
import com.localmusic.player.data.mediastore.MusicScanner
import com.localmusic.player.domain.model.Song
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Recursively scans user-selected SAF folders for supported local audio files. */
class SafFolderMusicScanner(
        private val context: Context,
        private val sourceStore: SafFolderSourceStore,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : MusicScanner {
    override suspend fun changeToken(): String? =
        if (sourceStore.folders().isEmpty()) "no-saf-folders" else null

    override suspend fun scan(): MusicScanResult =
            withContext(ioDispatcher) {
                val songs = mutableListOf<Song>()
                var isComplete = true
                sourceStore.folders().forEach { folderUri ->
                    val root = DocumentFile.fromTreeUri(context, Uri.parse(folderUri))
                    if (root == null || !root.exists() || !root.canRead()) {
                        isComplete = false
                    } else {
                        root.walkAudioFiles(songs)
                    }
                }
                MusicScanResult(songs, isComplete)
            }

    private suspend fun DocumentFile.walkAudioFiles(songs: MutableList<Song>) {
        val pending = ArrayDeque<Uri>()
        val visited = mutableSetOf<String>()
        pending.add(uri)
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val directory = pending.removeLast()
            if (!visited.add(directory.toString())) continue
            // DocumentFile getters swallow provider failures and each causes another
            // query. Read required metadata together, and propagate failed/partial
            // cursor operations so an unavailable child cannot be treated as deleted.
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                directory, DocumentsContract.getDocumentId(directory)
            )
            val cursor = context.contentResolver.query(childrenUri, CHILD_PROJECTION, null, null, null)
                ?: throw java.io.IOException("Could not read a selected music folder")
            cursor.use {
                if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING, false)) {
                    throw java.io.IOException("A selected music folder is still loading. Try refreshing again.")
                }
                val idColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val typeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                val modifiedColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (it.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = it.getString(idColumn) ?: throw java.io.IOException("A selected folder returned an invalid document")
                    val mimeType = it.getString(typeColumn) ?: throw java.io.IOException("A document's type could not be read")
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(directory, id)
                    if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                        pending.add(childUri)
                    } else {
                        val fileName = it.getString(nameColumn) ?: throw java.io.IOException("A document's name could not be read")
                        toSongOrNull(
                            childUri, fileName, mimeType,
                            if (it.isNull(sizeColumn)) 0 else it.getLong(sizeColumn),
                            if (it.isNull(modifiedColumn)) 0 else it.getLong(modifiedColumn)
                        )?.let(songs::add)
                    }
                }
            }
        }
    }

    private fun toSongOrNull(uri: Uri, fileName: String, mimeType: String, size: Long, modifiedAt: Long): Song? {
        if (!mimeType.isSupportedAudioMimeType() && !fileName.hasSupportedAudioExtension())
                return null

        val title = fileName.substringBeforeLast('.', fileName).ifBlank { fileName }
        // Unknown timestamps stay stable across rescans instead of rewriting the row
        // and making the same file appear newly added on every launch.
        val dateAdded = modifiedAt.coerceAtLeast(0L) / 1_000L

        return Song(
                id = "saf:${uri}",
                fileName = fileName,
                title = title,
                artist = "Unknown Artist",
                album = "Unknown Album",
                genre = "Unknown Genre",
                durationMillis = 0L,
                dateAddedEpochSeconds = dateAdded,
                folderName = uri.path.orEmpty().substringBeforeLast('/').substringAfterLast('/'),
                uri = uri.toString(),
                mimeType = mimeType,
                sizeBytes = size.coerceAtLeast(0L)
        )
    }

    private fun String.isSupportedAudioMimeType(): Boolean = lowercase() in supportedMimeTypes

    private fun String.hasSupportedAudioExtension(): Boolean =
            supportedAudioExtensions.any { extension -> endsWith(extension, ignoreCase = true) }

    private companion object {
        val CHILD_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val supportedMimeTypes =
                setOf(
                        "audio/mpeg",
                        "audio/mp4",
                        "audio/aac",
                        "audio/flac",
                        "audio/wav",
                        "audio/x-wav",
                        "audio/ogg",
                        "audio/opus",
                        "audio/aiff",
                        "audio/x-aiff"
                )
        val supportedAudioExtensions =
                setOf(".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".opus", ".aiff", ".aif")
    }
}
