package com.sdmusic.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.pressScale
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.isSdDarkTheme
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

@Composable
fun MiniPlayerBar(
    playerState: MusicPlayerUiState,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
    backdropBlurState: BackdropBlurState? = null,
    dockedStartPadding: androidx.compose.ui.unit.Dp = 0.dp,
    dockedEndPadding: androidx.compose.ui.unit.Dp = 0.dp
) {
    val track = playerState.activeTrack ?: return
    val cardInteraction = remember { MutableInteractionSource() }
    val isDark = isSdDarkTheme()
    val artworkUrl = resolvePreferredTrackArtworkUrl(track.thumbnail, playerState.songDetails?.thumbnail)
    val displayTitle = playerState.songDetails?.title ?: track.title
    val primaryTextColor = if (isDark) Color.White else Color(0xFF090F1E)
    val secondaryTextColor = if (isDark) Color.White.copy(alpha = 0.74f) else Color(0xFF334155)
    var dragAccumX by remember { mutableFloatStateOf(0f) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
    ) {
        val isVeryNarrow = maxWidth < 340.dp
        val isNarrow = maxWidth < 360.dp
        val outerHPad = when {
            isVeryNarrow -> 8.dp
            isNarrow -> 10.dp
            else -> 14.dp
        }
        val artSize = when {
            isVeryNarrow -> 32.dp
            isNarrow -> 34.dp
            else -> 36.dp
        }

        GlossyGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = outerHPad + dockedStartPadding,
                    end = outerHPad + dockedEndPadding
                )
                .pressScale(cardInteraction, pressedScale = 0.985f)
                .pointerInput(track.videoId) {
                    detectDragGestures(
                        onDragStart = {
                            dragAccumX = 0f
                            dragAccumY = 0f
                        },
                        onDragEnd = {
                            if (dragAccumY > 65f && abs(dragAccumY) > abs(dragAccumX)) {
                                onDismiss()
                            } else if (dragAccumX < -90f) {
                                onNext()
                            } else if (dragAccumX > 90f) {
                                onPrevious()
                            }
                            dragAccumX = 0f
                            dragAccumY = 0f
                        },
                        onDragCancel = {
                            dragAccumX = 0f
                            dragAccumY = 0f
                        },
                        onDrag = { _, dragAmount ->
                            dragAccumX += dragAmount.x
                            dragAccumY += dragAmount.y
                        }
                    )
                }
                .testTag("mini_player_glass_bar"),
            shape = RoundedCornerShape(15.dp),
            shadowElevation = 13.dp,
            frostedAlpha = if (isDark) 0.16f else 0.26f,
            specularStrength = 1.26f,
            backdropBlurState = backdropBlurState,
            blurRadius = 22.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = cardInteraction,
                        indication = LocalIndication.current,
                        onClick = onOpenNowPlaying
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .padding(
                            start = if (isNarrow) 8.dp else 10.dp,
                            end = if (isNarrow) 2.dp else 6.dp,
                            top = 2.dp,
                            bottom = 2.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = artworkUrl,
                        contentDescription = displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(artSize)
                            .clip(RoundedCornerShape(7.dp))
                            .border(
                                width = 0.85.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = if (isDark) 0.42f else 0.72f),
                                        Color.White.copy(alpha = if (isDark) 0.10f else 0.24f)
                                    )
                                ),
                                shape = RoundedCornerShape(7.dp)
                            )
                    )

                    Spacer(modifier = Modifier.width(if (isVeryNarrow) 8.dp else 10.dp))

                    val compactLineHeightStyle = remember {
                        LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = if (isVeryNarrow) 13.5.sp else 14.5.sp,
                                lineHeight = 17.sp,
                                lineHeightStyle = compactLineHeightStyle
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = primaryTextColor,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                        )
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = if (isVeryNarrow) 11.5.sp else 12.sp,
                                lineHeight = 14.sp,
                                lineHeightStyle = compactLineHeightStyle
                            ),
                            color = secondaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    // Clean 3-action cluster: Heart · Play/Pause · Close (equal spacing, 48.dp touch targets preserved)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        val likeInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onToggleLike,
                            interactionSource = likeInteraction,
                            modifier = Modifier
                                .pressScale(likeInteraction, pressedScale = 0.88f)
                                .testTag("mini_player_like_button")
                        ) {
                            Icon(
                                imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (isLiked) "Remove from liked" else "Like song",
                                tint = if (isLiked) Color(0xFFFB7185) else primaryTextColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        val playInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onTogglePlayPause,
                            interactionSource = playInteraction,
                            modifier = Modifier
                                .pressScale(playInteraction, pressedScale = 0.88f)
                                .testTag("mini_player_play_pause_button")
                        ) {
                            val iconState = when {
                                playerState.streamLoading || playerState.isBuffering -> 0
                                playerState.isPlaying -> 1
                                else -> 2
                            }
                            AnimatedContent(
                                targetState = iconState,
                                transitionSpec = {
                                    (fadeIn(tween(140)) + scaleIn(tween(160, easing = SdMotion.EmphasizedDecelerate), 0.8f)) togetherWith
                                        (fadeOut(tween(100)) + scaleOut(tween(100), 0.8f))
                                },
                                label = "mini_player_play_state"
                            ) { state ->
                                when (state) {
                                    0 -> CircularProgressIndicator(
                                        color = primaryTextColor,
                                        modifier = Modifier.size(19.dp),
                                        strokeWidth = 2.dp
                                    )
                                    1 -> Icon(
                                        imageVector = Icons.Rounded.Pause,
                                        contentDescription = "Pause",
                                        tint = primaryTextColor,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play",
                                        tint = primaryTextColor,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

                        val closeInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onDismiss,
                            interactionSource = closeInteraction,
                            modifier = Modifier
                                .pressScale(closeInteraction, pressedScale = 0.88f)
                                .testTag("mini_player_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close player",
                                tint = primaryTextColor.copy(alpha = 0.84f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                MiniPlayerProgressBar(
                    progressStateFlow = progressStateFlow,
                    isPlaying = playerState.isPlaying,
                    isOffline = playerState.isPlayingOffline
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    progressStateFlow: StateFlow<PlaybackProgressState>,
    isPlaying: Boolean,
    isOffline: Boolean
) {
    val isDark = isSdDarkTheme()
    val progress by progressStateFlow.collectAsStateWithLifecycle()
    val raw = progress.progressPercent.coerceIn(0f, 1f)
    val progressAnimatable = remember { Animatable(raw) }
    LaunchedEffect(raw, isPlaying) {
        val delta = abs(raw - progressAnimatable.value)
        if (!isPlaying || raw <= 0.005f || delta > 0.12f) {
            progressAnimatable.snapTo(raw)
        } else {
            progressAnimatable.animateTo(
                targetValue = raw,
                animationSpec = tween(durationMillis = 220, easing = LinearEasing)
            )
        }
    }

    val rawBufferedPct = if (isOffline) 0f else maxOf(raw, progress.bufferedPercent.coerceIn(0f, 1f))
    val bufferedAnimatable = remember { Animatable(rawBufferedPct) }
    LaunchedEffect(rawBufferedPct, isOffline) {
        val delta = abs(rawBufferedPct - bufferedAnimatable.value)
        if (isOffline || rawBufferedPct <= 0f || delta > 0.15f) {
            bufferedAnimatable.snapTo(rawBufferedPct)
        } else {
            bufferedAnimatable.animateTo(
                targetValue = rawBufferedPct,
                animationSpec = tween(durationMillis = 180, easing = LinearEasing)
            )
        }
    }

    val trackBg = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    val bufferedColor = if (isDark) Color.White.copy(alpha = 0.44f) else Color.Black.copy(alpha = 0.30f)
    val activeBrush = remember(isDark) {
        Brush.horizontalGradient(
            colors = if (isDark) listOf(Color(0xFF8FD3FE), Color(0xFFFFFFFF))
            else listOf(Color(0xFF0284C7), Color(0xFF4F46E5))
        )
    }

    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp)
            .drawBehind {
                val displayed = progressAnimatable.value.coerceIn(0f, 1f)
                val buffered = if (isOffline) 0f else maxOf(displayed, bufferedAnimatable.value).coerceIn(0f, 1f)

                drawRect(color = trackBg)
                if (buffered > 0f) {
                    drawRect(
                        color = bufferedColor,
                        size = Size(width = size.width * buffered, height = size.height)
                    )
                }
                if (displayed > 0f) {
                    val cornerPx = 2.dp.toPx()
                    val activeWidth = size.width * displayed
                    drawRoundRect(
                        brush = activeBrush,
                        size = Size(width = activeWidth, height = size.height),
                        cornerRadius = CornerRadius(cornerPx, cornerPx)
                    )
                    // Luminous specular tip glow at the active playback position
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (isDark) 0.90f else 0.72f),
                                Color.Transparent
                            ),
                            center = androidx.compose.ui.geometry.Offset(activeWidth, size.height / 2f),
                            radius = 5.dp.toPx()
                        ),
                        radius = 5.dp.toPx(),
                        center = androidx.compose.ui.geometry.Offset(activeWidth, size.height / 2f)
                    )
                }
            }
    )
}
