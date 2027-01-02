package com.sdmusic.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.model.AnalyticsCalendarDay
import com.sdmusic.app.data.model.AnalyticsMusicRatio
import com.sdmusic.app.data.model.ListeningAnalyticsSnapshot
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.GLASS_BLUR_RADIUS
import com.sdmusic.app.ui.theme.GLASS_FROSTED_ALPHA_DARK
import com.sdmusic.app.ui.theme.GLASS_SPECULAR_STRENGTH_DARK
import com.sdmusic.app.ui.theme.GlassContrastIcon
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.rememberGlassTextShadow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val AnalyticsSky = Color(0xFF8FD3FE)
internal val AnalyticsMint = Color(0xFF6EE7B7)
internal val AnalyticsLavender = Color(0xFFC4B5FD)
internal val AnalyticsCoral = Color(0xFFF87171)

private val HEATMAP_EMPTY = Color(0xFF282022)
private val HEATMAP_L1 = Color(0xFF3E4A59)
private val HEATMAP_L2 = Color(0xFF5D7694)
private val HEATMAP_L3 = Color(0xFF7CA7CE)
private val HEATMAP_L4 = Color(0xFF9CD8FF)

private fun heatmapColor(level: Int): Color = when (level) {
    0 -> HEATMAP_EMPTY
    1 -> HEATMAP_L1
    2 -> HEATMAP_L2
    3 -> HEATMAP_L3
    else -> HEATMAP_L4
}

/**
 * GitHub-style 7-row listening activity heatmap matching the reference screenshot.
 * Scrolls horizontally and anchors at the latest week; tapping any cell displays that day's count.
 */
