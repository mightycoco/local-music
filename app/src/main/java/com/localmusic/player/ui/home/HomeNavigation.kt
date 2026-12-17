package com.localmusic.player.ui.home

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localmusic.player.ui.theme.Spacing

internal val navigationDestinations = listOf(
    HomeScreenDestination.Home,
    HomeScreenDestination.NowPlaying,
    HomeScreenDestination.Playlists,
    HomeScreenDestination.Favourites,
    HomeScreenDestination.Settings
)

private fun HomeScreenDestination.icon(selected: Boolean): ImageVector = when (this) {
    HomeScreenDestination.Home -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    HomeScreenDestination.NowPlaying -> if (selected) Icons.Filled.PlayCircle else Icons.Outlined.PlayCircle
    HomeScreenDestination.Playlists ->
        if (selected) Icons.AutoMirrored.Filled.PlaylistPlay else Icons.AutoMirrored.Outlined.PlaylistPlay
    HomeScreenDestination.Favourites -> if (selected) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
    HomeScreenDestination.Settings -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
    else -> error("Only top-level destinations have navigation icons")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScaffold(
    destination: HomeScreenDestination,
    navigate: (HomeScreenDestination) -> Unit,
    miniPlayer: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val typing = WindowInsets.ime.getBottom(density) > 0
    val topLevel = destination in navigationDestinations
    val noInsets = WindowInsets(0, 0, 0, 0)
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val rail = topLevel && maxWidth >= 600.dp
        val short = maxHeight < 480.dp
        val labels = density.fontScale <= 1.1f && (if (rail) !short else maxWidth >= 480.dp)
        Row(Modifier.fillMaxSize()) {
            if (rail) {
                NavigationRail(windowInsets = noInsets) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        navigationDestinations.forEach { item ->
                            val selected = item == destination
                            NavigationRailItem(
                                modifier = Modifier.semantics { contentDescription = item.label },
                                selected = selected,
                                onClick = { navigate(item) },
                                icon = { Icon(item.icon(selected), contentDescription = null) },
                                label = if (labels) ({ NavigationLabel(item.label) }) else null
                            )
                        }
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = noInsets,
                topBar = {
                    if (topLevel && !short && !typing &&
                        destination != HomeScreenDestination.NowPlaying && destination != HomeScreenDestination.Settings
                    ) {
                        TopAppBar(
                            title = {
                                Text(
                                    if (destination == HomeScreenDestination.Home) "Library" else destination.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            windowInsets = noInsets
                        )
                    }
                },
                bottomBar = {
                    if (topLevel && !typing) {
                        Column {
                            if (destination != HomeScreenDestination.NowPlaying) miniPlayer()
                            if (!rail) {
                                NavigationBar(windowInsets = noInsets) {
                                    navigationDestinations.forEach { item ->
                                        val selected = item == destination
                                        NavigationBarItem(
                                            modifier = Modifier.semantics { contentDescription = item.label },
                                            selected = selected,
                                            onClick = { navigate(item) },
                                            icon = { Icon(item.icon(selected), contentDescription = null) },
                                            label = if (labels) ({ NavigationLabel(item.label) }) else null
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                // Resizing can briefly measure the window at zero width. Material 3 ListItem
                // subtracts its icons and padding before measuring the text, so keep a
                // minimum page width through that pass without disposing the current page.
                Column(
                    Modifier.fillMaxSize().padding(padding)
                        .padding(horizontal = Spacing.page).requiredWidthIn(min = 240.dp)
                ) {
                    content()
                }
            }
        }
    }
}

// The item itself supplies the same accessible name in both labeled and icon-only layouts.
@Composable
private fun NavigationLabel(label: String) {
    Text(label, modifier = Modifier.clearAndSetSemantics {})
}
