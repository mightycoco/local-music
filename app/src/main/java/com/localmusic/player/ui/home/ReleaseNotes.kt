package com.localmusic.player.ui.home

internal fun releaseNotesForVersion(changelog: String, version: String): String {
    val heading = Regex("(?m)^##[ \\t]+v?${Regex.escape(version)}(?:[ \\t].*)?\\r?$").find(changelog)
        ?: return changelog.trim().ifBlank { "No release notes are available." }
    val nextHeading = Regex("(?m)^##[ \\t]+").find(changelog, heading.range.last + 1)
    return changelog.substring(heading.range.first, nextHeading?.range?.first ?: changelog.length).trim()
}
