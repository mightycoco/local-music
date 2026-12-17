package com.localmusic.player.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.localmusic.player.ui.theme.UiAnimationTimings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ArtworkThumbnail(
    artworkUri: String?,
    modifier: Modifier = Modifier.size(48.dp),
    visualizerLevels: List<Float> = emptyList(),
    isPlaying: Boolean = false,
    preferVisualizer: Boolean = false,
    showFullCover: Boolean = false,
    allowVisualizerToggle: Boolean = false,
    onVisualizerEnabledChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val isNetworkArtwork = artworkUri.isNetworkUri()
    var bitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var isArtworkLoading by remember { mutableStateOf(artworkUri != null && !isNetworkArtwork) }
    var showVisualizer by remember { mutableStateOf(preferVisualizer || artworkUri == null) }

    LaunchedEffect(artworkUri, isNetworkArtwork) {
        isArtworkLoading = artworkUri != null && !isNetworkArtwork
        val decodedBitmap =
            artworkUri?.takeUnless { isNetworkArtwork }?.let { uri ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                            input.decodeSampledBitmap(MAX_ARTWORK_DIMENSION_PX)
                        }
                    }.getOrNull()
                }
            }
        bitmap = decodedBitmap
        showVisualizer = preferVisualizer || artworkUri == null || (!isNetworkArtwork && decodedBitmap == null)
        isArtworkLoading = false
    }

    LaunchedEffect(allowVisualizerToggle, isArtworkLoading, showVisualizer) {
        if (allowVisualizerToggle && !isArtworkLoading) {
            onVisualizerEnabledChange(showVisualizer)
        }
    }

    LaunchedEffect(preferVisualizer) { if (preferVisualizer) showVisualizer = true }

    val thumbnail = bitmap
    val canShowVisualizer = allowVisualizerToggle && showVisualizer
    val toggleModifier =
        if (allowVisualizerToggle && !isArtworkLoading) {
            Modifier.clickable(
                onClickLabel = if (showVisualizer) "Show artwork" else "Show visualizer"
            ) { showVisualizer = !showVisualizer }
        } else {
            Modifier
        }
    AnimatedContent(
        targetState = Triple(canShowVisualizer, isNetworkArtwork, thumbnail),
        modifier = modifier.then(toggleModifier),
        transitionSpec = {
            (fadeIn(animationSpec = tween(UiAnimationTimings.ARTWORK_VISUALIZER_ENTER_MILLIS)) +
                    scaleIn(initialScale = 0.96f))
                .togetherWith(
                    fadeOut(
                        animationSpec =
                            tween(
                                UiAnimationTimings
                                    .ARTWORK_VISUALIZER_EXIT_MILLIS
                            )
                    ) + scaleOut(targetScale = 1.04f)
                )
        },
        label = "artworkVisualizerToggle"
    ) { (showVisualizer, showNetworkArtwork, displayedBitmap) ->
        if (showVisualizer) {
            NoArtworkVisualizer(
                levels = visualizerLevels,
                isPlaying = isPlaying,
                modifier = Modifier.fillMaxSize()
            )
        } else if (showNetworkArtwork) {
            AsyncImage(
                model = artworkUri,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = if (showFullCover) ContentScale.Fit else ContentScale.Crop
            )
        } else if (displayedBitmap != null) {
            val image = displayedBitmap.asImageBitmap()
            // Reuse the decoded cover to tint the margins when the viewport isn't square.
            if (showFullCover) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().alpha(0.24f).blur(48.dp),
                    contentScale = ContentScale.Crop
                )
            }
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = if (showFullCover) ContentScale.Fit else ContentScale.Crop
            )
        } else {
            ArtworkPlaceholder(modifier = Modifier.fillMaxSize())
        }
    }
}

private fun String?.isNetworkUri(): Boolean =
    this?.let { Uri.parse(it).scheme?.lowercase() in setOf("http", "https") } == true

@Composable
private fun ArtworkPlaceholder(modifier: Modifier) {
    Box(
        modifier =
            modifier.background(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxSize(0.5f)
        )
    }
}

@Composable
private fun NoArtworkVisualizer(
    levels: List<Float>,
    isPlaying: Boolean,
    modifier: Modifier
) {
    val displayLevels = if (levels.isEmpty()) List(9) { 0f } else levels
    Box(
        modifier =
            modifier.background(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.extraLarge
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isPlaying) {
            val colorTransition = rememberInfiniteTransition(label = "visualizerColors")
            val colorProgress by
            colorTransition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec =
                    infiniteRepeatable(
                        animation =
                            tween(
                                durationMillis =
                                    UiAnimationTimings
                                        .VISUALIZER_COLOR_CYCLE_MILLIS,
                                easing = LinearEasing
                            )
                    ),
                label = "visualizerColorProgress"
            )
            val visualizerColor = visualizerColorAt(colorProgress)
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val barHeights =
                    displayLevels.map { level ->
                        (maxHeight.value * (0.16f + 0.68f * level.coerceIn(0f, 1f))).dp
                    }
                VisualizerBars(
                    heights = barHeights,
                    color = visualizerColor,
                    modifier = Modifier.fillMaxSize().alpha(0.88f).blur(radius = 16.dp)
                )
                VisualizerBars(
                    heights = barHeights,
                    color = visualizerColor,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            ArtworkPlaceholder(modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun VisualizerBars(heights: List<Dp>, color: Color, modifier: Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(0.82f),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        heights.forEach { height ->
            Box(
                modifier =
                    Modifier.weight(1f)
                        .padding(horizontal = 4.dp)
                        .height(height)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(color)
            )
        }
    }
}

@Composable
private fun visualizerColorAt(progress: Float): Color {
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(scheme.primary, scheme.tertiary, scheme.secondary, scheme.primary)
    val position = progress.coerceIn(0f, 1f) * (palette.size - 1)
    val index = position.toInt().coerceAtMost(palette.lastIndex - 1)
    return lerp(palette[index], palette[index + 1], position - index)
}

private fun java.io.InputStream.decodeSampledBitmap(maxDimension: Int): Bitmap? {
    val bytes = readBytes()
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimension * 2 ||
        bounds.outHeight / sampleSize > maxDimension * 2
    ) {
        sampleSize *= 2
    }
    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sampleSize }
    )
}

private const val MAX_ARTWORK_DIMENSION_PX = 1024
