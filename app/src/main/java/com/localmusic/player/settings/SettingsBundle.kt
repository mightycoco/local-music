package com.localmusic.player.settings

data class SettingsBundle(
        val folderUris: List<String>,
        val carModeEnabled: Boolean,
        val lastSelectedSort: String,
        val externalArtworkDownloadEnabled: Boolean = true,
        val visualizerPreferred: Boolean = false,
        val crossfadeEnabled: Boolean = false,
        val crossfadeDurationSeconds: Int = 5
)
