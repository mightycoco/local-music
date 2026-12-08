package com.localmusic.player.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun releaseNotesSelectCurrentSectionWithoutLaterOrOlderVersions() {
        val changelog = "# Changelog\n\n## 0.3.0 (minor release)\n\n- Later\n\n" +
            "## 0.2.0 (minor release)\n\n- Current\n\n### Detail\n\nDescription\n\n" +
            "## 0.1.0 (minor release)\n\n- Older\n"
        assertEquals(
            "## 0.2.0 (minor release)\n\n- Current\n\n### Detail\n\nDescription",
            releaseNotesForVersion(changelog, "0.2.0")
        )
    }

    @Test
    fun releaseNotesSupportLegacyHeadingsCrLfAndOptionalTagPrefix() {
        val changelog = "# Changelog\r\n\r\n## v0.1.0 - Unreleased\r\n\r\n- Legacy change\r\n\r\n## 0.0.1\r\n- Older\r\n"
        assertEquals("## v0.1.0 - Unreleased\r\n\r\n- Legacy change", releaseNotesForVersion(changelog, "0.1.0"))
    }

    @Test
    fun unmatchedVersionFallsBackToChangelogAndEmptyNotesHaveMessage() {
        val changelog = "\n# Changelog\n\n## 0.2.01 (minor release)\n\n- Different version\n"
        assertEquals(changelog.trim(), releaseNotesForVersion(changelog, "0.2.0"))
        assertEquals("No release notes are available.", releaseNotesForVersion(" \n ", "0.2.0"))
    }

}
