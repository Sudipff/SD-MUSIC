package com.sdmusic.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.core.graphics.drawable.toBitmap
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
import androidx.compose.ui.graphics.drawscope.withTransform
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
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import com.sdmusic.app.data.model.NowPlayingStyle
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.components.upgradeArtworkUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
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

private fun fallbackLyricsPalette(trackId: String): List<Color> {
    val palettes = listOf(
        listOf(Color(0xFF6366F1), Color(0xFFEC4899), Color(0xFF06B6D4), Color(0xFF7C3AED)),
        listOf(Color(0xFFF97316), Color(0xFFEC4899), Color(0xFF7C3AED), Color(0xFF38BDF8)),
        listOf(Color(0xFF10B981), Color(0xFF3B82F6), Color(0xFF6366F1), Color(0xFF14B8A6)),
        listOf(Color(0xFFE11D48), Color(0xFFF59E0B), Color(0xFF8B5CF6), Color(0xFFEC4899)),
        listOf(Color(0xFF2563EB), Color(0xFF8B5CF6), Color(0xFF22D3EE), Color(0xFFF43F5E))
    )
    return palettes[abs(trackId.hashCode()) % palettes.size]
}

private fun tuneChromaticAccent(argb: Int): Color? {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(argb, hsv)
    val sat = hsv[1]
    val value = hsv[2]
    if (value < 0.08f) return null
    hsv[1] = if (sat < 0.14f) (sat + 0.12f).coerceAtMost(0.32f) else sat.coerceIn(0.45f, 0.92f)
    hsv[2] = value.coerceIn(0.36f, 0.86f)
    return Color(AndroidColor.HSVToColor(hsv))
}

private fun extractQuadrantPalette(bitmap: Bitmap): List<Color>? {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 4 || h < 4) return null

    val quadrants = listOf(
        0 to w / 2 to (0 to h / 2),
        w / 2 to w to (0 to h / 2),
        0 to w / 2 to (h / 2 to h),
        w / 2 to w to (h / 2 to h)
    )
    val picked = ArrayList<Color>(4)
    for ((xRange, yRange) in quadrants) {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        val xStep = ((xRange.second - xRange.first) / 6).coerceAtLeast(1)
        val yStep = ((yRange.second - yRange.first) / 6).coerceAtLeast(1)
        var y = yRange.first
        while (y < yRange.second) {
            var x = xRange.first
            while (x < xRange.second) {
                val px = bitmap.getPixel(x, y)
                if (AndroidColor.alpha(px) > 128) {
                    rSum += AndroidColor.red(px)
                    gSum += AndroidColor.green(px)
                    bSum += AndroidColor.blue(px)
                    count++
                }
                x += xStep
            }
            y += yStep
        }
        if (count > 0) {
            val avg = AndroidColor.rgb(
                (rSum / count).toInt(),
                (gSum / count).toInt(),
                (bSum / count).toInt()
            )
            tuneChromaticAccent(avg)?.let { picked.add(it) }
        }
    }
    return if (picked.size >= 3) {
        while (picked.size < 4) {
            picked.add(picked[picked.size % picked.size])
        }
        picked
    } else {
        null
    }
}

/**
 * Rich, GPU-friendly fluid aurora mesh rendered behind Now Playing & synced lyrics when
 * `animatedLyricsBackground` is enabled. Adapts to album art tones, crossfades smoothly across
 * tracks, and decelerates serenely on pause without animation resets.
 */