@Composable
fun ListeningCalendarHeatmap(
    days: List<AnalyticsCalendarDay>,
    monthHeaders: List<Pair<Int, String>>,
    totalPlays: Int,
    activeDays: Int,
    modifier: Modifier = Modifier
) {
    var selectedDay by remember(days) { mutableStateOf<AnalyticsCalendarDay?>(null) }
    val scrollState = rememberScrollState()
    LaunchedEffect(days.size) {
        if (scrollState.maxValue > 0) {
            scrollState.scrollTo(scrollState.maxValue)
        }
    }

    val weekCount = (days.maxOfOrNull { it.weekIndex } ?: 0) + 1
    val cellSize = 11.dp
    val cellGap = 3.dp
    val weekStep = cellSize + cellGap
    val monthByWeek = remember(monthHeaders) { monthHeaders.toMap() }
    val groupedByWeek = remember(days) { days.groupBy { it.weekIndex } }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Listening calendar",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(end = 8.dp)
            )
            Text(
                text = "$totalPlays plays · $activeDays days",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = Color.White.copy(alpha = 0.68f),
                maxLines = 1
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            // Day-of-week labels (Mon / Wed / Fri)
            Column(
                modifier = Modifier
                    .padding(top = 18.dp, end = 6.dp)
                    .height(cellSize * 7 + cellGap * 6),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Mon", fontSize = 9.5.sp, color = Color.White.copy(alpha = 0.56f), lineHeight = 11.sp)
                Text("Wed", fontSize = 9.5.sp, color = Color.White.copy(alpha = 0.56f), lineHeight = 11.sp)
                Text("Fri", fontSize = 9.5.sp, color = Color.White.copy(alpha = 0.56f), lineHeight = 11.sp)
            }

            // Scrollable week columns
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(cellGap)
            ) {
                for (w in 0 until weekCount) {
                    val colDays = groupedByWeek[w].orEmpty().sortedBy { it.dayOfWeek }
                    Column(horizontalAlignment = Alignment.Start) {
                        Box(
                            modifier = Modifier
                                .width(weekStep)
                                .height(16.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            val label = monthByWeek[w]
                            if (label != null) {
                                Text(
                                    text = label,
                                    fontSize = 10.sp,
                                    color = Color.White.copy(alpha = 0.62f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(cellGap)) {
                            for (dow in 0..6) {
                                val cell = colDays.firstOrNull { it.dayOfWeek == dow }
                                val isSelected = cell != null && selectedDay?.epochDay == cell.epochDay
                                Box(
                                    modifier = Modifier
                                        .size(cellSize)
                                        .clip(RoundedCornerShape(2.5.dp))
                                        .background(heatmapColor(cell?.intensityLevel ?: 0))
                                        .then(
                                            if (isSelected) {
                                                Modifier.border(
                                                    width = 1.dp,
                                                    color = Color.White,
                                                    shape = RoundedCornerShape(2.5.dp)
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable(enabled = cell != null) {
                                            selectedDay = if (isSelected) null else cell
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = selectedDay?.let { day ->
                    val word = if (day.plays == 1) "play" else "plays"
                    "${day.dateLabel} · ${day.plays} $word"
                } ?: "Tap a day to see its plays",
                fontSize = 11.sp,
                color = if (selectedDay != null) AnalyticsSky else Color.White.copy(alpha = 0.56f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .testTag("analytics_calendar_caption")
            )
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("Less", fontSize = 10.sp, color = Color.White.copy(alpha = 0.56f))
                for (lvl in 0..4) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(heatmapColor(lvl))
                    )
                }
                Text("More", fontSize = 10.sp, color = Color.White.copy(alpha = 0.56f))
            }
        }
    }
}

/**
 * Three concentric radial progress rings comparing unique Songs, Albums, and Artists
 * in the selected period versus the previous period.
 */
@Composable
fun MusicRatioRingsCard(
    ratio: AnalyticsMusicRatio,
    modifier: Modifier = Modifier
) {
    val maxCurrent = maxOf(ratio.songs, ratio.albums, ratio.artists, 1).toFloat()
    val songsSweep = ((ratio.songs.toFloat() / maxCurrent) * 290f).coerceIn(18f, 320f)
    val albumsSweep = ((ratio.albums.toFloat() / maxCurrent) * 290f).coerceIn(if (ratio.albums > 0) 18f else 0f, 320f)
    val artistsSweep = ((ratio.artists.toFloat() / maxCurrent) * 290f).coerceIn(if (ratio.artists > 0) 18f else 0f, 320f)

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Music ratio",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(14.dp))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isNarrow = maxWidth < 330.dp
            val chartSize = if (isNarrow) 128.dp else 164.dp
            val strokeDp = if (isNarrow) 8.5.dp else 11.dp
            val gapDp = if (isNarrow) 13.dp else 17.dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 14.dp else 22.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .size(chartSize)
                        .padding(4.dp)
                ) {
                    val strokeWidth = strokeDp.toPx()
                    val ringGap = gapDp.toPx()
                    val minDim = size.minDimension
                    val center = Offset(size.width / 2f, size.height / 2f)

                fun drawRing(inset: Float, sweep: Float, color: Color) {
                    val diameter = (minDim - inset * 2f).coerceAtLeast(strokeWidth)
                    val topLeft = Offset(center.x - diameter / 2f, center.y - diameter / 2f)
                    val arcSize = Size(diameter, diameter)
                    drawArc(
                        color = Color.White.copy(alpha = 0.08f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                    if (sweep > 0f) {
                        drawArc(
                            color = color,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }
                }

                drawRing(inset = strokeWidth / 2f, sweep = if (ratio.songs > 0) songsSweep else 0f, color = AnalyticsSky)
                drawRing(inset = strokeWidth / 2f + ringGap, sweep = albumsSweep, color = AnalyticsMint)
                drawRing(inset = strokeWidth / 2f + ringGap * 2f, sweep = artistsSweep, color = AnalyticsLavender)
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RatioLegendItem(
                    dotColor = AnalyticsSky,
                    label = "Songs",
                    value = ratio.songs,
                    previous = ratio.previousSongs
                )
                RatioLegendItem(
                    dotColor = AnalyticsMint,
                    label = "Albums",
                    value = ratio.albums,
                    previous = ratio.previousAlbums
                )
                RatioLegendItem(
                    dotColor = AnalyticsLavender,
                    label = "Artists",
                    value = ratio.artists,
                    previous = ratio.previousArtists
                )
            }
            }
        }
    }
}

@Composable
private fun RatioLegendItem(
    dotColor: Color,
    label: String,
    value: Int,
    previous: Int
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                fontSize = 11.5.sp,
                color = Color.White.copy(alpha = 0.72f)
            )
        }
        Text(
            text = value.toString(),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Text(
            text = "previously $previous",
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.50f)
        )
    }
}

/**
 * 24-hour polar wedge radial clock illustrating listening activity by hour of day.
 */
@Composable
fun ListeningFingerprintChart(
    hourlyDistribution: List<Int>,
    busiestHour: Int,
    busiestHourPlays: Int,
    modifier: Modifier = Modifier
) {
    val maxPlays = (hourlyDistribution.maxOrNull() ?: 0).coerceAtLeast(1)

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Listening fingerprint",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(14.dp))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isNarrow = maxWidth < 330.dp
            val clockSize = if (isNarrow) 132.dp else 168.dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 14.dp else 20.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .size(clockSize)
                        .padding(4.dp)
                ) {
                val outerR = size.minDimension / 2f
                val innerR = outerR * 0.44f
                val center = Offset(size.width / 2f, size.height / 2f)
                val stepAngle = 360f / 24f
                val gapDeg = 1.4f

                for (h in 0 until 24) {
                    val plays = hourlyDistribution.getOrElse(h) { 0 }
                    val intensity = if (maxPlays > 0) plays.toFloat() / maxPlays.toFloat() else 0f
                    val barOuterR = if (plays > 0) {
                        innerR + (outerR - innerR) * (0.28f + 0.72f * intensity)
                    } else {
                        outerR
                    }
                    val startAngle = -90f + h * stepAngle + gapDeg / 2f
                    val sweep = stepAngle - gapDeg
                    val wedgeColor = when {
                        plays <= 0 -> Color.White.copy(alpha = 0.07f)
                        h == busiestHour -> Color(0xFFB5E4FF)
                        intensity >= 0.65f -> Color(0xFF8FD3FE)
                        intensity >= 0.35f -> Color(0xFF6B9EC2)
                        else -> Color(0xFF47637A)
                    }

                    // Draw faint full-sector guide ring behind active bars
                    val guideThickness = outerR - innerR
                    val guideMidR = innerR + guideThickness / 2f
                    drawArc(
                        color = Color.White.copy(alpha = 0.045f),
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(center.x - guideMidR, center.y - guideMidR),
                        size = Size(guideMidR * 2f, guideMidR * 2f),
                        style = Stroke(width = guideThickness, cap = StrokeCap.Butt)
                    )

                    if (plays > 0) {
                        val activeThickness = barOuterR - innerR
                        val activeMidR = innerR + activeThickness / 2f
                        drawArc(
                            color = wedgeColor,
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(center.x - activeMidR, center.y - activeMidR),
                            size = Size(activeMidR * 2f, activeMidR * 2f),
                            style = Stroke(width = activeThickness, cap = StrokeCap.Butt)
                        )
                    }

                    // Tiny subtle clock separator tick at outer rim
                    val rad = (startAngle * PI / 180.0)
                    val tickStart = Offset(
                        center.x + (innerR - 3f) * cos(rad).toFloat(),
                        center.y + (innerR - 3f) * sin(rad).toFloat()
                    )
                    val tickEnd = Offset(
                        center.x + outerR * cos(rad).toFloat(),
                        center.y + outerR * sin(rad).toFloat()
                    )
                    drawLine(
                        color = Color.Black.copy(alpha = 0.25f),
                        start = tickStart,
                        end = tickEnd,
                        strokeWidth = 1f
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column {
                    Text(
                        text = "Busiest hour",
                        fontSize = 11.5.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (busiestHourPlays > 0) {
                            ListeningAnalyticsEngine.formatHourRange(busiestHour)
                        } else "—",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Column {
                    Text(
                        text = "Plays in that hour",
                        fontSize = 11.5.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = busiestHourPlays.toString(),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            }
        }
    }
}

/**
 * Miniature crumpled thermal-receipt thumbnail shown inside the "Your listening receipt" card.
 */
@Composable
fun MiniReceiptThumbnail(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(width = 44.dp, height = 52.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFFF3F4F6))
    ) {
        coil.compose.AsyncImage(
            model = com.sdmusic.app.R.drawable.img_receipt_paper,
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 5.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "SD MUSIC",
                fontSize = 5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF18181B),
                letterSpacing = 0.2.sp
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.8.dp)
                    .background(Color(0xFF52525B))
            )
            val widths = listOf(1f, 0.85f, 0.94f, 0.72f, 0.92f)
            widths.forEach { frac ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .height(1.8.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Color(0xFF27272A).copy(alpha = 0.7f))
                )
            }
        }
    }
}

/**
 * Full-screen photorealistic crumpled-paper thermal Listening Receipt matching the
 * user's reference screenshot, featuring ORDER/QTY/ITEM/Amt rows, totals, cardholder
 * block, dynamic barcode, and Save image + Share action pills.
 */
@Immutable
private data class ReceiptTrackRowData(
    val key: String,
    val playsText: String,
    val labelUpper: String,
    val amtText: String
)

@Composable
fun ListeningReceiptDialog(
    snapshot: ListeningAnalyticsSnapshot,
    userName: String = "",
    isSaving: Boolean = false,
    isSharing: Boolean = false,
    inShell: Boolean = false,
    onDismiss: () -> Unit,
    onSaveImage: () -> Unit = {},
    onShareReceipt: () -> Unit = {}
) {
    val displayName = remember(userName) {
        userName.trim().ifBlank { "LISTENER" }.uppercase()
    }
    val orderLabel = remember(snapshot.totalPlays, displayName) {
        "ORDER ${ReceiptImageExporter.formatOrderNumber(snapshot.totalPlays)} FOR ${displayName.take(22)}"
    }
    val cardholderLabel = remember(displayName) {
        "CARDHOLDER: ${displayName.take(24)}"
    }
    val trackRows = remember(snapshot.topTracks) {
        snapshot.topTracks.take(10).mapIndexed { idx, stat ->
            ReceiptTrackRowData(
                key = "r_${stat.track.videoId}_$idx",
                playsText = stat.plays.toString(),
                labelUpper = "${stat.track.title} - ${stat.track.artist}".uppercase(),
                amtText = ReceiptImageExporter.formatTrackAmt(
                    stat.listenedMs / stat.plays.coerceAtLeast(1),
                    stat.track.durationSeconds
                )
            )
        }
    }
    val itemCount = remember(snapshot.topTracks, snapshot.totalPlays) {
        snapshot.topTracks.take(10).sumOf { it.plays }.takeIf { it > 0 } ?: snapshot.totalPlays
    }
    val totalMsFormatted = remember(snapshot.topTracks, snapshot.quickFacts.totalListenedMs) {
        val ms = snapshot.topTracks.take(10).sumOf { it.listenedMs }
            .takeIf { it > 0L } ?: snapshot.quickFacts.totalListenedMs
        ReceiptImageExporter.formatTotalHMS(ms)
    }
    val dateLine = remember { ReceiptImageExporter.formatFullDateUpper() }
    val authCode = remember(snapshot) { ReceiptImageExporter.computeAuthCode(snapshot) }
    val periodUpper = remember(snapshot.range) { snapshot.range.label.uppercase() }
    val barcodeWeights = remember(snapshot.periodLabel, snapshot.totalPlays) {
        ReceiptImageExporter.buildBarcodeWeights("${snapshot.periodLabel}_${snapshot.totalPlays}")
    }
    val barcodeTotalUnits = remember(barcodeWeights) {
        barcodeWeights.sum() + (barcodeWeights.size - 1) * 1.15f
    }
    val ink = remember { Color(0xFF18181B) }
    val inkSoft = remember { Color(0xFF27272A) }
    val backdropTopColor = remember { Color(0xFF220B0F) }
    val backdropBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to backdropTopColor,
                0.45f to Color(0xFF130608),
                1.0f to Color(0xFF0A0406)
            )
        )
    }
    val hostStatusTopInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val hostSafeTopInset = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val hostNavBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val hostSafeBottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()

    val context = LocalContext.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
    val visibilityState = remember { MutableTransitionState(false) }
    var isClosing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visibilityState.targetState = true
    }

    val requestDismiss: () -> Unit = {
        if (!isClosing) {
            isClosing = true
            visibilityState.targetState = false
        }
    }

    val latestOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(isClosing, visibilityState.isIdle, visibilityState.currentState) {
        if (isClosing && visibilityState.isIdle && !visibilityState.currentState) {
            latestOnDismiss()
        }
    }
    LaunchedEffect(isClosing) {
        if (isClosing) {
            kotlinx.coroutines.delay(500L)
            latestOnDismiss()
        }
    }

    val body: @Composable () -> Unit = {
        val headerTextShadow = rememberGlassTextShadow(isDark = true)
        val dialogStatusTopInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val dialogSafeTopInset = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        val effectiveStatusTopInset = if (inShell) {
            maxOf(dialogStatusTopInset, dialogSafeTopInset)
        } else {
            maxOf(hostStatusTopInset, hostSafeTopInset, dialogStatusTopInset, dialogSafeTopInset)
        }
        val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val safeBottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
        val systemBottomInset = if (inShell) {
            maxOf(navBottomInset, safeBottomInset)
        } else {
            maxOf(navBottomInset, safeBottomInset, hostNavBottomInset, hostSafeBottomInset)
        }
        val tapBlocker = remember { MutableInteractionSource() }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (inShell) {
                        Modifier.clickable(
                            interactionSource = tapBlocker,
                            indication = null,
                            onClick = {}
                        )
                    } else {
                        Modifier
                    }
                )
                .testTag("analytics_receipt_dialog")
        ) {
        // Dialog window styling is applied in the !inShell branch below.
            AnimatedVisibility(
                visibleState = visibilityState,
                enter = fadeIn(
                    animationSpec = tween(
                        durationMillis = if (reducedMotion) 120 else 240,
                        easing = SdMotion.StandardEasing
                    )
                ),
                exit = fadeOut(
                    animationSpec = tween(
                        durationMillis = if (reducedMotion) 100 else 220,
                        easing = SdMotion.EmphasizedAccelerate
                    )
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(backdropBrush)
                )
            }
            val isLandscapeCompact = maxWidth > maxHeight && maxHeight < 540.dp
            val useTwoColumnLandscape = maxWidth > maxHeight && maxWidth >= 540.dp
            val stackPortraitButtons = maxWidth < 330.dp || LocalDensity.current.fontScale >= 1.25f
            val pinnedBottomPad = if (isLandscapeCompact) {
                maxOf(systemBottomInset + 10.dp, 14.dp)
            } else {
                maxOf(systemBottomInset + 28.dp, 68.dp)
            }
            val receiptMaxWidth = if (maxWidth >= 600.dp) 460.dp else 420.dp
            val receiptHPad = if (maxWidth < 360.dp) 10.dp else 14.dp
            val paperContentHPad = if (maxWidth < 360.dp) 12.dp else 16.dp
            val paperContentVPad = if (isLandscapeCompact) 10.dp else 12.dp
            val headerBgColor = backdropTopColor
            val headerBlurTintBrush = remember {
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF3A131D),
                        Color(0xFF220B0F),
                        Color(0xFF441824),
                        Color(0xFF1A080C)
                    )
                )
            }
            val headerSolidScrimBrush = remember {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xEB220B0F),
                        0.65f to Color(0xD9280E14),
                        1.0f to Color(0xE61E0A0E)
                    )
                )
            }

            val paperContent: @Composable BoxScope.() -> Unit = {
                coil.compose.AsyncImage(
                    model = com.sdmusic.app.R.drawable.img_receipt_paper,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(
                        horizontal = paperContentHPad,
                        vertical = paperContentVPad
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    item(key = "header") {
                        Text(
                            text = "SD MUSIC",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                            color = ink,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = periodUpper,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            letterSpacing = 0.8.sp,
                            color = inkSoft
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = orderLabel,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = inkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = dateLine,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = inkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ReceiptThermalDashedDivider(inkSoft)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "QTY  ITEM",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = inkSoft
                            )
                            Text(
                                text = "AMT",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = inkSoft
                            )
                        }
                        ReceiptThermalDashedDivider(inkSoft)
                    }

                    if (trackRows.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = "—   NO PLAYS RECORDED YET",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = inkSoft,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            )
                        }
                    } else {
                        items(trackRows.size, key = { idx -> trackRows[idx].key }) { idx ->
                            val row = trackRows[idx]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = row.playsText,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp,
                                    color = inkSoft,
                                    modifier = Modifier.width(32.dp)
                                )
                                Text(
                                    text = row.labelUpper,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp,
                                    lineHeight = 14.sp,
                                    color = inkSoft,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp)
                                )
                                Text(
                                    text = row.amtText,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = inkSoft
                                )
                            }
                        }
                    }

                    item(key = "totals_footer") {
                        ReceiptThermalDashedDivider(inkSoft)
                        ReceiptRow("ITEM COUNT:", itemCount.toString())
                        Spacer(Modifier.height(4.dp))
                        ReceiptRow("TOTAL:", totalMsFormatted, emphasize = true)
                        ReceiptThermalDashedDivider(inkSoft)
                        Text(
                            text = "CARD #: **** **** **** ${snapshot.yearLabel}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = inkSoft,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "AUTH CODE: $authCode",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = inkSoft,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = cardholderLabel,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = inkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "THANK YOU FOR LISTENING!",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            letterSpacing = 0.6.sp,
                            color = inkSoft,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .height(34.dp)
                        ) {
                            if (barcodeTotalUnits <= 0f) return@Canvas
                            val unitPx = size.width / barcodeTotalUnits
                            var x = 0f
                            for (idx in barcodeWeights.indices) {
                                val w = barcodeWeights[idx] * unitPx
                                if (idx % 2 == 0) {
                                    drawRect(
                                        color = ink,
                                        topLeft = Offset(x, 0f),
                                        size = Size(w, size.height)
                                    )
                                }
                                x += w + unitPx * 1.15f
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "sdmusic.app",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = inkSoft.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            val contentEnter = if (reducedMotion) {
                fadeIn(tween(120))
            } else {
                slideInVertically(
                    animationSpec = tween(durationMillis = 360, easing = SdMotion.EmphasizedDecelerate),
                    initialOffsetY = { fullHeight -> (fullHeight * 0.28f).toInt() }
                ) + fadeIn(
                    animationSpec = tween(durationMillis = 240, easing = SdMotion.StandardEasing)
                ) + scaleIn(
                    animationSpec = tween(durationMillis = 360, easing = SdMotion.EmphasizedDecelerate),
                    initialScale = 0.94f
                )
            }
            val contentExit = if (reducedMotion) {
                fadeOut(tween(100))
            } else {
                slideOutVertically(
                    animationSpec = tween(durationMillis = 280, easing = SdMotion.EmphasizedAccelerate),
                    targetOffsetY = { fullHeight -> (fullHeight * 0.30f).toInt() }
                ) + fadeOut(
                    animationSpec = tween(durationMillis = 200, easing = SdMotion.EmphasizedAccelerate)
                ) + scaleOut(
                    animationSpec = tween(durationMillis = 280, easing = SdMotion.EmphasizedAccelerate),
                    targetScale = 0.94f
                )
            }

            AnimatedVisibility(
                visibleState = visibilityState,
                enter = contentEnter,
                exit = contentExit,
                modifier = Modifier.fillMaxSize()
            ) {
                if (useTwoColumnLandscape) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = effectiveStatusTopInset, bottom = systemBottomInset)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                modifier = Modifier
                                    .widthIn(max = 420.dp)
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                                    .testTag("analytics_receipt_paper"),
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFEDEDEF),
                                shadowElevation = 16.dp
                            ) {
                                Box(content = paperContent)
                            }
                        }

                        Column(
                            modifier = Modifier
                                .widthIn(min = 212.dp, max = 264.dp)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("analytics_receipt_header")
                            ) {
                                GlossyGlassSurface(
                                    shape = CircleShape,
                                    shadowElevation = 10.dp,
                                    frostedAlpha = GLASS_FROSTED_ALPHA_DARK,
                                    specularStrength = GLASS_SPECULAR_STRENGTH_DARK,
                                    forceDarkGlass = true,
                                    blurRadius = GLASS_BLUR_RADIUS,
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .size(48.dp)
                                ) {
                                    IconButton(
                                        onClick = requestDismiss,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .testTag("analytics_receipt_close_button")
                                    ) {
                                        GlassContrastIcon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Close receipt",
                                            tint = Color.White,
                                            isDark = true,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Share your receipt",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        shadow = headerTextShadow
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center
                                )
                                if (snapshot.periodLabel.isNotBlank()) {
                                    Text(
                                        text = snapshot.periodLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.72f),
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    ReceiptActionButtons(
                                        isSaving = isSaving,
                                        isSharing = isSharing,
                                        onSaveImage = onSaveImage,
                                        onShareReceipt = onShareReceipt,
                                        stackVertically = true
                                    )
                                }
                            }

                            Spacer(Modifier.height(4.dp))
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Pinned top header: blurred page-tinted backdrop covering status bar + header completely
                        Surface(
                            color = headerBgColor,
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("analytics_receipt_header")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clipToBounds()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(headerBgColor.copy(alpha = 0.86f))
                                )
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .blur(26.dp)
                                        .background(headerBlurTintBrush)
                                )
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(headerSolidScrimBrush)
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = effectiveStatusTopInset)
                                        .windowInsetsPadding(
                                            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                                        )
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = 14.dp,
                                                end = 14.dp,
                                                top = 4.dp,
                                                bottom = if (isLandscapeCompact) 4.dp else 6.dp
                                            )
                                            .heightIn(min = if (isLandscapeCompact) 48.dp else 52.dp)
                                    ) {
                                        GlossyGlassSurface(
                                            shape = CircleShape,
                                            shadowElevation = 10.dp,
                                            frostedAlpha = GLASS_FROSTED_ALPHA_DARK,
                                            specularStrength = GLASS_SPECULAR_STRENGTH_DARK,
                                            forceDarkGlass = true,
                                            blurRadius = GLASS_BLUR_RADIUS,
                                            modifier = Modifier
                                                .align(Alignment.CenterStart)
                                                .size(48.dp)
                                        ) {
                                            IconButton(
                                                onClick = requestDismiss,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .testTag("analytics_receipt_close_button")
                                            ) {
                                                GlassContrastIcon(
                                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                                    contentDescription = "Close receipt",
                                                    tint = Color.White,
                                                    isDark = true,
                                                    modifier = Modifier.size(26.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Share your receipt",
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = if (isLandscapeCompact) 16.sp else 17.sp,
                                                shadow = headerTextShadow
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .align(Alignment.Center)
                                                .padding(horizontal = 58.dp)
                                        )
                                    }
                                    HorizontalDivider(
                                        color = Color.White.copy(alpha = 0.16f),
                                        thickness = 0.8.dp
                                    )
                                }
                            }
                        }

                        // Scrollable receipt paper fills remaining vertical space between top header & pinned bottom buttons
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                                .padding(
                                    start = if (isLandscapeCompact) 16.dp else receiptHPad,
                                    end = if (isLandscapeCompact) 16.dp else receiptHPad,
                                    top = if (isLandscapeCompact) 4.dp else 8.dp,
                                    bottom = if (isLandscapeCompact) 4.dp else 10.dp
                                ),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Surface(
                                modifier = Modifier
                                    .widthIn(max = receiptMaxWidth)
                                    .fillMaxWidth()
                                    .testTag("analytics_receipt_paper"),
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFFEDEDEF),
                                shadowElevation = if (isLandscapeCompact) 14.dp else 18.dp
                            ) {
                                Box(content = paperContent)
                            }
                        }

                        // Pinned bottom action bar: Save image (Download) and Share raised clearly above nav bar / bottom edge
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                                .padding(
                                    start = if (isLandscapeCompact) 16.dp else 14.dp,
                                    end = if (isLandscapeCompact) 16.dp else 14.dp,
                                    top = if (isLandscapeCompact) 6.dp else 12.dp,
                                    bottom = pinnedBottomPad
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!isLandscapeCompact && stackPortraitButtons) {
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = receiptMaxWidth)
                                        .fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    ReceiptActionButtons(
                                        isSaving = isSaving,
                                        isSharing = isSharing,
                                        onSaveImage = onSaveImage,
                                        onShareReceipt = onShareReceipt,
                                        stackVertically = true
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .widthIn(max = receiptMaxWidth)
                                        .fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ReceiptActionButtons(
                                        isSaving = isSaving,
                                        isSharing = isSharing,
                                        onSaveImage = onSaveImage,
                                        onShareReceipt = onShareReceipt,
                                        stackVertically = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (inShell) {
        BackHandler(enabled = true, onBack = requestDismiss)
        body()
    } else {
        Dialog(
            onDismissRequest = requestDismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            val view = LocalView.current
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            DisposableEffect(dialogWindow, view) {
                dialogWindow?.let { win ->
                    win.setWindowAnimations(0)
                    win.setLayout(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT
                    )
                    win.setBackgroundDrawableResource(android.R.color.transparent)
                    win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    win.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                    @Suppress("DEPRECATION")
                    win.addFlags(
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    )
                    @Suppress("DEPRECATION")
                    win.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    win.navigationBarColor = android.graphics.Color.TRANSPARENT
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        win.isStatusBarContrastEnforced = false
                        win.isNavigationBarContrastEnforced = false
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        win.attributes = win.attributes.apply {
                            fitInsetsTypes = 0
                            fitInsetsSides = 0
                            layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        win.attributes = win.attributes.apply {
                            layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                    WindowCompat.setDecorFitsSystemWindows(win, false)
                    WindowCompat.getInsetsController(win, view).apply {
                        isAppearanceLightStatusBars = false
                        isAppearanceLightNavigationBars = false
                    }
                }
                onDispose { }
            }
            body()
        }
    }
}

@Composable
private fun ReceiptActionButtons(
    isSaving: Boolean,
    isSharing: Boolean,
    onSaveImage: () -> Unit,
    onShareReceipt: () -> Unit,
    stackVertically: Boolean
) {
    val busy = isSaving || isSharing
    val buttonContentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    val saveButton: @Composable (Modifier) -> Unit = { mod ->
        OutlinedButton(
            onClick = onSaveImage,
            enabled = !busy,
            shape = CircleShape,
            contentPadding = buttonContentPadding,
            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.38f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.Transparent,
                contentColor = Color.White,
                disabledContentColor = Color.White.copy(alpha = 0.55f)
            ),
            modifier = mod
                .heightIn(min = 48.dp)
                .testTag("analytics_receipt_save_button")
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Save image",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    val shareButton: @Composable (Modifier) -> Unit = { mod ->
        Button(
            onClick = onShareReceipt,
            enabled = !busy,
            shape = CircleShape,
            contentPadding = buttonContentPadding,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = Color(0xFF111827),
                disabledContainerColor = Color.White.copy(alpha = 0.6f),
                disabledContentColor = Color(0xFF111827).copy(alpha = 0.6f)
            ),
            modifier = mod
                .heightIn(min = 48.dp)
                .testTag("analytics_receipt_share_confirm_button")
        ) {
            if (isSharing) {
                CircularProgressIndicator(
                    color = Color(0xFF111827),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Share",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (stackVertically) {
        saveButton(Modifier.fillMaxWidth())
        shareButton(Modifier.fillMaxWidth())
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            saveButton(Modifier.weight(1f))
            shareButton(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ReceiptRow(
    label: String,
    value: String,
    emphasize: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (emphasize) FontWeight.Bold else FontWeight.Normal,
            fontSize = if (emphasize) 12.5.sp else 12.sp,
            color = if (emphasize) Color(0xFF18181B) else Color(0xFF27272A)
        )
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (emphasize) FontWeight.ExtraBold else FontWeight.SemiBold,
            fontSize = if (emphasize) 13.sp else 12.sp,
            color = Color(0xFF18181B)
        )
    }
}

@Composable
private fun ReceiptThermalDashedDivider(color: Color) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .height(2.dp)
    ) {
        drawLine(
            color = color.copy(alpha = 0.78f),
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = 1.2.dp.toPx(),
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        )
    }
}
