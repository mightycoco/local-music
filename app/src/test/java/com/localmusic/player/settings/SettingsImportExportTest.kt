package com.localmusic.player.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsImportExportTest {
    private val codec = SettingsImportExport()

    @Test
    fun roundTripSettingsBundle() {
        val bundle =
                SettingsBundle(
                        folderUris = listOf("content://tree/music", "content://tree/downloads"),
                        carModeEnabled = true,
                        lastSelectedSort = "NewestAdded",
                        externalArtworkDownloadEnabled = false,
                        visualizerPreferred = true,
                        crossfadeEnabled = true,
                        crossfadeDurationSeconds = 30
                )

        assertEquals(bundle, codec.parse(codec.export(bundle)))
    }

    @Test
    fun missingExternalArtworkSettingDefaultsToEnabled() {
        val parsed = codec.parse("folderUris=\ncarModeEnabled=false\nlastSelectedSort=Name\n")

        assertEquals(true, parsed.externalArtworkDownloadEnabled)
        assertEquals(false, parsed.visualizerPreferred)
        assertEquals(false, parsed.crossfadeEnabled)
        assertEquals(5, parsed.crossfadeDurationSeconds)
    }

    @Test
    fun crossfadeSettingsAcceptEndpointsAndClampOutOfRangeImports() {
        mapOf("-1" to 0, "0" to 0, "1" to 1, "30" to 30, "31" to 30).forEach { (value, expected) ->
            val parsed = codec.parse("crossfadeEnabled=true\ncrossfadeDurationSeconds=$value\n")
            assertEquals(true, parsed.crossfadeEnabled)
            assertEquals(expected, parsed.crossfadeDurationSeconds)
        }
    }

    @Test
    fun malformedCrossfadeSettingsUseDefaults() {
        listOf("", "invalid", "2.5", "99999999999999999999999").forEach { invalid ->
            val parsed = codec.parse("crossfadeEnabled=$invalid\ncrossfadeDurationSeconds=$invalid\n")
            assertEquals(false, parsed.crossfadeEnabled)
            assertEquals(5, parsed.crossfadeDurationSeconds)
        }
    }

    @Test
    fun disabledCrossfadeRetainsItsDurationInBackup() {
        val settings = SettingsBundle(emptyList(), false, "Name", crossfadeDurationSeconds = 17)
        assertEquals(settings, codec.parse(codec.export(settings)))
    }

    @Test
    fun exportClampsInvalidCrossfadeDuration() {
        val settings = SettingsBundle(emptyList(), false, "Name", crossfadeDurationSeconds = 100)
        assertEquals(30, codec.parse(codec.export(settings)).crossfadeDurationSeconds)
    }
}
