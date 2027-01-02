package com.sdmusic.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.sdmusic.app.ui.theme.LocalLiquidGlassOpacity
import com.sdmusic.app.ui.theme.isSdDarkTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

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
    onSeek: (Double) -> Unit = {},
    onDismiss: () -> Unit = {},
    isLandscape: Boolean = false,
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
    val rawOpacity = LocalLiquidGlassOpacity.current
    val glassOpacity = if (rawOpacity.isFinite()) rawOpacity.coerceIn(0f, 1f) else 0.14f
    val scrimFactor = (1f - (glassOpacity / 0.85f)).coerceIn(0.30f, 1f)
    val legibilityScrimBrush = remember(isDark, scrimFactor) {
        if (isDark) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to Color(0xFF070B14).copy(alpha = (0.50f * scrimFactor).coerceIn(0.18f, 0.54f)),
                    0.50f to Color(0xFF080D18).copy(alpha = (0.62f * scrimFactor).coerceIn(0.24f, 0.64f)),
                    1.00f to Color(0xFF050810).copy(alpha = (0.56f * scrimFactor).coerceIn(0.20f, 0.58f))
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to Color(0xFFF8FAFC).copy(alpha = (0.54f * scrimFactor).coerceIn(0.20f, 0.58f)),
                    0.50f to Color(0xFFF8FAFC).copy(alpha = (0.66f * scrimFactor).coerceIn(0.26f, 0.68f)),
                    1.00f to Color(0xFFF1F5F9).copy(alpha = (0.58f * scrimFactor).coerceIn(0.22f, 0.62f))
                )
            )
        }
    }
    val primaryTextColor = if (isDark) Color.White else Color(0xFF090F1E)
    val secondaryTextColor = if (isDark) Color.White.copy(alpha = 0.86f) else Color(0xFF1E293B)
    val textShadow = remember(isDark) {
        Shadow(
            color = if (isDark) Color.Black.copy(alpha = 0.84f) else Color.White.copy(alpha = 0.80f),
            offset = Offset(0f, 1f),
            blurRadius = 4f
        )
    }
    val iconShadowColor = if (isDark) Color.Black.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.76f)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val currentIsPlaying by rememberUpdatedState(playerState.isPlaying)
    val currentTrackDurationSec by rememberUpdatedState((track.durationSeconds ?: 0).toDouble())
    val maxVisualDragPx = with(density) { 46.dp.toPx() }
    val switchThresholdPx = with(density) { 42.dp.toPx() }
    val dismissThresholdPx = with(density) { 40.dp.toPx() }
    val scrubCenterDeadzonePx = with(density) { 12.dp.toPx() }
    val scrubRateScalePx = with(density) { 72.dp.toPx() }
    val dragOffsetX = remember { Animatable(0f) }
    var dragAccumX by remember { mutableFloatStateOf(0f) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }
    var thresholdHapticFired by remember { mutableStateOf(false) }
    var isHoldScrubbing by remember { mutableStateOf(false) }
    var scrubDirection by remember { mutableStateOf(0) }
    var scrubTargetSec by remember { mutableStateOf(0.0) }
    var scrubDurationSec by remember { mutableStateOf(1.0) }
    var pausedByScrub by remember { mutableStateOf(false) }
    var holdTimerJob by remember { mutableStateOf<Job?>(null) }
    var scrubTickerJob by remember { mutableStateOf<Job?>(null) }

    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
    ) {
        val isVeryNarrow = maxWidth < 340.dp
        val isNarrow = maxWidth < 360.dp
        val outerHPad = when {
            isVeryNarrow -> 6.dp
            isNarrow -> 10.dp
            else -> 14.dp
        }
        val effectiveCardWidth = (maxWidth - dockedStartPadding - dockedEndPadding - outerHPad * 2)
            .coerceAtLeast(0.dp)
        val isVeryNarrowCard = effectiveCardWidth < 316.dp
        val isNarrowCard = effectiveCardWidth < 332.dp
        val showLikeButton = isLandscape || effectiveCardWidth >= 300.dp
        val showSkipButtons = isLandscape && maxWidth >= 480.dp
        val artSize = when {
            isVeryNarrowCard -> 32.dp
            isNarrowCard -> 34.dp
            else -> 36.dp
        }

        GlossyGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = outerHPad + dockedStartPadding,
                    end = outerHPad + dockedEndPadding
                )
                .graphicsLayer {
                    val x = dragOffsetX.value
                    if (abs(x) > 0.1f) {
                        translationX = x * 0.42f
                        val pullRatio = (abs(x) / maxVisualDragPx).coerceIn(0f, 1f)
                        val s = 1f - (0.016f * pullRatio)
                        scaleX = s
                        scaleY = s
                    }
                }
                .pressScale(cardInteraction, pressedScale = 0.985f)
                .pointerInput(switchThresholdPx, maxVisualDragPx, dismissThresholdPx) {
                    val dragSlopPx = maxOf(
                        viewConfiguration.touchSlop * 2.0f,
                        18.dp.toPx()
                    )

                    fun handleDragDelta() {
                        val horizontalActive = isHoldScrubbing || abs(dragAccumX) >= abs(dragAccumY) * 0.85f
                        if (horizontalActive) {
                            val absX = abs(dragAccumX)
                            val damped = maxVisualDragPx * (absX / (absX + maxVisualDragPx * 0.85f))
                            val visualTarget = if (dragAccumX >= 0f) damped else -damped
                            coroutineScope.launch {
                                dragOffsetX.snapTo(visualTarget)
                            }
                            if (isHoldScrubbing) {
                                scrubDirection = when {
                                    dragAccumX > scrubCenterDeadzonePx -> 1
                                    dragAccumX < -scrubCenterDeadzonePx -> -1
                                    else -> 0
                                }
                            } else {
                                val passedThreshold = absX >= switchThresholdPx
                                if (passedThreshold && !thresholdHapticFired) {
                                    thresholdHapticFired = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (!passedThreshold) {
                                    thresholdHapticFired = false
                                }
                                if (passedThreshold && holdTimerJob == null) {
                                    holdTimerJob = coroutineScope.launch {
                                        val startNs = withFrameNanos { it }
                                        while (isActive) {
                                            val nowNs = withFrameNanos { it }
                                            if (abs(dragAccumX) < switchThresholdPx) {
                                                holdTimerJob = null
                                                return@launch
                                            }
                                            if (nowNs - startNs >= 340_000_000L) break
                                        }
                                        if (!isActive || abs(dragAccumX) < switchThresholdPx) {
                                            holdTimerJob = null
                                            return@launch
                                        }
                                        val snap = progressStateFlow.value
                                        val dur = snap.durationSec.takeIf { it > 1.0 }
                                            ?: currentTrackDurationSec.coerceAtLeast(1.0)
                                        scrubDurationSec = dur
                                        scrubTargetSec = snap.currentTimeSec.coerceIn(0.0, dur)
                                        isHoldScrubbing = true
                                        scrubDirection = if (dragAccumX >= 0f) 1 else -1
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (currentIsPlaying) {
                                            pausedByScrub = true
                                            currentOnTogglePlayPause()
                                        }
                                        scrubTickerJob?.cancel()
                                        scrubTickerJob = coroutineScope.launch {
                                            val baseRateSecPerSec = (dur * 0.045).coerceIn(5.0, 30.0)
                                            var lastFrameNs = withFrameNanos { it }
                                            while (isActive && isHoldScrubbing) {
                                                val nowNs = withFrameNanos { it }
                                                val dtSec = ((nowNs - lastFrameNs) / 1_000_000_000.0)
                                                    .coerceIn(0.0, 0.1)
                                                lastFrameNs = nowNs
                                                val dx = dragAccumX
                                                val dir = when {
                                                    dx > scrubCenterDeadzonePx -> 1
                                                    dx < -scrubCenterDeadzonePx -> -1
                                                    else -> 0
                                                }
                                                scrubDirection = dir
                                                if (dir != 0 && dtSec > 0.0) {
                                                    val pullFactor = ((abs(dx) - scrubCenterDeadzonePx) / scrubRateScalePx)
                                                        .coerceIn(0.35f, 1.5f)
                                                    val stepSec = baseRateSecPerSec * pullFactor * dtSec
                                                    scrubTargetSec = (scrubTargetSec + dir * stepSec)
                                                        .coerceIn(0.0, dur)
                                                }
                                            }
                                        }
                                    }
                                } else if (!passedThreshold && holdTimerJob != null) {
                                    holdTimerJob?.cancel()
                                    holdTimerJob = null
                                }
                            }
                        } else {
                            holdTimerJob?.cancel()
                            holdTimerJob = null
                            if (abs(dragOffsetX.value) > 0.5f) {
                                coroutineScope.launch {
                                    dragOffsetX.snapTo(0f)
                                }
                            }
                        }
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val pointerId = down.id
                        var totalX = 0f
                        var totalY = 0f
                        var dragStarted = false
                        var lastPos = down.position
                        var cancelled = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                break
                            }
                            if (change.isConsumed) {
                                cancelled = true
                                break
                            }
                            val delta = change.position - lastPos
                            lastPos = change.position
                            totalX += delta.x
                            totalY += delta.y

                            if (!dragStarted) {
                                val dist = hypot(totalX.toDouble(), totalY.toDouble()).toFloat()
                                // Wait past generous drag slop so slight thumb wobble on tap never cancels clickable.
                                if (dist >= dragSlopPx) {
                                    dragStarted = true
                                    holdTimerJob?.cancel()
                                    scrubTickerJob?.cancel()
                                    holdTimerJob = null
                                    scrubTickerJob = null
                                    thresholdHapticFired = false
                                    isHoldScrubbing = false
                                    scrubDirection = 0
                                    pausedByScrub = false
                                    dragAccumX = totalX
                                    dragAccumY = totalY
                                    change.consume()
                                    handleDragDelta()
                                }
                            } else {
                                change.consume()
                                dragAccumX += delta.x
                                dragAccumY += delta.y
                                handleDragDelta()
                            }
                        }

                        if (dragStarted) {
                            holdTimerJob?.cancel()
                            scrubTickerJob?.cancel()
                            holdTimerJob = null
                            scrubTickerJob = null
                            if (cancelled) {
                                val shouldResumeFromScrub = isHoldScrubbing && pausedByScrub
                                dragAccumX = 0f
                                dragAccumY = 0f
                                thresholdHapticFired = false
                                isHoldScrubbing = false
                                scrubDirection = 0
                                pausedByScrub = false
                                if (shouldResumeFromScrub) {
                                    currentOnTogglePlayPause()
                                }
                                coroutineScope.launch {
                                    dragOffsetX.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                            } else {
                                val finalX = dragAccumX
                                val finalY = dragAccumY
                                val wasScrubbing = isHoldScrubbing
                                val committedSec = scrubTargetSec
                                val shouldResumeFromScrub = pausedByScrub
                                val isVerticalDismiss = !wasScrubbing && finalY > dismissThresholdPx && abs(finalY) > abs(finalX)
                                val isHorizontalSwitch = !wasScrubbing && abs(finalX) >= switchThresholdPx && abs(finalX) >= abs(finalY)
                                dragAccumX = 0f
                                dragAccumY = 0f
                                thresholdHapticFired = false
                                isHoldScrubbing = false
                                scrubDirection = 0
                                pausedByScrub = false
                                coroutineScope.launch {
                                    dragOffsetX.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = if (isHorizontalSwitch) Spring.StiffnessMediumLow else Spring.StiffnessMedium
                                        )
                                    )
                                }
                                when {
                                    wasScrubbing -> {
                                        currentOnSeek(committedSec)
                                        if (shouldResumeFromScrub) {
                                            currentOnTogglePlayPause()
                                        }
                                    }
                                    isVerticalDismiss -> currentOnDismiss()
                                    isHorizontalSwitch && finalX > 0f -> currentOnNext()
                                    isHorizontalSwitch && finalX < 0f -> currentOnPrevious()
                                }
                            }
                        }
                    }
                }
                .testTag("mini_player_glass_bar"),
            shape = RoundedCornerShape(15.dp),
            shadowElevation = 13.dp,
            frostedAlpha = if (isDark) 0.24f else 0.34f,
            specularStrength = if (isDark) 1.05f else 1.26f,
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
                        .graphicsLayer {
                            val x = dragOffsetX.value
                            if (abs(x) > 0.1f) {
                                translationX = x * 0.58f
                            }
                        }
                        .padding(
                            start = if (isNarrowCard) 8.dp else 10.dp,
                            end = if (isNarrowCard) 2.dp else 6.dp,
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

                    Spacer(modifier = Modifier.width(if (isVeryNarrowCard) 8.dp else 10.dp))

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
                                fontSize = if (isVeryNarrowCard) 13.5.sp else 14.5.sp,
                                lineHeight = 17.sp,
                                lineHeightStyle = compactLineHeightStyle,
                                shadow = textShadow
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = primaryTextColor,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                        )
                        if (isHoldScrubbing) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.testTag("mini_player_scrub_indicator")
                            ) {
                                if (scrubDirection != 0) {
                                    Icon(
                                        imageVector = if (scrubDirection > 0) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                                        contentDescription = if (scrubDirection > 0) "Fast forward" else "Rewind",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = "${formatMiniClock(scrubTargetSec)} / ${formatMiniClock(scrubDurationSec)}",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = if (isVeryNarrowCard) 11.5.sp else 12.sp,
                                        lineHeight = 14.sp,
                                        lineHeightStyle = compactLineHeightStyle,
                                        fontFeatureSettings = "tnum",
                                        shadow = textShadow
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = primaryTextColor,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = if (isVeryNarrowCard) 11.5.sp else 12.sp,
                                    lineHeight = 14.sp,
                                    lineHeightStyle = compactLineHeightStyle,
                                    shadow = textShadow
                                ),
                                color = secondaryTextColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    // Clean 3-action cluster: Heart · Play/Pause · Close (equal spacing, 48.dp touch targets preserved)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        if (showLikeButton) {
                            val likeInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = onToggleLike,
                                interactionSource = likeInteraction,
                                modifier = Modifier
                                    .pressScale(likeInteraction, pressedScale = 0.88f)
                                    .testTag("mini_player_like_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = null,
                                        tint = iconShadowColor,
                                        modifier = Modifier
                                            .offset(y = 0.8.dp)
                                            .size(20.dp)
                                    )
                                    Icon(
                                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = if (isLiked) "Remove from liked" else "Like song",
                                        tint = if (isLiked) Color(0xFFFB7185) else primaryTextColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        if (showSkipButtons) {
                            val prevInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = onPrevious,
                                interactionSource = prevInteraction,
                                modifier = Modifier
                                    .pressScale(prevInteraction, pressedScale = 0.88f)
                                    .testTag("mini_player_prev_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastRewind,
                                        contentDescription = null,
                                        tint = iconShadowColor,
                                        modifier = Modifier
                                            .offset(y = 0.8.dp)
                                            .size(22.dp)
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.FastRewind,
                                        contentDescription = "Previous track",
                                        tint = primaryTextColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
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
                                    1 -> Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Pause,
                                            contentDescription = null,
                                            tint = iconShadowColor,
                                            modifier = Modifier
                                                .offset(y = 0.8.dp)
                                                .size(24.dp)
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.Pause,
                                            contentDescription = "Pause",
                                            tint = primaryTextColor,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    else -> Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = iconShadowColor,
                                            modifier = Modifier
                                                .offset(y = 0.8.dp)
                                                .size(24.dp)
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Play",
                                            tint = primaryTextColor,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (showSkipButtons) {
                            val nextInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = onNext,
                                interactionSource = nextInteraction,
                                modifier = Modifier
                                    .pressScale(nextInteraction, pressedScale = 0.88f)
                                    .testTag("mini_player_next_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastForward,
                                        contentDescription = null,
                                        tint = iconShadowColor,
                                        modifier = Modifier
                                            .offset(y = 0.8.dp)
                                            .size(22.dp)
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.FastForward,
                                        contentDescription = "Next track",
                                        tint = primaryTextColor,
                                        modifier = Modifier.size(22.dp)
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
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = iconShadowColor,
                                    modifier = Modifier
                                        .offset(y = 0.8.dp)
                                        .size(20.dp)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close player",
                                    tint = primaryTextColor.copy(alpha = 0.94f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                MiniPlayerProgressBar(
                    progressStateFlow = progressStateFlow,
                    isPlaying = playerState.isPlaying,
                    isOffline = playerState.isPlayingOffline,
                    isScrubbing = isHoldScrubbing,
                    scrubFractionOverride = if (isHoldScrubbing && scrubDurationSec > 0.0) {
                        (scrubTargetSec / scrubDurationSec).toFloat().coerceIn(0f, 1f)
                    } else null
                )
            }
        }
    }
}

private fun formatMiniClock(seconds: Double): String {
    val totalSec = seconds.toLong().coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
private fun MiniPlayerProgressBar(
    progressStateFlow: StateFlow<PlaybackProgressState>,
    isPlaying: Boolean,
    isOffline: Boolean,
    isScrubbing: Boolean = false,
    scrubFractionOverride: Float? = null
) {
    val isDark = isSdDarkTheme()
    val progress by progressStateFlow.collectAsStateWithLifecycle()
    val raw = (scrubFractionOverride ?: progress.progressPercent).coerceIn(0f, 1f)
    val progressAnimatable = remember { Animatable(raw) }
    LaunchedEffect(raw, isPlaying, isScrubbing) {
        val delta = abs(raw - progressAnimatable.value)
        if (isScrubbing || !isPlaying || raw <= 0.005f || delta > 0.12f) {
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
    LaunchedEffect(rawBufferedPct, isOffline, isScrubbing) {
        val delta = abs(rawBufferedPct - bufferedAnimatable.value)
        if (isScrubbing || isOffline || rawBufferedPct <= 0f || delta > 0.15f) {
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
            .height(if (isScrubbing) 4.dp else 2.dp)
            .drawBehind {
                val displayed = (if (isScrubbing && scrubFractionOverride != null) scrubFractionOverride else progressAnimatable.value).coerceIn(0f, 1f)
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
