package com.localmusic.player.benchmark

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/** A real, read-only SAF source available exclusively in the isolated benchmark APK. */
class BenchmarkDocumentsProvider : DocumentsProvider() {
    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor = cursor(
        projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES),
        listOf(mapOf(
            Root.COLUMN_ROOT_ID to ROOT_ID, Root.COLUMN_DOCUMENT_ID to ROOT_ID,
            Root.COLUMN_TITLE to "Benchmark library", Root.COLUMN_FLAGS to 0,
            Root.COLUMN_MIME_TYPES to "audio/wav"
        ))
    )

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        cursor(projection ?: DOCUMENT_COLUMNS, listOf(document(documentId)))

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?,
        sortOrder: String?): Cursor {
        if (parentDocumentId != ROOT_ID) throw FileNotFoundException(parentDocumentId)
        return cursor(projection ?: DOCUMENT_COLUMNS,
            if (audioFile().isFile) listOf(document(AUDIO_ID)) else emptyList())
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        parentDocumentId == ROOT_ID && documentId == AUDIO_ID

    override fun openDocument(documentId: String, mode: String,
        signal: CancellationSignal?): ParcelFileDescriptor {
        if (documentId != AUDIO_ID || mode != "r") throw FileNotFoundException(documentId)
        signal?.throwIfCanceled()
        return ParcelFileDescriptor.open(audioFile(), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun document(id: String): Map<String, Any?> = when (id) {
        ROOT_ID -> mapOf(Document.COLUMN_DOCUMENT_ID to ROOT_ID,
            Document.COLUMN_DISPLAY_NAME to "Benchmark library",
            Document.COLUMN_MIME_TYPE to Document.MIME_TYPE_DIR,
            Document.COLUMN_FLAGS to 0, Document.COLUMN_SIZE to 0L)
        AUDIO_ID -> mapOf(Document.COLUMN_DOCUMENT_ID to AUDIO_ID,
            Document.COLUMN_DISPLAY_NAME to "benchmark-silence.wav",
            Document.COLUMN_MIME_TYPE to "audio/wav", Document.COLUMN_FLAGS to 0,
            Document.COLUMN_SIZE to audioFile().length(),
            Document.COLUMN_LAST_MODIFIED to audioFile().lastModified())
        else -> throw FileNotFoundException(id)
    }

    private fun audioFile() = File(requireNotNull(context).filesDir, "benchmark-silence.wav")

    private fun cursor(columns: Array<out String>, rows: List<Map<String, Any?>>): MatrixCursor =
        MatrixCursor(columns).apply { rows.forEach { row -> addRow(columns.map(row::get).toTypedArray()) } }

    companion object {
        const val ROOT_ID = "library"
        private const val AUDIO_ID = "silence"
        private val DOCUMENT_COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
    }
}
