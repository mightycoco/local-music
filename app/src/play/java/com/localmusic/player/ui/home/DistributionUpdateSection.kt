package com.localmusic.player.ui.home

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri

/** Play distributes updates itself; this variant contains no APK installer. */
@Composable
internal fun DistributionUpdateSection() {
    val context = LocalContext.current
    OutlinedButton(onClick = {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=${context.packageName}".toUri()))
        } catch (_: ActivityNotFoundException) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW,
                    "https://play.google.com/store/apps/details?id=${context.packageName}".toUri()))
            }
        }
    }) { Text("Check for updates in Google Play") }
}
