package com.localmusic.player.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticRedactionTest {
    @Test
    fun redactsArbitraryHierarchicalUriSchemesAndParenthesizedPaths() {
        assertEquals(
            "Could not open <redacted-uri>",
            redactDiagnosticMessage("Could not open custom+scheme://host/media(track).mp3?token=secret")
        )
    }

    @Test
    fun redactsOpaqueUrisAndUnixAndWindowsFilesystemPaths() {
        assertEquals(
            "Failed for <redacted-uri> and <redacted-path>",
            redactDiagnosticMessage("Failed for content://private/item and /storage/emulated/0/Music/song.mp3")
        )
        assertEquals(
            "Missing <redacted-path>",
            redactDiagnosticMessage("Missing C:\\Users\\Arne\\Music\\song.mp3")
        )
    }

    @Test
    fun preservesOrdinaryExceptionTextAndBoundsIt() {
        assertEquals("Invalid argument", redactDiagnosticMessage("Invalid argument"))
        assertEquals(180, redactDiagnosticMessage("x".repeat(240)).length)
    }
}
