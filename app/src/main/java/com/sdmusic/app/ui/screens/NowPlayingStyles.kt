package com.sdmusic.app.ui.screens

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.sdmusic.app.data.model.NowPlayingStyle
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.components.upgradeArtworkUrl
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

internal val SOUNDCLOUD_ORANGE = Color(0xFFFF5500)
internal val EXPRESSIVE_GLOW_START = Color(0xFF7C8CFF)
internal val EXPRESSIVE_GLOW_END = Color(0xFF4FD1C5)

private fun formatStyleClock(seconds: Double): String {
    val total = max(0L, seconds.toLong())
    val mins = total / 60L
    val secs = total % 60L
    return "%02d:%02d".format(mins, secs)
}

/**
 * Rich, GPU-friendly animated gradient orb layer rendered behind Now Playing & synced lyrics
 * when `animatedLyricsBackground` is enabled. Shifts subtly with each track ID.
 */
@Composable
internal fun AnimatedLyricsBackdrop(
    trackId: String,
    isLyricsMode: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = remember(trackId) {
        val palettes = listOf(
            listOf(Color(0xFF6366F1), Color(0xFFEC4899), Color(0xFF06B6D4), Color(0xFF8B5CF6)),
            listOf(Color(0xFFF97316), Color(0xFFEC4899), Color(0xFF7C3AED), Color(0xFF38BDF8)),
            listOf(Color(0xFF10B981), Color(0xFF3B82F6), Color(0xFF6366F1), Color(0xFF14B8A6)),
            listOf(Color(0xFFEF4444), Color(0xFFF59E0B), Color(0xFF8B5CF6), Color(0xFFEC4899)),
            listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFF22D3EE), Color(0xFFF43F5E))
        )
        palettes[abs(trackId.hashCode()) % palettes.size]
    }

    val transition = rememberInfiniteTransition(label = "animated_lyrics_orbs")
    val phaseA by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isPlaying) 14_000 else 22_000, easing = LinearEasing),
            repeatMode = AnimRepeatMode.Restart
        ),
        label = "orb_phase_a"
    )
    val phaseB by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isPlaying) 19_000 else 28_000, easing = LinearEasing),
            repeatMode = AnimRepeatMode.Restart
        ),
        label = "orb_phase_b"
    )
    val breathe by transition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isPlaying) 6_000 else 10_000, easing = FastOutSlowInEasing),
            repeatMode = AnimRepeatMode.Reverse
        ),
        label = "orb_breathe"
    )

    val intensity = if (isLyricsMode) 0.44f else 0.30f

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("now_playing_animated_lyrics_backdrop")
    ) {
        val w = size.width
        val h = size.height
        val baseRadius = max(w, h) * 0.52f

        val c1 = Offset(
            x = w * (0.28f + 0.24f * cos(phaseA)),
            y = h * (0.24f + 0.20f * sin(phaseA * 1.1f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette[0].copy(alpha = intensity), Color.Transparent),
                center = c1,
                radius = baseRadius * breathe
            ),
            radius = baseRadius * breathe,
            center = c1
        )

        val c2 = Offset(
            x = w * (0.74f + 0.22f * sin(phaseB + 1.2f)),
            y = h * (0.36f + 0.22f * cos(phaseA + 0.8f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette[1].copy(alpha = intensity * 0.92f), Color.Transparent),
                center = c2,
                radius = baseRadius * (1.06f / breathe.coerceAtLeast(0.75f))
            ),
            radius = baseRadius * (1.06f / breathe.coerceAtLeast(0.75f)),
            center = c2
        )

        val c3 = Offset(
            x = w * (0.34f + 0.26f * sin(phaseB + 2.4f)),
            y = h * (0.76f + 0.16f * cos(phaseB))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette[2].copy(alpha = intensity * 0.88f), Color.Transparent),
                center = c3,
                radius = baseRadius * 0.95f * breathe
            ),
            radius = baseRadius * 0.95f * breathe,
            center = c3
        )

        val c4 = Offset(
            x = w * (0.78f + 0.18f * cos(phaseA + 3.1f)),
            y = h * (0.74f + 0.18f * sin(phaseB + 1.7f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette[3].copy(alpha = intensity * 0.80f), Color.Transparent),
                center = c4,
                radius = baseRadius * 0.88f
            ),
            radius = baseRadius * 0.88f,
            center = c4
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun StyledPlayerCoverStage(
    style: NowPlayingStyle,
    trackId: String,
    transitionDirection: Int,
    artworkUrl: String,
    title: String,
    artist: String,
    isLiked: Boolean,
    beatScale: Float,
    isMediaTypeVideo: Boolean,
    videoPlaybackError: Boolean,
    compactDeck: Boolean,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleLike: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var dragTotalX by remember { mutableFloatStateOf(0f) }
    val swipeThreshold = with(LocalDensity.current) { 50.dp.toPx() }
    val swipeModifier = Modifier.pointerInput(trackId, onNext, onPrevious) {
        detectHorizontalDragGestures(
            onDragStart = { dragTotalX = 0f },
            onHorizontalDrag = { _, dragAmount -> dragTotalX += dragAmount },
            onDragEnd = {
                if (dragTotalX < -swipeThreshold) onNext()
                else if (dragTotalX > swipeThreshold) onPrevious()
                dragTotalX = 0f
            },
            onDragCancel = { dragTotalX = 0f }
        )
    }

    val mediaSlot: @Composable (Modifier, RoundedCornerShape) -> Unit = { boxModifier, shape ->
        AnimatedContent(
            targetState = trackId to transitionDirection,
            contentKey = { it.first },
            transitionSpec = {
                val enterSign = if (targetState.second < 0) -1 else 1
                (slideInHorizontally(initialOffsetX = { (it / 2) * enterSign }, animationSpec = tween(280)) + fadeIn(tween(280)))
                    .togetherWith(
                        slideOutHorizontally(targetOffsetX = { -(it / 2) * enterSign }, animationSpec = tween(280)) + fadeOut(tween(280))
                    )
            },
            label = "styled_cover_transition",
            modifier = boxModifier
        ) { target ->
            val slotIsVideo = target.first == trackId && isMediaTypeVideo && !videoPlaybackError
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                if (slotIsVideo) {
                    val activePlayer by SdMusicPlaybackService.activePlayerFlow.collectAsStateWithLifecycle()
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = activePlayer
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            }
                        },
                        update = { view ->
                            if (view.player !== activePlayer) view.player = activePlayer
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = beatScale
                                scaleY = beatScale
                            }
                            .testTag("now_playing_video_player")
                    )
                } else if (artworkUrl.isNotBlank()) {
                    val request = remember(context, target.first, artworkUrl) {
                        val crispUrl = upgradeArtworkUrl(artworkUrl, 1080)
                        ImageRequest.Builder(context)
                            .data(crispUrl)
                            .diskCacheKey(crispUrl)
                            .memoryCacheKey("${crispUrl}_styled_hero")
                            .allowRgb565(false)
                            .precision(Precision.EXACT)
                            .scale(Scale.FILL)
                            .size(1080)
                            .crossfade(false)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = beatScale
                                scaleY = beatScale
                            }
                            .testTag("now_playing_hero_artwork")
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(72.dp)
                    )
                }
            }
        }
    }

    when (style) {
        NowPlayingStyle.CLASSIC -> {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .then(swipeModifier)
                    .padding(horizontal = 24.dp)
                    .padding(top = if (compactDeck) 28.dp else 44.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(0.92f)
                        .aspectRatio(1f)
                        .shadow(22.dp, RoundedCornerShape(18.dp), ambientColor = Color.Black, spotColor = Color.Black)
                        .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(18.dp))
                ) {
                    mediaSlot(Modifier.fillMaxSize(), RoundedCornerShape(18.dp))
                }
                Spacer(Modifier.height(if (compactDeck) 14.dp else 22.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(iterations = Int.MAX_VALUE)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.76f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onAddToPlaylist, modifier = Modifier.testTag("np_cover_add_playlist")) {
                        Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Add to playlist", tint = Color.White.copy(alpha = 0.9f))
                    }
                    IconButton(onClick = onToggleLike, modifier = Modifier.testTag("np_cover_star_like")) {
                        Icon(
                            imageVector = if (isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = if (isLiked) "Liked" else "Like",
                            tint = if (isLiked) Color(0xFFFDE047) else Color.White.copy(alpha = 0.9f)
                        )
                    }
                    IconButton(onClick = onMoreClick, modifier = Modifier.testTag("np_cover_more_button")) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = Color.White.copy(alpha = 0.9f))
                    }
                }
            }
        }

        NowPlayingStyle.MATERIAL_3 -> {
            val scheme = MaterialTheme.colorScheme
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .then(swipeModifier)
                    .padding(horizontal = 20.dp)
                    .padding(top = if (compactDeck) 28.dp else 44.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = scheme.surfaceContainerHigh.copy(alpha = 0.28f),
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
                ) {
                    mediaSlot(Modifier.fillMaxSize(), RoundedCornerShape(28.dp))
                }
                Spacer(Modifier.height(if (compactDeck) 12.dp else 18.dp))
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = scheme.surfaceContainerHighest.copy(alpha = 0.32f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                            )
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onAddToPlaylist, modifier = Modifier.testTag("np_cover_add_playlist")) {
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Add to playlist", tint = scheme.primaryContainer)
                        }
                        IconButton(onClick = onToggleLike, modifier = Modifier.testTag("np_cover_star_like")) {
                            Icon(
                                imageVector = if (isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = if (isLiked) "Liked" else "Like",
                                tint = if (isLiked) Color(0xFFFDE047) else Color.White
                            )
                        }
                        IconButton(onClick = onMoreClick, modifier = Modifier.testTag("np_cover_more_button")) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = Color.White)
                        }
                    }
                }
            }
        }

        NowPlayingStyle.EXPRESSIVE -> {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .then(swipeModifier)
                    .padding(horizontal = 22.dp)
                    .padding(top = if (compactDeck) 28.dp else 46.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(0.90f)
                        .aspectRatio(1f),
                    contentAlignment = Alignment.Center
                ) {
                    // Tilted glowing backing layer for expressive depth
                    Box(
                        modifier = Modifier
                            .fillMaxSize(0.96f)
                            .rotate(-4.5f)
                            .clip(RoundedCornerShape(34.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        EXPRESSIVE_GLOW_START.copy(alpha = 0.52f),
                                        EXPRESSIVE_GLOW_END.copy(alpha = 0.42f)
                                    )
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .shadow(24.dp, RoundedCornerShape(32.dp), spotColor = EXPRESSIVE_GLOW_START)
                            .border(
                                width = 2.dp,
                                brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), EXPRESSIVE_GLOW_END.copy(alpha = 0.45f))),
                                shape = RoundedCornerShape(32.dp)
                            )
                    ) {
                        mediaSlot(Modifier.fillMaxSize(), RoundedCornerShape(32.dp))
                    }
                }
                Spacer(Modifier.height(if (compactDeck) 16.dp else 24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp, lineHeight = 30.sp),
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = EXPRESSIVE_GLOW_END,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onAddToPlaylist, modifier = Modifier.testTag("np_cover_add_playlist")) {
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Add to playlist", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = onToggleLike, modifier = Modifier.testTag("np_cover_star_like")) {
                            Icon(
                                imageVector = if (isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = if (isLiked) "Liked" else "Like",
                                tint = if (isLiked) Color(0xFFFDE047) else Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(onClick = onMoreClick, modifier = Modifier.testTag("np_cover_more_button")) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }

        NowPlayingStyle.SOUNDCLOUD -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .then(swipeModifier)
                    .padding(horizontal = 16.dp)
                    .padding(top = if (compactDeck) 30.dp else 44.dp, bottom = 10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, SOUNDCLOUD_ORANGE.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                ) {
                    mediaSlot(Modifier.fillMaxSize(), RoundedCornerShape(16.dp))
                    // Subtle top/bottom vignette for crisp SoundCloud badge labels
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.00f to Color.Black.copy(alpha = 0.56f),
                                    0.32f to Color.Transparent,
                                    0.74f to Color.Transparent,
                                    1.00f to Color.Black.copy(alpha = 0.62f)
                                )
                            )
                    )
                    // Signature top-left dark chip title & artist badges
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.84f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.78f))
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Bottom action pills over artwork
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.66f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onAddToPlaylist, modifier = Modifier.testTag("np_cover_add_playlist")) {
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Add to playlist", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = onToggleLike, modifier = Modifier.testTag("np_cover_star_like")) {
                            Icon(
                                imageVector = if (isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = if (isLiked) "Liked" else "Like",
                                tint = if (isLiked) SOUNDCLOUD_ORANGE else Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(onClick = onMoreClick, modifier = Modifier.testTag("np_cover_more_button")) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }

        NowPlayingStyle.APPLE_MUSIC -> Unit
    }
}

