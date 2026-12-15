package com.sdmusic.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.pressScale
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.BlurredAlbumBackdrop
import com.sdmusic.app.ui.theme.GlassIconButton
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.isSdDarkTheme
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

@Composable
fun MiniPlayerBar(
    playerState: MusicPlayerUiState,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backdropBlurState: BackdropBlurState? = null
) {
    val track = playerState.activeTrack ?: return
    val cardInteraction = remember { MutableInteractionSource() }
    val isDark = isSdDarkTheme()
    val artworkUrl = playerState.songDetails?.thumbnail ?: track.thumbnail

    GlossyGlassSurface(
        modifier = modifier
            .widthIn(max = 720.dp)
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .pressScale(cardInteraction, pressedScale = 0.985f)
            .testTag("mini_player_glass_bar"),
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 16.dp,
        frostedAlpha = if (isDark) 0.42f else 0.48f,
        specularStrength = 1.5f,
        backdropBlurState = backdropBlurState,
        blurRadius = 38.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = cardInteraction,
                    indication = LocalIndication.current,
                    onClick = onOpenNowPlaying
                )
        ) {
            // Dreamy blurred current-track album tint layered delicately over the live frosted glass blur
            BlurredAlbumBackdrop(
                artworkUrl = artworkUrl,
                blurRadius = 42.dp,
                scrimAlphaMultiplier = 0.55f,
                useAmbientHalo = false,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(if (isDark) 0.34f else 0.24f)
            )

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AnimatedContent(
                        targetState = track,
                        contentKey = { it.videoId },
                        transitionSpec = {
                            (slideInHorizontally(
                                animationSpec = tween(260, easing = SdMotion.EmphasizedDecelerate),
                                initialOffsetX = { it / 4 }
                            ) + fadeIn(tween(220, easing = SdMotion.StandardEasing))) togetherWith
                                (slideOutHorizontally(
                                    animationSpec = tween(200, easing = SdMotion.EmphasizedAccelerate),
                                    targetOffsetX = { -it / 5 }
                                ) + fadeOut(tween(160, easing = SdMotion.EmphasizedAccelerate)))
                        },
                        label = "mini_player_track_transition",
                        modifier = Modifier.weight(1f)
                    ) { active ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ArtworkImage(
                                url = if (active.videoId == track.videoId) {
                                    playerState.songDetails?.thumbnail ?: active.thumbnail
                                } else {
                                    active.thumbnail
                                },
                                contentDescription = active.title,
                                modifier = Modifier
                                    .size(46.dp)
                                    .border(
                                        width = 1.dp,
                                        color = Color.White.copy(alpha = if (isDark) 0.34f else 0.85f),
                                        shape = RoundedCornerShape(12.dp)
                                    ),
                                shape = ArtworkShape.ROUNDED,
                                decodeSizePx = 160
                            )

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (active.videoId == track.videoId) {
                                        playerState.songDetails?.title ?: active.title
                                    } else {
                                        active.title
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = active.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    val playInteraction = remember { MutableInteractionSource() }
                    GlassIconButton(
                        onClick = onTogglePlayPause,
                        selected = true,
                        shape = RoundedCornerShape(15.dp),
                        interactionSource = playInteraction,
                        modifier = Modifier
                            .pressScale(playInteraction, pressedScale = 0.90f)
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
                                (fadeIn(tween(160)) + scaleIn(tween(180, easing = SdMotion.EmphasizedDecelerate), 0.78f)) togetherWith
                                    (fadeOut(tween(120)) + scaleOut(tween(120), 0.78f))
                            },
                            label = "mini_player_play_state"
                        ) { state ->
                            when (state) {
                                0 -> CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                1 -> Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = "Pause"
                                )
                                else -> Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Play"
                                )
                            }
                        }
                    }

                    if (playerState.queue.size > 1) {
                        val nextInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onNext,
                            interactionSource = nextInteraction,
                            modifier = Modifier
                                .size(48.dp)
                                .pressScale(nextInteraction, pressedScale = 0.90f)
                                .testTag("mini_player_next_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Next track"
                            )
                        }
                    }

                    val closeInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = onDismiss,
                        interactionSource = closeInteraction,
                        modifier = Modifier
                            .size(48.dp)
                            .pressScale(closeInteraction, pressedScale = 0.90f)
                            .testTag("mini_player_dismiss_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close player",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                MiniPlayerProgressBar(
                    progressStateFlow = progressStateFlow,
                    isPlaying = playerState.isPlaying
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    progressStateFlow: StateFlow<PlaybackProgressState>,
    isPlaying: Boolean
) {
    val isDark = isSdDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val progress by progressStateFlow.collectAsStateWithLifecycle()
    val raw = progress.progressPercent.coerceIn(0f, 1f)
    val smoothProgressState = animateFloatAsState(
        targetValue = raw,
        animationSpec = if (isPlaying && raw > 0.005f) {
            tween(durationMillis = 220, easing = LinearEasing)
        } else {
            snap()
        },
        label = "mini_player_progress_120hz"
    )

    val trackBg = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        scheme.outline.copy(alpha = 0.28f)
    }
    val bufferedColor = Color.White.copy(alpha = if (isDark) 0.28f else 0.55f)
    val activeBrush = remember(scheme.primary, scheme.secondary, scheme.tertiary) {
        Brush.horizontalGradient(
            colors = listOf(scheme.primary, scheme.secondary, scheme.tertiary)
        )
    }
    val bufferedPct = progress.bufferedPercent.coerceIn(0f, 1f)

    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.5.dp)
            .drawBehind {
                val smoothVal = smoothProgressState.value
                // Snap cleanly if seeking backwards or starting a new song
                val displayed = (if (abs(raw - smoothVal) > 0.12f) raw else smoothVal).coerceIn(0f, 1f)
                val buffered = maxOf(displayed, bufferedPct)

                drawRect(color = trackBg)
                if (buffered > 0f) {
                    drawRect(
                        color = bufferedColor,
                        size = Size(width = size.width * buffered, height = size.height)
                    )
                }
                if (displayed > 0f) {
                    val cornerPx = 3.dp.toPx()
                    drawRoundRect(
                        brush = activeBrush,
                        size = Size(width = size.width * displayed, height = size.height),
                        cornerRadius = CornerRadius(cornerPx, cornerPx)
                    )
                }
            }
    )
}
