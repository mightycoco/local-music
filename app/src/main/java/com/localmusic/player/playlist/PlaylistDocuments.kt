package com.localmusic.player.playlist

import java.io.IOException
import java.io.Reader

/** Limits selected documents before parsing and reports oversized input as a recoverable error. */
fun Reader.readPlaylistText(maxCharacters: Int = 4 * 1024 * 1024): String {
    val output = StringBuilder(minOf(maxCharacters, 8192))
    val buffer = CharArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return output.toString()
        if (output.length + count > maxCharacters) throw IOException("Playlist file is too large")
        output.append(buffer, 0, count)
    }
}
