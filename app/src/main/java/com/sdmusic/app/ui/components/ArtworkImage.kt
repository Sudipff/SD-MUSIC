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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
private val YT_LETTERBOX_THUMB_REGEX = Regex(
    "^(https://i\\d*\\.ytimg\\.com/vi/[^/?#]+/)(hqdefault|sddefault)\\.(jpg|webp)$",
    RegexOption.IGNORE_CASE
)

internal fun normalizeArtworkUrl(url: String?): String {
    val trimmed = url?.trim().orEmpty()
    if (trimmed.isEmpty()) return ""
    return when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://", ignoreCase = true) -> "https://${trimmed.substring(7)}"
        else -> trimmed
    }
}

internal fun upgradeArtworkUrl(url: String, targetSizePx: Int): String {
    val normalized = normalizeArtworkUrl(url)
    if (normalized.isBlank()) return normalized
    val isGoogleCdn = normalized.contains("googleusercontent.com", ignoreCase = true) ||
        normalized.contains("ggpht.com", ignoreCase = true)
    if (!isGoogleCdn) return normalized

    val desired = when {
        targetSizePx >= 800 -> 1080
        else -> 544
    }

    GOOGLE_WH_REGEX.find(normalized)?.let { match ->
        val w = match.groupValues[1].toIntOrNull() ?: 0
        val h = match.groupValues[2].toIntOrNull() ?: 0
        if (w == h && w in 1 until desired) {
            return normalized.replaceRange(match.range, "=w$desired-h$desired")
        }
        if (w > 0 && h > 0 && minOf(w, h) < desired) {
            val ratio = desired.toDouble() / minOf(w, h).toDouble()
            val newW = (w * ratio).roundToInt().coerceAtMost(1440)
            val newH = (h * ratio).roundToInt().coerceAtMost(1440)
            return normalized.replaceRange(match.range, "=w$newW-h$newH")
        }
        return normalized
    }

    GOOGLE_S_REGEX.find(normalized)?.let { match ->
        val s = match.groupValues[1].toIntOrNull() ?: 0
        if (s in 1 until desired) {
            return normalized.replaceRange(match.range, "=s$desired")
        }
    }

    return normalized
}

internal fun buildArtworkCandidateUrls(
    url: String?,
    fallbackUrl: String?,
    targetSizePx: Int
): List<String> {
    val candidates = LinkedHashSet<String>()

    fun addExpandedCandidates(rawUrl: String) {
        val clean = normalizeArtworkUrl(rawUrl)
        if (clean.isBlank()) return

        val ytMatch = YT_LETTERBOX_THUMB_REGEX.matchEntire(clean)
        if (ytMatch != null) {
            val prefix = ytMatch.groupValues[1]
            val ext = ytMatch.groupValues[3].lowercase()
            if (targetSizePx >= 240) {
                candidates.add("${prefix}hq720.$ext")
            }
            candidates.add("${prefix}mqdefault.$ext")
            candidates.add(clean)
            return
        }

        val upgraded = upgradeArtworkUrl(clean, targetSizePx)
        if (upgraded.isNotBlank()) {
            candidates.add(upgraded)
        }
        candidates.add(clean)
    }

    if (!url.isNullOrBlank()) {
        addExpandedCandidates(url)
    }
    if (!fallbackUrl.isNullOrBlank()) {
        addExpandedCandidates(fallbackUrl)
    }
    return candidates.toList()
}

private fun isLowResYoutubeFallback(url: String): Boolean =
    url.contains("i.ytimg.com/", ignoreCase = true) &&
        (url.contains("/hqdefault.jpg", ignoreCase = true) || url.contains("/mqdefault.jpg", ignoreCase = true))

internal fun resolvePreferredTrackArtworkUrl(
    trackThumbnail: String,
    detailsThumbnail: String?
): String {
    val base = normalizeArtworkUrl(trackThumbnail)
    val detail = normalizeArtworkUrl(detailsThumbnail)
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
    decodeSizePx: Int = 256,
    fallbackUrl: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    isOffline: Boolean = false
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

    val candidateUrls = remember(url, fallbackUrl, crispDecodePx) {
        buildArtworkCandidateUrls(
            url = url,
            fallbackUrl = fallbackUrl,
            targetSizePx = if (crispDecodePx > 0) crispDecodePx else 544
        )
    }

    var candidateIndex by remember(candidateUrls) { mutableIntStateOf(0) }
    var loadFailed by remember(candidateUrls) { mutableStateOf(false) }

    val activeUrl = candidateUrls.getOrNull(candidateIndex)
    var isImageLoading by remember(candidateUrls, candidateIndex) { mutableStateOf(!activeUrl.isNullOrBlank()) }

    LaunchedEffect(isOffline, candidateUrls) {
        if (!isOffline && loadFailed && candidateUrls.isNotEmpty()) {
            candidateIndex = 0
            loadFailed = false
            isImageLoading = true
        }
    }

    val coilScale = if (contentScale == ContentScale.Fit) Scale.FIT else Scale.FILL

    val imageRequest = remember(context, activeUrl, crispDecodePx, coilScale) {
        if (activeUrl.isNullOrBlank()) null
        else {
            val scaleTag = if (coilScale == Scale.FIT) "fit" else "fill"
            val cacheKey = if (crispDecodePx > 0) "${activeUrl}_${crispDecodePx}_$scaleTag" else "${activeUrl}_$scaleTag"
            ImageRequest.Builder(context)
                .data(activeUrl)
                .memoryCacheKey(cacheKey)
                .diskCacheKey(activeUrl)
                .allowRgb565(false)
                .precision(Precision.AUTOMATIC)
                .scale(coilScale)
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
                contentScale = contentScale,
                filterQuality = FilterQuality.High,
                onLoading = { isImageLoading = true },
                onSuccess = { isImageLoading = false },
                onError = {
                    if (candidateIndex + 1 < candidateUrls.size) {
                        candidateIndex += 1
                        isImageLoading = true
                    } else {
                        isImageLoading = false
                        loadFailed = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