@Composable
internal fun StyledProgressDeck(
    style: NowPlayingStyle,
    trackId: String,
    isPlaying: Boolean,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    bitrateKbps: Int?,
    sampleKhz: Int,
    isOffline: Boolean,
    isCached: Boolean,
    onSeek: (Double) -> Unit,
    onClickQualityBadge: () -> Unit
) {
    val progress by progressStateFlow.collectAsStateWithLifecycle()
    val duration = progress.durationSec.coerceAtLeast(1.0)
    var isScrubbing by remember(trackId) { mutableStateOf(false) }
    var scrubFraction by remember(trackId) { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableIntStateOf(1) }

    val targetFraction = if (isScrubbing) scrubFraction else progress.progressPercent.coerceIn(0f, 1f)
    val bufferedFraction = if (isOffline) 0f else maxOf(targetFraction, progress.bufferedPercent.coerceIn(0f, 1f)).coerceIn(0f, 1f)
    val progressAnimatable = remember(trackId) { Animatable(targetFraction) }

    LaunchedEffect(targetFraction, isScrubbing) {
        val delta = abs(targetFraction - progressAnimatable.value)
        if (isScrubbing || targetFraction == 0f || delta > 0.08f) {
            progressAnimatable.snapTo(targetFraction)
        } else {
            progressAnimatable.animateTo(targetFraction, tween(190, easing = LinearEasing))
        }
    }

    val displayedFraction = (if (isScrubbing) scrubFraction else progressAnimatable.value).coerceIn(0f, 1f)
    val currentSec = targetFraction * duration
    val remainingSec = (duration - currentSec).coerceAtLeast(0.0)
    val bitrateText = if (bitrateKbps != null) "$bitrateKbps kbps · $sampleKhz kHz" else "-- kbps · $sampleKhz kHz"
    val tabularLabelStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")

    val seekGestureModifier = Modifier
        .fillMaxWidth()
        .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
        .pointerInput(trackId, duration) {
            detectTapGestures { offset ->
                val frac = (offset.x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                onSeek(frac * duration)
            }
        }
        .pointerInput(trackId, duration) {
            detectHorizontalDragGestures(
                onDragStart = { offset ->
                    isScrubbing = true
                    scrubFraction = (offset.x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                },
                onHorizontalDrag = { change, _ ->
                    change.consume()
                    scrubFraction = (change.position.x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                },
                onDragEnd = {
                    val finalSec = scrubFraction * duration
                    isScrubbing = false
                    onSeek(finalSec)
                },
                onDragCancel = { isScrubbing = false }
            )
        }
        .testTag("now_playing_progress_bar")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (style) {
            NowPlayingStyle.CLASSIC -> {
                // Classic slim track with crisp circular thumb dot
                Box(
                    modifier = seekGestureModifier.height(26.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxWidth().height(20.dp)) {
                        val cy = size.height / 2f
                        val trackH = 4.dp.toPx()
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.24f),
                            topLeft = Offset(0f, cy - trackH / 2f),
                            size = Size(size.width, trackH),
                            cornerRadius = CornerRadius(trackH / 2f)
                        )
                        if (!isOffline && bufferedFraction > 0f) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.42f),
                                topLeft = Offset(0f, cy - trackH / 2f),
                                size = Size(size.width * bufferedFraction, trackH),
                                cornerRadius = CornerRadius(trackH / 2f)
                            )
                        }
                        val activeW = size.width * displayedFraction
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(0f, cy - trackH / 2f),
                            size = Size(activeW, trackH),
                            cornerRadius = CornerRadius(trackH / 2f)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 7.dp.toPx(),
                            center = Offset(activeW.coerceIn(7.dp.toPx(), size.width - 7.dp.toPx()), cy)
                        )
                    }
                }
            }

            NowPlayingStyle.MATERIAL_3 -> {
                // Material 3 expressive bar with vertical pill thumb handle
                val primaryColor = MaterialTheme.colorScheme.primary
                val primaryContainer = MaterialTheme.colorScheme.primaryContainer
                Box(
                    modifier = seekGestureModifier.height(30.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                        val cy = size.height / 2f
                        val trackH = 8.dp.toPx()
                        val gap = 6.dp.toPx()
                        val handleW = 4.5.dp.toPx()
                        val handleH = 22.dp.toPx()
                        val thumbX = (size.width * displayedFraction).coerceIn(handleW / 2f, size.width - handleW / 2f)

                        val rightStart = (thumbX + gap).coerceAtMost(size.width)
                        if (rightStart < size.width) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.24f),
                                topLeft = Offset(rightStart, cy - trackH / 2f),
                                size = Size((size.width - rightStart).coerceAtLeast(0f), trackH),
                                cornerRadius = CornerRadius(trackH / 2f)
                            )
                        }
                        if (!isOffline && bufferedFraction > displayedFraction) {
                            val bufEnd = size.width * bufferedFraction
                            if (bufEnd > rightStart) {
                                drawRoundRect(
                                    color = primaryContainer.copy(alpha = 0.35f),
                                    topLeft = Offset(rightStart, cy - trackH / 2f),
                                    size = Size(bufEnd - rightStart, trackH),
                                    cornerRadius = CornerRadius(trackH / 2f)
                                )
                            }
                        }
                        val leftEnd = (thumbX - gap).coerceAtLeast(0f)
                        if (leftEnd > 0f) {
                            drawRoundRect(
                                color = primaryContainer.copy(alpha = 0.96f),
                                topLeft = Offset(0f, cy - trackH / 2f),
                                size = Size(leftEnd, trackH),
                                cornerRadius = CornerRadius(trackH / 2f)
                            )
                        }
                        drawRoundRect(
                            color = primaryColor.copy(alpha = 0.95f),
                            topLeft = Offset(thumbX - handleW / 2f, cy - handleH / 2f),
                            size = Size(handleW, handleH),
                            cornerRadius = CornerRadius(handleW / 2f)
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.92f),
                            topLeft = Offset(thumbX - handleW / 2f, cy - handleH / 2f),
                            size = Size(handleW, handleH),
                            cornerRadius = CornerRadius(handleW / 2f),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }
            }

            NowPlayingStyle.EXPRESSIVE -> {
                // Animated wavy sine progress bar
                val waveTransition = rememberInfiniteTransition(label = "expressive_wave")
                val wavePhase by if (isPlaying) {
                    waveTransition.animateFloat(
                        initialValue = 0f,
                        targetValue = (2f * PI).toFloat(),
                        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), AnimRepeatMode.Restart),
                        label = "wave_phase"
                    )
                } else {
                    remember { mutableFloatStateOf(0f) }
                }

                Box(
                    modifier = seekGestureModifier.height(30.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxWidth().height(24.dp)) {
                        val cy = size.height / 2f
                        val activeX = size.width * displayedFraction
                        val trackStroke = 4.5.dp.toPx()

                        // Unplayed straight line
                        if (activeX < size.width) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.24f),
                                start = Offset(activeX, cy),
                                end = Offset(size.width, cy),
                                strokeWidth = trackStroke,
                                cap = StrokeCap.Round
                            )
                        }

                        // Played animated wavy line
                        if (activeX > 2f) {
                            val amp = if (isPlaying) 4.dp.toPx() else 1.5.dp.toPx()
                            val wavelength = 24.dp.toPx()
                            val path = Path()
                            var x = 0f
                            val step = 3.dp.toPx()
                            while (x <= activeX) {
                                val y = cy + sin((x / wavelength) * (2f * PI).toFloat() - wavePhase) * amp
                                if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                                x += step
                            }
                            drawPath(
                                path = path,
                                brush = Brush.horizontalGradient(listOf(EXPRESSIVE_GLOW_START, EXPRESSIVE_GLOW_END)),
                                style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }

                        // Glowing thumb pill
                        val thumbPos = activeX.coerceIn(7.dp.toPx(), size.width - 7.dp.toPx())
                        drawCircle(
                            color = EXPRESSIVE_GLOW_END.copy(alpha = 0.35f),
                            radius = 11.dp.toPx(),
                            center = Offset(thumbPos, cy)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 6.5.dp.toPx(),
                            center = Offset(thumbPos, cy)
                        )
                    }
                }
            }

            NowPlayingStyle.SOUNDCLOUD -> {
                // Signature SoundCloud interactive vertical waveform bars in #FF5500 orange
                val barHeights = remember(trackId) {
                    val seed = trackId.hashCode()
                    List(52) { idx ->
                        val h = abs(((seed * 31 + idx * 97) xor (idx * 173 + 41)) % 100)
                        0.22f + (h / 100f) * 0.78f
                    }
                }

                Box(
                    modifier = seekGestureModifier.height(44.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 2.dp)) {
                        val count = barHeights.size
                        val slotW = size.width / count.toFloat()
                        val barW = (slotW * 0.62f).coerceAtLeast(2.dp.toPx())
                        val maxH = size.height
                        barHeights.forEachIndexed { idx, norm ->
                            val frac = (idx + 0.5f) / count.toFloat()
                            val bH = (maxH * norm).coerceAtLeast(4.dp.toPx())
                            val x = idx * slotW + (slotW - barW) / 2f
                            val y = (maxH - bH) * 0.62f
                            val color = when {
                                frac <= displayedFraction -> SOUNDCLOUD_ORANGE
                                !isOffline && frac <= bufferedFraction -> SOUNDCLOUD_ORANGE.copy(alpha = 0.36f)
                                else -> Color.White.copy(alpha = 0.30f)
                            }
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(x, y),
                                size = Size(barW, bH),
                                cornerRadius = CornerRadius(barW / 2f)
                            )
                        }
                    }
                }
            }

            NowPlayingStyle.APPLE_MUSIC -> Unit
        }

        // Timestamp + Quality Badge row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (style == NowPlayingStyle.SOUNDCLOUD) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(SOUNDCLOUD_ORANGE)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = formatStyleClock(currentSec),
                        style = tabularLabelStyle,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            } else {
                Text(
                    text = formatStyleClock(currentSec),
                    style = tabularLabelStyle,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 6.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClickQualityBadge)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = when {
                        isOffline -> Icons.Rounded.OfflinePin
                        isCached -> Icons.Rounded.CheckCircle
                        else -> Icons.Rounded.Headphones
                    },
                    contentDescription = if (isCached && !isOffline) "Cached" else null,
                    tint = if (style == NowPlayingStyle.SOUNDCLOUD) SOUNDCLOUD_ORANGE else Color.White.copy(alpha = 0.80f),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (isOffline) "Offline · $bitrateText" else bitrateText,
                    style = tabularLabelStyle,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (style == NowPlayingStyle.CLASSIC || style == NowPlayingStyle.SOUNDCLOUD) {
                Text(
                    text = formatStyleClock(duration),
                    style = tabularLabelStyle,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1
                )
            } else {
                Text(
                    text = "-${formatStyleClock(remainingSec)}",
                    style = tabularLabelStyle,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun StyledTransportControls(
    style: NowPlayingStyle,
    isPlaying: Boolean,
    isLoading: Boolean,
    compactDeck: Boolean,
    isLandscapeSplit: Boolean,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit
) {
    val sideBtnSize = if (compactDeck) 48.dp else 56.dp
    val sideIconSize: Dp = if (isLandscapeSplit) 30.dp else if (compactDeck) 32.dp else 36.dp
    val playBtnHeight = if (isLandscapeSplit) 56.dp else if (compactDeck) 60.dp else 66.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (compactDeck) 0.dp else 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (style) {
            NowPlayingStyle.CLASSIC -> {
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(sideBtnSize).testTag("now_playing_prev_button")
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(sideIconSize))
                }
                Box(
                    modifier = Modifier
                        .size(playBtnHeight)
                        .shadow(12.dp, CircleShape)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = onTogglePlayPause)
                        .testTag("now_playing_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(color = Color(0xFF14151A), strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color(0xFF14151A),
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(sideBtnSize).testTag("now_playing_next_button")
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(sideIconSize))
                }
            }

            NowPlayingStyle.MATERIAL_3 -> {
                val scheme = MaterialTheme.colorScheme
                Box(
                    modifier = Modifier
                        .size(sideBtnSize)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable(onClick = onPrevious)
                        .testTag("now_playing_prev_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(28.dp))
                }
                val cornerRadius by animateDpAsState(
                    targetValue = if (isPlaying) 20.dp else 32.dp,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
                    label = "m3_fab_corner"
                )
                Box(
                    modifier = Modifier
                        .size(width = playBtnHeight + 12.dp, height = playBtnHeight)
                        .clip(RoundedCornerShape(cornerRadius))
                        .background(scheme.primaryContainer)
                        .clickable(onClick = onTogglePlayPause)
                        .testTag("now_playing_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(color = scheme.onPrimaryContainer, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = scheme.onPrimaryContainer,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(sideBtnSize)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable(onClick = onNext)
                        .testTag("now_playing_next_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }

            NowPlayingStyle.EXPRESSIVE -> {
                val pillCorner by animateDpAsState(
                    targetValue = if (isPlaying) 20.dp else 36.dp,
                    animationSpec = spring(dampingRatio = 0.65f, stiffness = 320f),
                    label = "expressive_pill_corner"
                )
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(sideBtnSize).testTag("now_playing_prev_button")
                ) {
                    Icon(Icons.Rounded.FastRewind, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(sideIconSize))
                }
                Box(
                    modifier = Modifier
                        .size(width = 92.dp, height = playBtnHeight)
                        .shadow(16.dp, RoundedCornerShape(pillCorner), spotColor = EXPRESSIVE_GLOW_END)
                        .clip(RoundedCornerShape(pillCorner))
                        .background(Brush.horizontalGradient(listOf(EXPRESSIVE_GLOW_START, EXPRESSIVE_GLOW_END)))
                        .clickable(onClick = onTogglePlayPause)
                        .testTag("now_playing_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(color = Color(0xFF0E1118), strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color(0xFF0E1118),
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(sideBtnSize).testTag("now_playing_next_button")
                ) {
                    Icon(Icons.Rounded.FastForward, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(sideIconSize))
                }
            }

            NowPlayingStyle.SOUNDCLOUD -> {
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(sideBtnSize).testTag("now_playing_prev_button")
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(sideIconSize))
                }
                Box(
                    modifier = Modifier
                        .size(playBtnHeight)
                        .shadow(12.dp, CircleShape, spotColor = SOUNDCLOUD_ORANGE)
                        .clip(CircleShape)
                        .background(SOUNDCLOUD_ORANGE)
                        .clickable(onClick = onTogglePlayPause)
                        .testTag("now_playing_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(sideBtnSize).testTag("now_playing_next_button")
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(sideIconSize))
                }
            }

            NowPlayingStyle.APPLE_MUSIC -> Unit
        }
    }
}
