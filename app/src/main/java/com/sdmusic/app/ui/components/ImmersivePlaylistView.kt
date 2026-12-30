package com.sdmusic.app.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask
import com.sdmusic.app.data.model.PlaylistDownloadState
import com.sdmusic.app.data.model.PlaylistDownloadStatus
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.GLASS_BLUR_RADIUS
import com.sdmusic.app.ui.theme.GlassContrastIcon
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.glassFrostedAlpha
import com.sdmusic.app.ui.theme.glassPrimaryTextColor
import com.sdmusic.app.ui.theme.glassSpecularStrength
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberGlassTextShadow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val PlaylistDominantColorCache = LruCache<String, Int>(48)
private val DOWNLOAD_ACCENT_CYAN = Color(0xFF0EA5E9)
private val DOWNLOAD_DONE_GREEN = Color(0xFF22C55E)

/**
 * Extracts a rich dominant color from a playlist artwork URL using Coil + lightweight HSV tuning,
 * cached in memory for instant smooth transitions across playlist opens.
 */
@Composable
fun rememberPlaylistDominantColor(
    artworkUrls: List<String>,
    fallbackColor: Color = MaterialTheme.colorScheme.background
): Color {
    val context = LocalContext.current
    val isDark = isSdDarkTheme()
    val seedUrl = remember(artworkUrls) {
        artworkUrls.firstOrNull { it.isNotBlank() }?.let(::normalizeArtworkUrl).orEmpty()
    }
    var extractedArgb by remember(seedUrl) {
        mutableStateOf(if (seedUrl.isNotBlank()) PlaylistDominantColorCache.get(seedUrl) else null)
    }

    LaunchedEffect(seedUrl) {
        if (seedUrl.isBlank() || PlaylistDominantColorCache.get(seedUrl) != null) {
            if (seedUrl.isNotBlank()) extractedArgb = PlaylistDominantColorCache.get(seedUrl)
            return@LaunchedEffect
        }
        val colorInt = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(seedUrl)
                    .allowHardware(false)
                    .size(48)
                    .scale(Scale.FILL)
                    .build()
                val result = context.imageLoader.execute(request)
                val bitmap = (result as? SuccessResult)?.drawable?.let { drawable ->
                    if (drawable is android.graphics.drawable.BitmapDrawable) {
                        drawable.bitmap
                    } else {
                        null
                    }
                } ?: return@runCatching null
                sampleDominantArgb(bitmap)
            }.getOrNull()
        }
        if (colorInt != null) {
            PlaylistDominantColorCache.put(seedUrl, colorInt)
            extractedArgb = colorInt
        }
    }

    val targetColor = remember(extractedArgb, isDark, fallbackColor) {
        val raw = extractedArgb
        if (raw == null) {
            if (isDark) Color(0xFF2B2210) else fallbackColor
        } else {
            val hsv = FloatArray(3)
            AndroidColor.colorToHSV(raw, hsv)
            if (isDark) {
                // Deep moody rich tint matching screenshot atmosphere (e.g. warm amber-olive, deep navy, wine).
                hsv[1] = hsv[1].coerceIn(0.42f, 0.80f)
                hsv[2] = hsv[2].coerceIn(0.18f, 0.28f)
                Color(AndroidColor.HSVToColor(hsv))
            } else {
                val tinted = AndroidColor.HSVToColor(floatArrayOf(hsv[0], hsv[1].coerceIn(0.25f, 0.55f), 0.92f))
                Color(ColorUtils.blendARGB(fallbackColor.toArgb(), tinted, 0.20f))
            }
        }
    }

    val animatedBg by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 360),
        label = "playlist_dominant_bg"
    )
    return animatedBg
}

private fun sampleDominantArgb(bitmap: Bitmap): Int? {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 2 || h < 2) return null
    val stepX = (w / 12).coerceAtLeast(1)
    val stepY = (h / 12).coerceAtLeast(1)
    var rSum = 0.0
    var gSum = 0.0
    var bSum = 0.0
    var weightSum = 0.0
    val hsv = FloatArray(3)
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val px = bitmap.getPixel(x, y)
            if (AndroidColor.alpha(px) > 180) {
                AndroidColor.colorToHSV(px, hsv)
                val sat = hsv[1]
                val v = hsv[2]
                // Weight vibrant mid-tone pixels higher so black/white borders don't wash out the mood color.
                if (v > 0.12f && v < 0.95f) {
                    val weight = 0.25 + (sat * 1.45) + (1f - kotlin.math.abs(v - 0.55f)) * 0.4
                    rSum += AndroidColor.red(px) * weight
                    gSum += AndroidColor.green(px) * weight
                    bSum += AndroidColor.blue(px) * weight
                    weightSum += weight
                }
            }
            x += stepX
        }
        y += stepY
    }
    if (weightSum <= 0.0) return null
    return AndroidColor.rgb(
        (rSum / weightSum).toInt().coerceIn(0, 255),
        (gSum / weightSum).toInt().coerceIn(0, 255),
        (bSum / weightSum).toInt().coerceIn(0, 255)
    )
}

