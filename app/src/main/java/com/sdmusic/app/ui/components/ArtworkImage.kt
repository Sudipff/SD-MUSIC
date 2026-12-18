package com.sdmusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.sdmusic.app.ui.theme.SdFuchsia
import com.sdmusic.app.ui.theme.SdIndigo
import com.sdmusic.app.ui.theme.SdViolet
import kotlin.math.roundToInt

enum class ArtworkShape { ROUNDED, LARGE, CIRCLE }

private val ARTWORK_ROUNDED_SHAPE = RoundedCornerShape(12.dp)
private val ARTWORK_LARGE_SHAPE = RoundedCornerShape(20.dp)
private val ARTWORK_PLACEHOLDER_BRUSH = Brush.linearGradient(
    listOf(
        SdIndigo.copy(alpha = 0.24f),
        SdViolet.copy(alpha = 0.20f),
        SdFuchsia.copy(alpha = 0.22f)
    )
)
private val ARTWORK_CONTAINER_BG = Color(0x1F1E293B)

private val GOOGLE_WH_REGEX = Regex("=w(\\d+)-h(\\d+)")
private val GOOGLE_S_REGEX = Regex("=s(\\d+)(?=[-?&#]|$)")

internal fun upgradeArtworkUrl(url: String, targetSizePx: Int): String {
    if (url.isBlank()) return url
    val isGoogleCdn = url.contains("googleusercontent.com", ignoreCase = true) ||
        url.contains("ggpht.com", ignoreCase = true)
    if (!isGoogleCdn) return url

    val desired = when {
        targetSizePx >= 800 -> 1080
        else -> 544
    }

    GOOGLE_WH_REGEX.find(url)?.let { match ->
        val w = match.groupValues[1].toIntOrNull() ?: 0
        val h = match.groupValues[2].toIntOrNull() ?: 0
        if (w in 1 until desired || h in 1 until desired) {
            return url.replaceRange(match.range, "=w$desired-h$desired")
        }
        return url
    }

    GOOGLE_S_REGEX.find(url)?.let { match ->
        val s = match.groupValues[1].toIntOrNull() ?: 0
        if (s in 1 until desired) {
            return url.replaceRange(match.range, "=s$desired")
        }
    }

    return url
}

private fun isLowResYoutubeFallback(url: String): Boolean =
    url.contains("i.ytimg.com/", ignoreCase = true) && url.contains("/hqdefault.jpg", ignoreCase = true)

internal fun resolvePreferredTrackArtworkUrl(
    trackThumbnail: String,
    detailsThumbnail: String?
): String {
    val base = trackThumbnail.trim()
    val detail = detailsThumbnail?.trim().orEmpty()
    if (base.isBlank()) return detail
    if (detail.isBlank()) return base
    if (isLowResYoutubeFallback(base) && !isLowResYoutubeFallback(detail)) {
        return detail
    }
    return base
}

@Composable
fun ArtworkImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: ArtworkShape = ArtworkShape.ROUNDED,
    fallbackIconSize: Dp = 24.dp,
    decodeSizePx: Int = 256
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val clipShape: Shape = when (shape) {
        ArtworkShape.CIRCLE -> CircleShape
        ArtworkShape.LARGE -> ARTWORK_LARGE_SHAPE
        ArtworkShape.ROUNDED -> ARTWORK_ROUNDED_SHAPE
    }

    val crispDecodePx = remember(decodeSizePx, density) {
        if (decodeSizePx <= 0) 0
        else (decodeSizePx * (density / 1.75f).coerceAtLeast(1.25f))
            .roundToInt()
            .coerceIn(256, 1080)
    }

    val resolvedUrl = remember(url, crispDecodePx) {
        if (url.isNullOrBlank()) null
        else upgradeArtworkUrl(url, if (crispDecodePx > 0) crispDecodePx else 544)
    }

    var loadFailed by remember(resolvedUrl) { mutableStateOf(false) }
    var isImageLoading by remember(resolvedUrl) { mutableStateOf(!resolvedUrl.isNullOrBlank()) }

    val imageRequest = remember(context, resolvedUrl, crispDecodePx) {
        if (resolvedUrl.isNullOrBlank()) null
        else {
            val cacheKey = if (crispDecodePx > 0) "${resolvedUrl}_$crispDecodePx" else resolvedUrl
            ImageRequest.Builder(context)
                .data(resolvedUrl)
                .memoryCacheKey(cacheKey)
                .diskCacheKey(resolvedUrl)
                .allowRgb565(false)
                .precision(Precision.AUTOMATIC)
                .scale(Scale.FIT)
                .crossfade(100)
                .apply {
                    if (crispDecodePx > 0) size(crispDecodePx)
                }
                .build()
        }
    }

    Box(
        modifier = modifier
            .clip(clipShape)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), clipShape)
            .background(ARTWORK_CONTAINER_BG)
            .background(ARTWORK_PLACEHOLDER_BRUSH),
        contentAlignment = Alignment.Center
    ) {
        if (imageRequest == null || loadFailed) {
            Icon(
                imageVector = if (shape == ArtworkShape.CIRCLE) Icons.Rounded.Person else Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(fallbackIconSize)
            )
        }

        if (imageRequest != null && !loadFailed) {
            if (isImageLoading) {
                ShimmerBox(
                    modifier = Modifier.fillMaxSize(),
                    shape = clipShape
                )
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                onLoading = { isImageLoading = true },
                onSuccess = { isImageLoading = false },
                onError = {
                    isImageLoading = false
                    loadFailed = true
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
