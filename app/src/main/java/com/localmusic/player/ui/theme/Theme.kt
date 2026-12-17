package com.localmusic.player.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal object Spacing {
    val tight = 4.dp
    val related = 8.dp
    val page = 16.dp
    val section = 24.dp
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF006D77),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA2EFF4),
    onPrimaryContainer = Color(0xFF004E56),
    inversePrimary = Color(0xFF80D5DD),
    secondary = Color(0xFF405F61),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCEE9EA),
    onSecondaryContainer = Color(0xFF26474A),
    tertiary = Color(0xFF8A5032),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDBC9),
    onTertiaryContainer = Color(0xFF67381F),
    background = Color(0xFFF7FAF8),
    onBackground = Color(0xFF181D1D),
    surface = Color(0xFFF7FAF8),
    onSurface = Color(0xFF181D1D),
    surfaceVariant = Color(0xFFDBE5E4),
    onSurfaceVariant = Color(0xFF414B4B),
    surfaceBright = Color(0xFFF7FAF8),
    surfaceDim = Color(0xFFD6DDDC),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F5F3),
    surfaceContainer = Color(0xFFE9F0EE),
    surfaceContainerHigh = Color(0xFFE3EBE9),
    surfaceContainerHighest = Color(0xFFDDE5E4),
    inverseSurface = Color(0xFF2C3231),
    inverseOnSurface = Color(0xFFEDF3F1),
    outline = Color(0xFF6F7978),
    outlineVariant = Color(0xFFBFC9C8)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFAD79),
    onPrimary = Color(0xFF502400),
    primaryContainer = Color(0xFF71360C),
    onPrimaryContainer = Color(0xFFFFDBC6),
    inversePrimary = Color(0xFF914C1E),
    secondary = Color(0xFFE7BFA6),
    onSecondary = Color(0xFF432B1D),
    secondaryContainer = Color(0xFF5C4130),
    onSecondaryContainer = Color(0xFFFFDCC5),
    tertiary = Color(0xFF88D3D9),
    onTertiary = Color(0xFF00363B),
    tertiaryContainer = Color(0xFF004E56),
    onTertiaryContainer = Color(0xFFA2EFF4),
    background = Color(0xFF141311),
    onBackground = Color(0xFFEAE3DD),
    surface = Color(0xFF141311),
    onSurface = Color(0xFFEAE3DD),
    surfaceVariant = Color(0xFF51453E),
    onSurfaceVariant = Color(0xFFD5C5BB),
    surfaceBright = Color(0xFF3B3835),
    surfaceDim = Color(0xFF141311),
    surfaceContainerLowest = Color(0xFF0F0E0C),
    surfaceContainerLow = Color(0xFF1C1A18),
    surfaceContainer = Color(0xFF23211E),
    surfaceContainerHigh = Color(0xFF2D2A27),
    surfaceContainerHighest = Color(0xFF383430),
    inverseSurface = Color(0xFFEAE3DD),
    inverseOnSurface = Color(0xFF322F2B),
    outline = Color(0xFFA0948B),
    outlineVariant = Color(0xFF51453E)
)

enum class AppThemeMode(val label: String) {
    FollowSystem("System"),
    Dark("Dark"),
    Light("Light")
}

@Composable
fun LocalMusicTheme(
    themeMode: AppThemeMode = AppThemeMode.FollowSystem,
    dynamicColorEnabled: Boolean = false,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        AppThemeMode.FollowSystem -> isSystemInDarkTheme()
        AppThemeMode.Dark -> true
        AppThemeMode.Light -> false
    }
    val colors = if (dynamicColorEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) DarkColors else LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
