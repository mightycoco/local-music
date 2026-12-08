package com.localmusic.player.playlist

import java.io.IOException
import java.io.StringReader
import org.junit.Assert.*
import org.junit.Test

class PlaylistDocumentsTest {
    @Test fun acceptsBoundaryAndRejectsOversizedInputWithoutTruncating() {
        assertEquals("1234", StringReader("1234").readPlaylistText(4))
        try {
            StringReader("12345").readPlaylistText(4)
            fail("Oversized content must not silently become a partial playlist")
        } catch (expected: IOException) {
            assertEquals("Playlist file is too large", expected.message)
        }
    }
}
