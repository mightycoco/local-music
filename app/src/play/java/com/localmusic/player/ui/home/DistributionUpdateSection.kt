package com.localmusic.player.ui.home

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri

/** Play distributes updates itself. This variant contains no APK installer. */
@Composable
internal fun DistributionUpdateSection() {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    SettingsActionRow(
        title = "Check for updates",
        summary = if (failed) "Could not open Google Play. Tap to try again." else "Opens Google Play",
        isError = failed,
        icon = Icons.Outlined.SystemUpdate,
        indicator = Icons.AutoMirrored.Outlined.OpenInNew,
        onClick = {
            failed = false
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=${context.packageName}".toUri()))
            } catch (_: ActivityNotFoundException) {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW,
                        "https://play.google.com/store/apps/details?id=${context.packageName}".toUri()))
                }.onFailure { failed = true }
            }
        }
    )
}
