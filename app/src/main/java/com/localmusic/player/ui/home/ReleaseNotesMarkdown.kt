package com.localmusic.player.ui.home

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownAnimations

/** Native Compose rendering with GitHub-flavoured Markdown and no remote image loader. */
@Composable
internal fun ReleaseNotesMarkdown(markdown: String, modifier: Modifier = Modifier) {
    val browser = LocalUriHandler.current
    val linkHandler = remember(browser) {
        object : UriHandler {
            override fun openUri(uri: String) {
                if (Uri.parse(uri).scheme?.lowercase() in setOf("https", "http")) {
                    browser.openUri(uri)
                }
            }
        }
    }
    CompositionLocalProvider(LocalUriHandler provides linkHandler) {
        Markdown(
            content = markdown,
            modifier = modifier.fillMaxWidth(),
            typography = markdownTypography(
                h1 = MaterialTheme.typography.titleLarge,
                h2 = MaterialTheme.typography.titleMedium,
                h3 = MaterialTheme.typography.titleSmall,
                h4 = MaterialTheme.typography.titleSmall,
                h5 = MaterialTheme.typography.titleSmall,
                h6 = MaterialTheme.typography.titleSmall,
                text = MaterialTheme.typography.bodyMedium,
                paragraph = MaterialTheme.typography.bodyMedium,
                ordered = MaterialTheme.typography.bodyMedium,
                bullet = MaterialTheme.typography.bodyMedium,
                list = MaterialTheme.typography.bodyMedium
            ),
            animations = markdownAnimations(animateTextSize = { this })
        )
    }
}