/**
 * Resolves up to 4 collage artwork URLs for the edge-to-edge 2×2 playlist hero header.
 */
fun resolvePlaylistCollageUrls(
    trackThumbnails: List<String>,
    fallbackThumbnail: String? = null
): List<String> {
    val distinct = trackThumbnails
        .map(::normalizeArtworkUrl)
        .filter { it.isNotBlank() }
        .distinct()
    return when {
        distinct.size >= 4 -> distinct.take(4)
        distinct.size == 3 -> listOf(distinct[0], distinct[1], distinct[2], distinct[0])
        distinct.size == 2 -> listOf(distinct[0], distinct[1], distinct[1], distinct[0])
        distinct.size == 1 -> listOf(distinct[0])
        !fallbackThumbnail.isNullOrBlank() -> listOf(normalizeArtworkUrl(fallbackThumbnail)).filter { it.isNotBlank() }
        else -> emptyList()
    }
}

/**
 * Full-bleed edge-to-edge playlist hero header matching the reference screenshot:
 * 2×2 artwork collage fading seamlessly into the dominant tinted background with
 * centered title (preserving app's existing typography size), author, and metadata line.
 */
@Composable
fun ImmersivePlaylistHeroHeader(
    title: String,
    author: String?,
    metaLine: String,
    collageUrls: List<String>,
    surfaceColor: Color,
    heroHeight: Dp,
    titleStyle: TextStyle = MaterialTheme.typography.titleLarge,
    description: String? = null,
    trackCountLabel: String,
    canPlay: Boolean,
    canShuffle: Boolean,
    allDownloaded: Boolean = false,
    isDownloadingAny: Boolean = false,
    playlistDownloadStatus: PlaylistDownloadStatus? = null,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onDownloadAll: (() -> Unit)? = null,
    onPauseDownloadAll: (() -> Unit)? = null,
    onResumeDownloadAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val context = LocalContext.current
    val primaryText = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
    val secondaryText = if (isDark) Color.White.copy(alpha = 0.88f) else MaterialTheme.colorScheme.onSurfaceVariant
    val mutedText = if (isDark) Color.White.copy(alpha = 0.68f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight)
                .background(surfaceColor)
                .testTag("playlist_hero_poster")
        ) {
            // 2×2 Collage (or single cover / empty placeholder)
            when {
                collageUrls.size >= 4 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            CollageTile(url = collageUrls[0], context = context, modifier = Modifier.weight(1f).fillMaxHeight())
                            CollageTile(url = collageUrls[1], context = context, modifier = Modifier.weight(1f).fillMaxHeight())
                        }
                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            CollageTile(url = collageUrls[2], context = context, modifier = Modifier.weight(1f).fillMaxHeight())
                            CollageTile(url = collageUrls[3], context = context, modifier = Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
                collageUrls.isNotEmpty() -> {
                    CollageTile(url = collageUrls.first(), context = context, modifier = Modifier.fillMaxSize())
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                        surfaceColor
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = primaryText.copy(alpha = 0.45f),
                            modifier = Modifier.size(64.dp)
                        )
                    }
                }
            }

            // Top header bar provides the translucent dark glass veil above the poster

            // Smooth bottom fade blending collage seamlessly into dominant tinted background
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.36f to surfaceColor.copy(alpha = 0.14f),
                                0.62f to surfaceColor.copy(alpha = 0.62f),
                                0.84f to surfaceColor.copy(alpha = 0.92f),
                                1.00f to surfaceColor
                            )
                        )
                    )
            )

            // Centered Title, Author, and Meta positioned at lower hero fade (keeping existing app text sizes)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = titleStyle,
                    fontWeight = FontWeight.ExtraBold,
                    color = primaryText,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!author.isNullOrBlank()) {
                    Text(
                        text = author,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = secondaryText,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedText,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Centered 3-button action row matching exact screenshot button sizes:
        // [ 52dp Shuffle circle ]  [ 52dp-tall wide solid Play pill ]  [ 52dp Download circle ]
        Spacer(modifier = Modifier.height(6.dp))
        val secondaryCircleBg = if (isDark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.08f)
        val secondaryCircleBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
        val playBg = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
        val playContent = if (isDark) Color(0xFF111111) else MaterialTheme.colorScheme.surface

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Shuffle circular dark glass button (52dp)
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(secondaryCircleBg.copy(alpha = if (canShuffle) secondaryCircleBg.alpha else 0.05f))
                    .border(0.8.dp, secondaryCircleBorder, CircleShape)
                    .clickable(
                        enabled = canShuffle,
                        role = Role.Button,
                        onClick = onShuffle
                    )
                    .testTag("playlist_shuffle_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle play",
                    tint = primaryText.copy(alpha = if (canShuffle) 1f else 0.38f),
                    modifier = Modifier.size(22.dp)
                )
            }

            // Center wide solid Play pill button (52dp tall, min 132dp wide)
            Surface(
                onClick = onPlay,
                enabled = canPlay,
                shape = CircleShape,
                color = if (canPlay) playBg else playBg.copy(alpha = 0.38f),
                contentColor = playContent,
                modifier = Modifier
                    .height(52.dp)
                    .widthIn(min = 132.dp)
                    .testTag("playlist_play_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Play",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Right Download circular button (52dp) with live queue status & pause/resume
            if (onDownloadAll != null || playlistDownloadStatus != null) {
                val dlState = playlistDownloadStatus?.state ?: when {
                    isDownloadingAny -> PlaylistDownloadState.DOWNLOADING
                    allDownloaded -> PlaylistDownloadState.COMPLETED
                    else -> PlaylistDownloadState.NONE
                }
                val isClickable = when (dlState) {
                    PlaylistDownloadState.DOWNLOADING,
                    PlaylistDownloadState.QUEUED -> onPauseDownloadAll != null
                    PlaylistDownloadState.PAUSED -> onResumeDownloadAll != null || onDownloadAll != null
                    PlaylistDownloadState.COMPLETED -> false
                    PlaylistDownloadState.PARTIAL,
                    PlaylistDownloadState.NONE -> canPlay && onDownloadAll != null
                }
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(secondaryCircleBg.copy(alpha = if (canPlay || isClickable) secondaryCircleBg.alpha else 0.05f))
                        .border(0.8.dp, secondaryCircleBorder, CircleShape)
                        .clickable(
                            enabled = isClickable,
                            role = Role.Button,
                            onClick = {
                                when (dlState) {
                                    PlaylistDownloadState.DOWNLOADING,
                                    PlaylistDownloadState.QUEUED -> onPauseDownloadAll?.invoke()
                                    PlaylistDownloadState.PAUSED -> (onResumeDownloadAll ?: onDownloadAll)?.invoke()
                                    else -> onDownloadAll?.invoke()
                                }
                            }
                        )
                        .testTag("playlist_download_all_button"),
                    contentAlignment = Alignment.Center
                ) {
                    when (dlState) {
                        PlaylistDownloadState.DOWNLOADING,
                        PlaylistDownloadState.QUEUED -> {
                            val ringProgress = playlistDownloadStatus?.progress ?: 0f
                            if (ringProgress > 0.01f) {
                                CircularProgressIndicator(
                                    progress = { ringProgress.coerceIn(0f, 1f) },
                                    color = DOWNLOAD_ACCENT_CYAN,
                                    trackColor = DOWNLOAD_ACCENT_CYAN.copy(alpha = 0.25f),
                                    strokeWidth = 2.6.dp,
                                    modifier = Modifier.size(30.dp)
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = DOWNLOAD_ACCENT_CYAN,
                                    strokeWidth = 2.4.dp,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            Icon(
                                imageVector = if (onPauseDownloadAll != null) Icons.Rounded.Pause else Icons.Rounded.ArrowDownward,
                                contentDescription = if (onPauseDownloadAll != null) "Pause playlist download" else "Downloading playlist",
                                tint = DOWNLOAD_ACCENT_CYAN,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        PlaylistDownloadState.PAUSED -> {
                            val ringProgress = playlistDownloadStatus?.progress ?: 0f
                            CircularProgressIndicator(
                                progress = { ringProgress.coerceIn(0.05f, 1f) },
                                color = SdAccentAmber,
                                trackColor = SdAccentAmber.copy(alpha = 0.25f),
                                strokeWidth = 2.6.dp,
                                modifier = Modifier.size(30.dp)
                            )
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Resume playlist download",
                                tint = SdAccentAmber,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        PlaylistDownloadState.COMPLETED -> Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(DOWNLOAD_DONE_GREEN),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "All tracks downloaded",
                                tint = Color(0xFF0A0F0A),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        PlaylistDownloadState.PARTIAL -> {
                            val ringProgress = playlistDownloadStatus?.progress ?: 0f
                            CircularProgressIndicator(
                                progress = { ringProgress.coerceIn(0.05f, 1f) },
                                color = DOWNLOAD_DONE_GREEN,
                                trackColor = DOWNLOAD_ACCENT_CYAN.copy(alpha = 0.28f),
                                strokeWidth = 2.4.dp,
                                modifier = Modifier.size(30.dp)
                            )
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = "Download remaining tracks",
                                tint = DOWNLOAD_ACCENT_CYAN,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        PlaylistDownloadState.NONE -> Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    if (canPlay) DOWNLOAD_ACCENT_CYAN
                                    else DOWNLOAD_ACCENT_CYAN.copy(alpha = 0.35f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = "Download playlist",
                                tint = Color(0xFF0A141D),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.size(52.dp))
            }
        }

        // Left-aligned description + bold track count matching screenshot
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = description?.takeIf { it.isNotBlank() } ?: "No description",
                style = MaterialTheme.typography.bodySmall,
                color = mutedText,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = trackCountLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = primaryText
            )
        }
    }
}

@Composable
private fun CollageTile(
    url: String,
    context: android.content.Context,
    modifier: Modifier = Modifier
) {
    val request = remember(context, url) {
        ImageRequest.Builder(context)
            .data(url)
            .crossfade(220)
            .diskCacheKey(url)
            .scale(Scale.FILL)
            .size(540)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

/**
 * Floating Liquid Glass top controls overlaid on the playlist hero & scrolling tracks:
 * - Left: 48.dp circular glass Back button
 * - Right: single pill-shaped glass capsule housing up to 3 icons (e.g. Heart, Search, MoreVert)
 * Plus an animated expandable glass search bar when Search is active.
 */
@Composable
fun PlaylistFloatingGlassTopBar(
    backdropBlurState: BackdropBlurState,
    onBack: () -> Unit,
    searchQuery: String,
    isSearchOpen: Boolean,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    title: String = "Playlist",
    fallbackBackgroundColor: Color = Color.Unspecified,
    scrollFraction: Float = 0f,
    maxContentWidth: Dp = Dp.Unspecified,
    primaryActionIcon: (@Composable () -> Unit)? = null,
    moreActionSlot: (@Composable () -> Unit)? = null,
    showSearchAction: Boolean = true,
    backButtonTestTag: String = "playlist_detail_back_button",
    searchButtonTestTag: String = "playlist_detail_search_button",
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val iconColor = glassPrimaryTextColor(isDark)
    val glassTextShadow = rememberGlassTextShadow(isDark)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(isSearchOpen) {
        if (isSearchOpen) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    BackHandler(enabled = isSearchOpen) {
        onToggleSearch()
    }

    LiquidGlassTopHeaderBar(
        backdropBlurState = backdropBlurState,
        fallbackBackgroundColor = fallbackBackgroundColor,
        blurRadius = 18.dp,
        scrollFraction = scrollFraction,
        modifier = modifier.testTag("playlist_top_header")
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .then(
                    if (maxContentWidth != Dp.Unspecified) Modifier.widthIn(max = maxContentWidth)
                    else Modifier
                )
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Left: Circular Liquid Glass Back button (48.dp)
                GlossyGlassSurface(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(backButtonTestTag),
                    shape = CircleShape,
                    shadowElevation = 10.dp,
                    frostedAlpha = glassFrostedAlpha(isDark),
                    forceDarkGlass = isDark,
                    specularStrength = glassSpecularStrength(isDark),
                    backdropBlurState = backdropBlurState,
                    blurRadius = GLASS_BLUR_RADIUS
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(role = Role.Button, onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        GlassContrastIcon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = iconColor,
                            isDark = isDark,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Header Title matching AnalyticsTopHeaderBar
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(shadow = glassTextShadow),
                    fontWeight = FontWeight.ExtraBold,
                    color = iconColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("playlist_top_header_title")
                )

                // Right: Pill-shaped Liquid Glass 3-icon capsule (48.dp height)
                if (primaryActionIcon != null || showSearchAction || moreActionSlot != null) {
                    GlossyGlassSurface(
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("playlist_detail_actions_pill"),
                        shape = CircleShape,
                        shadowElevation = 10.dp,
                        frostedAlpha = glassFrostedAlpha(isDark),
                        forceDarkGlass = isDark,
                        specularStrength = glassSpecularStrength(isDark),
                        backdropBlurState = backdropBlurState,
                        blurRadius = GLASS_BLUR_RADIUS
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            primaryActionIcon?.invoke()
                            if (showSearchAction) {
                                IconButton(
                                    onClick = onToggleSearch,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag(searchButtonTestTag)
                                ) {
                                    GlassContrastIcon(
                                        imageVector = if (isSearchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                                        contentDescription = if (isSearchOpen) "Close search" else "Search in playlist",
                                        tint = iconColor,
                                        isDark = isDark,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            moreActionSlot?.invoke()
                        }
                    }
                }
            }

        AnimatedVisibility(
            visible = isSearchOpen,
            enter = fadeIn(tween(180)) + expandVertically(tween(200)),
            exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
        ) {
            GlossyGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("playlist_in_list_search_bar"),
                shape = CircleShape,
                shadowElevation = 10.dp,
                frostedAlpha = glassFrostedAlpha(isDark),
                specularStrength = glassSpecularStrength(isDark),
                backdropBlurState = backdropBlurState,
                blurRadius = GLASS_BLUR_RADIUS
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = iconColor.copy(alpha = 0.78f),
                        modifier = Modifier.size(19.dp)
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search tracks in playlist...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = iconColor.copy(alpha = 0.56f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = iconColor),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Clear,
                                contentDescription = "Clear search",
                                tint = iconColor.copy(alpha = 0.78f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * Clean borderless playlist track row matching the reference screenshot:
 * 48.dp rounded thumbnail, title, optional downloaded indicator circle + artist subtitle,
 * subtle divider below text area, optional trailing action, and 48.dp overflow menu button.
 */
@Composable
fun ImmersivePlaylistTrackRow(
    title: String,
    artistSubtitle: String,
    artworkUrl: String?,
    isCurrent: Boolean,
    isDownloaded: Boolean = false,
    downloadTask: DownloadTask? = null,
    onClick: () -> Unit,
    menuButton: @Composable () -> Unit,
    trailingExtra: (@Composable () -> Unit)? = null,
    rowTestTag: String? = null,
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val primaryText = when {
        isCurrent -> MaterialTheme.colorScheme.primary
        isDark -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    val secondaryText = when {
        isCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        isDark -> Color.White.copy(alpha = 0.68f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (rowTestTag != null) Modifier.testTag(rowTestTag) else Modifier)
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.14f else 0.10f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ArtworkImage(
                url = artworkUrl,
                contentDescription = title,
                modifier = Modifier.size(48.dp),
                shape = ArtworkShape.ROUNDED,
                decodeSizePx = 180
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (downloadTask != null && downloadTask.status.isActiveOrPending) {
                        TrackDownloadBadge(
                            isDownloaded = isDownloaded,
                            task = downloadTask,
                            size = 14.dp
                        )
                    } else if (isDownloaded) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(if (isDark) Color.White else MaterialTheme.colorScheme.onSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = "Downloaded",
                                tint = if (isDark) Color(0xFF121212) else MaterialTheme.colorScheme.surface,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                    val statusPrefix = when (downloadTask?.status) {
                        DownloadStatus.DOWNLOADING -> "${(downloadTask.progress.coerceIn(0f, 1f) * 100).roundToInt()}% · "
                        DownloadStatus.QUEUED -> "Queued · "
                        DownloadStatus.PAUSED -> "Paused · "
                        DownloadStatus.FAILED -> "Failed · "
                        else -> ""
                    }
                    Text(
                        text = if (statusPrefix.isNotEmpty()) "$statusPrefix$artistSubtitle" else artistSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            trailingExtra?.invoke()
            menuButton()
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 80.dp, end = 18.dp),
            thickness = 0.5.dp,
            color = dividerColor
        )
    }
}
