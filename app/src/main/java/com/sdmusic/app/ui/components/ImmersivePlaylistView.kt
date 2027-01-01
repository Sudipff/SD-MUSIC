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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask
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

internal val PlaylistDominantColorCache = LruCache<String, Int>(48)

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

internal fun sampleDominantArgb(bitmap: Bitmap): Int? {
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
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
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

        // Centered 2-button action row: [ 52dp Shuffle circle ]  [ 52dp-tall wide solid Play pill ]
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

        }
    }
}

/**
 * Lightweight display model shared by playlist search overlays across Library and Playlist Detail screens.
 */
@Immutable
data class PlaylistSearchTrackItem(
    val key: String,
    val videoId: String,
    val title: String,
    val artistSubtitle: String,
    val artworkUrl: String?,
    val isCurrent: Boolean = false,
    val isDownloaded: Boolean = false,
    val downloadTask: DownloadTask? = null,
    val sizeLabel: String = ""
)

/**
 * Distraction-free full-screen playlist search view matching the minimal dark reference layout:
 * - Covers the entire screen edge-to-edge (hiding header, hero, mini-player, and navigation bar).
 * - Minimal top search row: back chevron, borderless "Search" input, and close/clear X button.
 * - Clean scrollable track list with square rounded thumbnails, title/artist, and 3-dot overflow menu.
 */
@Composable
fun PlaylistSearchFullScreenOverlay(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    items: List<PlaylistSearchTrackItem>,
    onItemClick: (Int) -> Unit,
    onItemMenuClick: (Int) -> Unit,
    emptyFilteredMessage: String = "No matching tracks in this playlist.",
    emptyPlaylistMessage: String = "This playlist has no tracks yet.",
    hasAnyPlaylistTracks: Boolean = true,
    maxContentWidth: Dp = Dp.Unspecified,
    backHandlerEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val backgroundColor = if (isDark) Color.Black else MaterialTheme.colorScheme.background
    val primaryText = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
    val secondaryText = if (isDark) Color.White.copy(alpha = 0.68f) else MaterialTheme.colorScheme.onSurfaceVariant
    val placeholderColor = if (isDark) Color.White.copy(alpha = 0.56f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LaunchedEffect(Unit) {
        runCatching {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    BackHandler(enabled = backHandlerEnabled) {
        keyboardController?.hide()
        onClose()
    }

    Surface(
        color = backgroundColor,
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .testTag("playlist_search_fullscreen_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top distraction-free search bar row: [ < ]  Search input  [ X ]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .then(
                        if (maxContentWidth != Dp.Unspecified) Modifier.widthIn(max = maxContentWidth)
                        else Modifier
                    )
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        keyboardController?.hide()
                        onClose()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("playlist_search_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Close search",
                        tint = primaryText,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Normal,
                            color = placeholderColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 17.sp,
                            color = primaryText
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("playlist_in_list_search_bar")
                    )
                }

                IconButton(
                    onClick = {
                        if (searchQuery.isNotEmpty()) {
                            onSearchQueryChange("")
                            runCatching { focusRequester.requestFocus() }
                        } else {
                            keyboardController?.hide()
                            onClose()
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("playlist_search_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = if (searchQuery.isNotEmpty()) "Clear search" else "Close search",
                        tint = primaryText,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.6.dp,
                color = if (isDark) Color.White.copy(alpha = 0.12f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
            )

            // Search results list
            if (items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (hasAnyPlaylistTracks) Icons.Rounded.SearchOff else Icons.Rounded.MusicOff,
                            contentDescription = null,
                            tint = secondaryText.copy(alpha = 0.7f),
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (hasAnyPlaylistTracks && searchQuery.isNotBlank()) emptyFilteredMessage else emptyPlaylistMessage,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = primaryText.copy(alpha = 0.88f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .then(
                            if (maxContentWidth != Dp.Unspecified) Modifier.widthIn(max = maxContentWidth)
                            else Modifier
                        )
                        .testTag("playlist_search_results_list"),
                    contentPadding = PaddingValues(bottom = navBottom + 16.dp)
                ) {
                    itemsIndexed(
                        items = items,
                        key = { _, item -> item.key }
                    ) { index, item ->
                        val titleColor = if (item.isCurrent) MaterialTheme.colorScheme.primary else primaryText
                        val subtitleColor = if (item.isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else secondaryText
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (item.isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.14f else 0.10f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    keyboardController?.hide()
                                    onItemClick(index)
                                }
                                .testTag("playlist_search_result_row_${item.videoId}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 66.dp)
                                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                ArtworkImage(
                                    url = item.artworkUrl,
                                    contentDescription = item.title,
                                    modifier = Modifier.size(50.dp),
                                    shape = ArtworkShape.ROUNDED,
                                    decodeSizePx = 180
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.5.sp),
                                        fontWeight = FontWeight.SemiBold,
                                        color = titleColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (item.isDownloaded || (item.downloadTask != null && item.downloadTask.status.isActiveOrPending)) {
                                            TrackDownloadBadge(
                                                isDownloaded = item.isDownloaded,
                                                task = item.downloadTask,
                                                size = 14.dp
                                            )
                                        }
                                        val subtitleWithSize = listOfNotNull(
                                            item.artistSubtitle.takeIf { it.isNotBlank() },
                                            item.sizeLabel.takeIf { it.isNotBlank() }
                                        ).joinToString(" · ")
                                        Text(
                                            text = subtitleWithSize,
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                            color = subtitleColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onItemMenuClick(index) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Track options for ${item.title}",
                                        tint = if (item.isCurrent) MaterialTheme.colorScheme.primary else primaryText.copy(alpha = 0.85f)
                                    )
                                }
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 80.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = dividerColor
                            )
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
    sizeLabel: String = "",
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
                    val baseSubtitle = listOfNotNull(
                        artistSubtitle.takeIf { it.isNotBlank() },
                        sizeLabel.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    Text(
                        text = if (statusPrefix.isNotEmpty()) "$statusPrefix$baseSubtitle" else baseSubtitle,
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
