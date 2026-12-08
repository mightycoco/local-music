package com.localmusic.player.settings

import org.junit.Assert.assertTrue
import org.junit.Test

class OpenSourceLicensesTest {
    @Test
    fun noticesIncludeMarkdownRendererAndItsEmbeddedLicenses() {
        val notices = OpenSourceLicenses.notices

        assertTrue(notices.any { it.name.contains("Multiplatform Markdown Renderer") })
        assertTrue(notices.any { it.name == "JetBrains Markdown" })
        assertTrue(notices.filter { it.licenseName == "Apache License 2.0" }
            .all { it.licenseText.contains("Apache License") })
        val composer = notices.single { it.name.startsWith("MarkdownComposer") }
        assertTrue(composer.licenseText.contains("Copyright (c) 2021 Erik Hellman"))
        assertTrue(composer.licenseText.contains("Permission is hereby granted"))
    }
}
