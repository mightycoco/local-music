package com.localmusic.player.data.saf

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SafFolderMusicScannerTest {
    private lateinit var provider: FolderProvider
    private lateinit var scanner: SafFolderMusicScanner

    @Before fun setup() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        provider = FolderProvider()
        val resolver = ContentResolver.wrap(provider)
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getContentResolver() = resolver
            override fun checkCallingOrSelfUriPermission(uri: Uri, modeFlags: Int) = PackageManager.PERMISSION_GRANTED
        }
        scanner = SafFolderMusicScanner(context, object : SafFolderSourceStore {
            override fun folders() = listOf("content://test.documents/tree/root")
            override fun add(folderUri: String) = false
            override fun remove(folderUri: String) = false
        })
    }

    @Test fun childMetadataComesFromOneCursorAndUnknownDatesStayStable() = runBlocking {
        val first = scanner.scan()
        val second = scanner.scan()
        assertTrue(first.isComplete)
        assertEquals(2, first.songs.size)
        assertEquals(first.songs, second.songs)
        assertEquals(0L, first.songs.first().dateAddedEpochSeconds)
        assertEquals(0, provider.individualChildQueries)
        assertEquals(2, provider.childrenQueries)
    }

    @Test fun failedOrIncompleteChildrenCannotProduceCompleteScan() = runBlocking {
        for (mode in listOf("throw", "null", "loading", "missing-type")) {
            provider.failure = mode
            try {
                scanner.scan()
                fail("$mode must fail the scan rather than remove cached songs")
            } catch (_: IOException) { }
        }
    }

    private class FolderProvider : ContentProvider() {
        var failure: String? = null
        var individualChildQueries = 0
        var childrenQueries = 0
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
            val columns = projection ?: error("Projection is required")
            val children = uri.lastPathSegment == "children"
            if (children) {
                childrenQueries++
                if (failure == "throw") throw IOException("Provider unavailable")
                if (failure == "null") return null
            } else if (DocumentsContract.getDocumentId(uri) != "root") individualChildQueries++
            return MatrixCursor(columns).apply {
                if (children && failure == "loading") {
                    extras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) }
                }
                val ids = if (children) listOf("root/one.mp3", "root/two.mp3") else listOf("root")
                ids.forEach { id ->
                    addRow(columns.map { column ->
                        when (column) {
                            Document.COLUMN_DOCUMENT_ID -> id
                            Document.COLUMN_DISPLAY_NAME -> id.substringAfterLast('/')
                            Document.COLUMN_MIME_TYPE -> if (!children) Document.MIME_TYPE_DIR
                                else if (failure == "missing-type") null else "audio/mpeg"
                            Document.COLUMN_SIZE -> 100L
                            Document.COLUMN_LAST_MODIFIED -> null
                            Document.COLUMN_FLAGS -> 0
                            else -> null
                        }
                    }.toTypedArray())
                }
            }
        }
        override fun getType(uri: Uri): String = Document.MIME_TYPE_DIR
        override fun insert(uri: Uri, values: ContentValues?): Uri? = error("Read only")
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = error("Read only")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = error("Read only")
    }
}