@Composable
internal fun AnimatedLyricsBackdrop(
    trackId: String,
    isLyricsMode: Boolean,
    isPlaying: Boolean,
    artworkUrl: String = "",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val fallbackPalette = remember(trackId) { fallbackLyricsPalette(trackId) }
    var targetPalette by remember(trackId) { mutableStateOf(fallbackPalette) }

    LaunchedEffect(trackId, artworkUrl) {
        targetPalette = fallbackPalette
        val cleanUrl = artworkUrl.trim()
        if (cleanUrl.isEmpty()) return@LaunchedEffect
        val extracted = withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(cleanUrl)
                    .size(48)
                    .allowHardware(false)
                    .precision(Precision.INEXACT)
                    .build()
                val result = Coil.imageLoader(context).execute(request)
                if (result is SuccessResult) {
                    val bmp = result.drawable.toBitmap(width = 48, height = 48, config = Bitmap.Config.ARGB_8888)
                    extractQuadrantPalette(bmp)
                } else {
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        if (extracted != null) {
            targetPalette = extracted
        }
    }

    val colorAnimSpec = remember { tween<Color>(durationMillis = 1_100, easing = FastOutSlowInEasing) }
    val c0 by animateColorAsState(targetPalette[0], animationSpec = colorAnimSpec, label = "lyrics_bg_c0")
    val c1 by animateColorAsState(targetPalette[1], animationSpec = colorAnimSpec, label = "lyrics_bg_c1")
    val c2 by animateColorAsState(targetPalette[2], animationSpec = colorAnimSpec, label = "lyrics_bg_c2")
    val c3 by animateColorAsState(targetPalette[3], animationSpec = colorAnimSpec, label = "lyrics_bg_c3")

    val modeBlend by animateFloatAsState(
        targetValue = if (isLyricsMode) 1f else 0f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "lyrics_mode_blend"
    )
    // Distinct energy contrast between playing & paused so the visualizer clearly triggers with music
    val playVitality by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.18f,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "lyrics_play_vitality"
    )
    val speedTarget = when {
        isPlaying && isLyricsMode -> 1.0f
        isPlaying -> 0.85f
        else -> 0.26f
    }
    val driftAmplitude by animateFloatAsState(
        targetValue = speedTarget,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "lyrics_drift_amplitude"
    )

    // Pause the 4 continuous aurora mesh phase animations when paused to eliminate idle CPU/GPU redraws,
    // while keeping exact visual phase continuity when playback resumes.
    val twoPi = (2f * PI).toFloat()
    val frozenPhaseA = remember { mutableFloatStateOf(0f) }
    val frozenPhaseB = remember { mutableFloatStateOf(0f) }
    val frozenPhaseWave = remember { mutableFloatStateOf(0f) }
    val frozenPhaseBeat = remember { mutableFloatStateOf(0f) }
    val latestPhases = remember { FloatArray(4) }
    val phaseAState: State<Float>
    val phaseBState: State<Float>
    val phaseWaveState: State<Float>
    val phaseBeatState: State<Float>
    if (isPlaying) {
        val baseA = remember { frozenPhaseA.floatValue }
        val baseB = remember { frozenPhaseB.floatValue }
        val baseW = remember { frozenPhaseWave.floatValue }
        val baseBeat = remember { frozenPhaseBeat.floatValue }
        val meshTransition = rememberInfiniteTransition(label = "lyrics_aurora_mesh")
        val animA = meshTransition.animateFloat(
            initialValue = 0f,
            targetValue = twoPi,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12_000, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "lyrics_phase_a"
        )
        val animB = meshTransition.animateFloat(
            initialValue = 0f,
            targetValue = twoPi,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 17_000, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "lyrics_phase_b"
        )
        val animWave = meshTransition.animateFloat(
            initialValue = 0f,
            targetValue = twoPi,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4_200, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "lyrics_phase_wave"
        )
        val animBeat = meshTransition.animateFloat(
            initialValue = 0f,
            targetValue = twoPi,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2_100, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "lyrics_phase_beat"
        )
        phaseAState = remember(animA, baseA) { derivedStateOf { (baseA + animA.value) % twoPi } }
        phaseBState = remember(animB, baseB) { derivedStateOf { (baseB + animB.value) % twoPi } }
        phaseWaveState = remember(animWave, baseW) { derivedStateOf { (baseW + animWave.value) % twoPi } }
        phaseBeatState = remember(animBeat, baseBeat) { derivedStateOf { (baseBeat + animBeat.value) % twoPi } }
    } else {
        phaseAState = frozenPhaseA
        phaseBState = frozenPhaseB
        phaseWaveState = frozenPhaseWave
        phaseBeatState = frozenPhaseBeat
    }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            frozenPhaseA.floatValue = latestPhases[0]
            frozenPhaseB.floatValue = latestPhases[1]
            frozenPhaseWave.floatValue = latestPhases[2]
            frozenPhaseBeat.floatValue = latestPhases[3]
        }
    }

    // Pre-allocate wave paths to avoid allocations inside Canvas draw loop
    val wavePathA = remember { Path() }
    val wavePathB = remember { Path() }
    val wavePathC = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("now_playing_animated_lyrics_backdrop")
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val tA = phaseAState.value
        val tB = phaseBState.value
        val tW = phaseWaveState.value
        val tBeat = phaseBeatState.value
        latestPhases[0] = tA
        latestPhases[1] = tB
        latestPhases[2] = tW
        latestPhases[3] = tBeat
        val amp = driftAmplitude
        val vitality = playVitality
        val maxDim = max(w, h)

        val rhythmPulse = 0.5f + 0.5f * sin(tBeat)
        val baseIntensity = (0.20f + 0.24f * modeBlend) * (0.45f + 0.85f * vitality)
        val breatheA = 0.90f + 0.20f * amp * sin(tA * 2f) + 0.06f * vitality * rhythmPulse
        val breatheB = 0.92f + 0.18f * amp * cos(tB * 2f + 1.4f) + 0.05f * vitality * (1f - rhythmPulse)

        // Subtle shifting deep base wash
        val washAngleShift = 0.24f * amp * sin(tA)
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    c0.copy(alpha = (0.14f + 0.14f * modeBlend) * (0.55f + 0.45f * vitality)),
                    c2.copy(alpha = (0.09f + 0.11f * modeBlend) * (0.55f + 0.45f * vitality)),
                    Color(0xFF070910).copy(alpha = 0.30f)
                ),
                start = Offset(w * (0.10f + washAngleShift), 0f),
                end = Offset(w * (0.90f - washAngleShift), h)
            )
        )

        // Lobe 1: Primary upper-left Lissajous fluid field
        val p1 = Offset(
            x = w * (0.26f + 0.30f * amp * sin(tA)),
            y = h * (0.22f + 0.20f * amp * cos(tB * 2f + 0.5f))
        )
        withTransform({
            scale(scaleX = 1.28f, scaleY = 0.94f, pivot = p1)
            rotate(degrees = 24f * sin(tA), pivot = p1)
        }) {
            val r1 = maxDim * 0.56f * breatheA
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c0.copy(alpha = baseIntensity.coerceAtMost(0.72f)), Color.Transparent),
                    center = p1,
                    radius = r1
                ),
                radius = r1,
                center = p1
            )
        }

        // Lobe 2: Vibrant upper-right counter-orbiting highlight
        val p2 = Offset(
            x = w * (0.76f + 0.26f * amp * cos(tB + 1.2f)),
            y = h * (0.34f + 0.24f * amp * sin(tA * 2f + 0.8f))
        )
        withTransform({
            scale(scaleX = 0.96f, scaleY = 1.30f, pivot = p2)
            rotate(degrees = -26f * cos(tB), pivot = p2)
        }) {
            val r2 = maxDim * 0.52f * breatheB
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c1.copy(alpha = (baseIntensity * 0.96f).coerceAtMost(0.68f)), Color.Transparent),
                    center = p2,
                    radius = r2
                ),
                radius = r2,
                center = p2
            )
        }

        // Lobe 3: Focal lyric-stage luminescence wave drifting behind active lyrics
        val p3 = Offset(
            x = w * (0.48f + 0.32f * amp * sin(tB + 2.3f)),
            y = h * (0.48f + 0.16f * amp * sin(tA * 2f + 0.9f))
        )
        val r3 = maxDim * (0.48f + 0.12f * modeBlend) * breatheA
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    c2.copy(alpha = (baseIntensity * (0.76f + 0.28f * modeBlend)).coerceAtMost(0.66f)),
                    c0.copy(alpha = (baseIntensity * 0.24f).coerceAtMost(0.28f)),
                    Color.Transparent
                ),
                center = p3,
                radius = r3
            ),
            radius = r3,
            center = p3
        )

        // Lobe 4: Lower atmospheric anchor
        val p4 = Offset(
            x = w * (0.30f + 0.28f * amp * cos(tA + 2.6f)),
            y = h * (0.80f + 0.14f * amp * sin(tB * 2f + 1.9f))
        )
        withTransform({
            scale(scaleX = 1.35f, scaleY = 0.88f, pivot = p4)
        }) {
            val r4 = maxDim * 0.54f * breatheB
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c3.copy(alpha = (baseIntensity * 0.92f).coerceAtMost(0.64f)), Color.Transparent),
                    center = p4,
                    radius = r4
                ),
                radius = r4,
                center = p4
            )
        }

        // Lobe 5: Diagonal aurora ribbon shimmer across lyrics stage
        val ribbonShift = 0.28f * amp * sin(tA + 0.6f)
        drawRect(
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    (0.35f + ribbonShift * 0.4f).coerceIn(0.12f, 0.48f) to c1.copy(alpha = (0.05f + 0.12f * modeBlend) * vitality),
                    (0.65f + ribbonShift * 0.4f).coerceIn(0.52f, 0.88f) to c2.copy(alpha = (0.04f + 0.10f * modeBlend) * vitality),
                    1.0f to Color.Transparent
                ),
                start = Offset(0f, h * (0.22f - ribbonShift)),
                end = Offset(w, h * (0.78f + ribbonShift))
            )
        )

        // Animated music visualizer: layered harmonic aurora wave ribbons & soft ambient spectrum columns
        val visualizerAlpha = vitality * (0.38f + 0.62f * modeBlend)
        if (visualizerAlpha > 0.03f) {
            val steps = 28
            val dx = w / steps.toFloat()

            // Helper to trace a smooth organic filled wave ribbon anchored to the bottom
            fun traceWave(
                path: Path,
                baseYFraction: Float,
                amplitudeDp: Float,
                freqA: Float,
                freqB: Float,
                speedOffset: Float,
                phaseShift: Float
            ) {
                path.reset()
                val baseY = h * baseYFraction
                val waveAmp = amplitudeDp.dp.toPx() * (0.35f + 0.65f * vitality)
                path.moveTo(0f, h)
                for (i in 0..steps) {
                    val norm = i.toFloat() / steps.toFloat()
                    val x = i * dx
                    val primary = sin(norm * freqA * PI.toFloat() + tW + phaseShift)
                    val secondary = cos(norm * freqB * PI.toFloat() - tW * speedOffset + phaseShift * 1.4f)
                    val swell = 0.68f + 0.32f * sin(tBeat + norm * PI.toFloat())
                    val y = baseY + (primary * 0.62f + secondary * 0.38f) * waveAmp * swell
                    path.lineTo(x, y)
                }
                path.lineTo(w, h)
                path.close()
            }

            traceWave(wavePathA, baseYFraction = 0.72f, amplitudeDp = 34f, freqA = 2.4f, freqB = 3.8f, speedOffset = 1.0f, phaseShift = 0.0f)
            drawPath(
                path = wavePathA,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        c0.copy(alpha = 0.24f * visualizerAlpha),
                        c1.copy(alpha = 0.09f * visualizerAlpha),
                        Color.Transparent
                    ),
                    startY = h * 0.60f,
                    endY = h
                )
            )

            traceWave(wavePathB, baseYFraction = 0.79f, amplitudeDp = 26f, freqA = 3.2f, freqB = 2.0f, speedOffset = 2.0f, phaseShift = 1.9f)
            drawPath(
                path = wavePathB,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        c2.copy(alpha = 0.22f * visualizerAlpha),
                        c3.copy(alpha = 0.10f * visualizerAlpha),
                        Color.Transparent
                    ),
                    startY = h * 0.68f,
                    endY = h
                )
            )

            // Crisp luminous crest line floating gently across the mid-lower stage
            wavePathC.reset()
            val crestBaseY = h * 0.73f
            val crestAmp = 28.dp.toPx() * (0.30f + 0.70f * vitality)
            for (i in 0..steps) {
                val norm = i.toFloat() / steps.toFloat()
                val x = i * dx
                val y = crestBaseY + (sin(norm * 2.4f * PI.toFloat() + tW) * 0.6f + cos(norm * 4.2f * PI.toFloat() - tW * 2f) * 0.4f) * crestAmp
                if (i == 0) wavePathC.moveTo(x, y) else wavePathC.lineTo(x, y)
            }
            drawPath(
                path = wavePathC,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        c1.copy(alpha = 0.34f * visualizerAlpha),
                        Color.White.copy(alpha = 0.20f * visualizerAlpha),
                        c2.copy(alpha = 0.30f * visualizerAlpha),
                        Color.Transparent
                    )
                ),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )

            // Soft glowing ambient equalizer bars along bottom edge (clearly reacts when music plays)
            val barCount = 24
            val slotW = w / barCount.toFloat()
            val barW = slotW * 0.44f
            val maxBarH = h * (0.14f + 0.08f * modeBlend)
            for (i in 0 until barCount) {
                val norm = i.toFloat() / (barCount - 1).coerceAtLeast(1)
                val centerWeight = sin(norm * PI.toFloat()).coerceIn(0.25f, 1.0f)
                val osc1 = 0.5f + 0.5f * sin(tW * 2f + i * 0.72f)
                val osc2 = 0.5f + 0.5f * cos(tBeat * 2f - i * 0.48f)
                val barLevel = (0.16f + 0.84f * (osc1 * 0.60f + osc2 * 0.40f)) * centerWeight * vitality
                val barH = maxBarH * barLevel
                val left = i * slotW + (slotW - barW) * 0.5f
                val barColor = if (i % 2 == 0) c1 else c2
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            barColor.copy(alpha = (0.28f * visualizerAlpha * centerWeight).coerceAtMost(0.32f)),
                            Color.Transparent
                        ),
                        startY = h - barH,
                        endY = h
                    ),
                    topLeft = Offset(left, h - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }

        // Soft top/bottom vignette in Lyrics mode so white active & inactive lyrics remain crisp
        if (modeBlend > 0.01f) {
            drawRect(
                brush = Brush.verticalGradient(
                    0.00f to Color.Black.copy(alpha = 0.24f * modeBlend),
                    0.22f to Color.Transparent,
                    0.76f to Color.Transparent,
                    1.00f to Color.Black.copy(alpha = 0.30f * modeBlend)
                )
            )
        }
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
            modifier = boxModifier.clip(shape)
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
                    .padding(horizontal = if (compactDeck) 16.dp else 24.dp)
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
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = if (compactDeck) 20.sp else 22.sp),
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
                    .padding(horizontal = if (compactDeck) 14.dp else 20.dp)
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
                            .padding(start = if (compactDeck) 12.dp else 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = if (compactDeck) 19.sp else 22.sp
                                ),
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
                    .padding(horizontal = if (compactDeck) 16.dp else 22.dp)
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
                Spacer(Modifier.height(if (compactDeck) 14.dp else 24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compactDeck) 6.dp else 8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = if (compactDeck) 21.sp else 26.sp,
                                lineHeight = if (compactDeck) 25.sp else 30.sp
                            ),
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
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Add to playlist", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = onToggleLike, modifier = Modifier.testTag("np_cover_star_like")) {
                            Icon(
                                imageVector = if (isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = if (isLiked) "Liked" else "Like",
                                tint = if (isLiked) Color(0xFFFDE047) else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = onMoreClick, modifier = Modifier.testTag("np_cover_more_button")) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = Color.White, modifier = Modifier.size(20.dp))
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
                            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 68.dp),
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
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = if (compactDeck) 18.sp else 22.sp
                                ),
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
    val bitrateText = when {
        bitrateKbps == null -> "-- kbps · $sampleKhz kHz"
        bitrateKbps >= 250 -> "HQ · $bitrateKbps kbps · $sampleKhz kHz"
        else -> "$bitrateKbps kbps · $sampleKhz kHz"
    }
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
                        val thumbRadius = 7.dp.toPx()
                        val thumbCenterX = if (size.width > thumbRadius * 2f) {
                            activeW.coerceIn(thumbRadius, size.width - thumbRadius)
                        } else {
                            size.width / 2f
                        }
                        drawCircle(
                            color = Color.White,
                            radius = thumbRadius,
                            center = Offset(thumbCenterX, cy)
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
                        val thumbX = if (size.width > handleW) {
                            (size.width * displayedFraction).coerceIn(handleW / 2f, size.width - handleW / 2f)
                        } else {
                            size.width / 2f
                        }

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
                // Animated wavy sine progress bar (only runs infinite transition while playing)
                val wavePhase by if (isPlaying) {
                    val waveTransition = rememberInfiniteTransition(label = "expressive_wave")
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
                        val thumbMargin = 7.dp.toPx()
                        val thumbPos = if (size.width > thumbMargin * 2f) {
                            activeX.coerceIn(thumbMargin, size.width - thumbMargin)
                        } else {
                            size.width / 2f
                        }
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
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("now_playing_quality_badge"),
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
    isCompactDocked: Boolean = false,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit
) {
    val sideBtnSize = if (compactDeck) 48.dp else 56.dp
    val sideIconSize: Dp = if (isCompactDocked) 26.dp else if (isLandscapeSplit) 30.dp else if (compactDeck) 32.dp else 36.dp
    val playBtnHeight = if (isCompactDocked) 48.dp else if (isLandscapeSplit) 56.dp else if (compactDeck) 60.dp else 66.dp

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
                        .size(width = if (isLandscapeSplit || compactDeck) 80.dp else 92.dp, height = playBtnHeight)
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
