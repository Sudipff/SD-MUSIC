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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sdmusic.app.R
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
    backdropBlurState: BackdropBlurState? = null
) {
    val track = playerState.activeTrack ?: return
    val cardInteraction = remember { MutableInteractionSource() }
    val isDark = isSdDarkTheme()
    val artworkUrl = resolvePreferredTrackArtworkUrl(track.thumbnail, playerState.songDetails?.thumbnail)
    val displayTitle = playerState.songDetails?.title ?: track.title
    val primaryTextColor = if (isDark) Color.White else Color(0xFF090F1E)
    val secondaryTextColor = if (isDark) Color.White.copy(alpha = 0.74f) else Color(0xFF334155)
    var dragAccum by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
    ) {
        val isVeryNarrow = maxWidth < 340.dp
        val isNarrow = maxWidth < 360.dp
        val outerHPad = when {
            isVeryNarrow -> 4.dp
            isNarrow -> 8.dp
            else -> 12.dp
        }
        val artSize = when {
            isVeryNarrow -> 32.dp
            isNarrow -> 34.dp
            else -> 38.dp
        }

    GlossyGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = outerHPad)
            .pressScale(cardInteraction, pressedScale = 0.985f)
            .pointerInput(track.videoId) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onDragEnd = {
                        if (dragAccum < -90f) onNext()
                        else if (dragAccum > 90f) onPrevious()
                        dragAccum = 0f
                    },
                    onDragCancel = { dragAccum = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount }
                )
            }
            .testTag("mini_player_glass_bar"),
        shape = RoundedCornerShape(if (isNarrow) 19.dp else 22.dp),
        shadowElevation = 6.dp,
        frostedAlpha = if (isDark) 0.14f else 0.26f,
        specularStrength = 0.90f,
        backdropBlurState = backdropBlurState,
        blurRadius = 36.dp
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
                    .padding(
                        start = when {
                            isVeryNarrow -> 6.dp
                            isNarrow -> 8.dp
                            else -> 10.dp
                        },
                        end = if (isVeryNarrow) 0.dp else 4.dp,
                        top = 2.dp,
                        bottom = 2.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtworkImage(
                    url = artworkUrl,
                    contentDescription = displayTitle,
                    modifier = Modifier
                        .size(artSize)
                        .border(
                            width = 0.8.dp,
                            color = Color.White.copy(alpha = if (isDark) 0.28f else 0.72f),
                            shape = RoundedCornerShape(10.dp)
                        ),
                    shape = ArtworkShape.ROUNDED,
                    decodeSizePx = 180
                )

                Spacer(modifier = Modifier.width(if (isVeryNarrow) 6.dp else if (isNarrow) 8.dp else 10.dp))

                val compactLineHeightStyle = remember {
                    LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleSmall.copy(
                            lineHeight = 18.sp,
                            lineHeightStyle = compactLineHeightStyle
                        ),
                        fontWeight = FontWeight.Bold,
                        color = primaryTextColor,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall.copy(
                            lineHeight = 15.sp,
                            lineHeightStyle = compactLineHeightStyle
                        ),
                        color = secondaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Equally spaced action cluster: Love · Play/Pause · Close (48.dp touch targets preserved)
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
                            contentDescription = stringResource(R.string.cd_close_mini_player),
                            tint = primaryTextColor,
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
                    drawRoundRect(
                        brush = activeBrush,
                        size = Size(width = size.width * displayed, height = size.height),
                        cornerRadius = CornerRadius(cornerPx, cornerPx)
                    )
                }
            }
    )
}
