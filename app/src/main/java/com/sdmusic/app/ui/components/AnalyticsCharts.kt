package com.sdmusic.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.model.AnalyticsCalendarDay
import com.sdmusic.app.data.model.AnalyticsMusicRatio
import com.sdmusic.app.data.model.ListeningAnalyticsSnapshot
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
                color = Color.White
            )
            Text(
                text = "$totalPlays plays · $activeDays days",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = Color.White.copy(alpha = 0.68f)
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .size(164.dp)
                    .padding(4.dp)
            ) {
                val strokeWidth = 11.dp.toPx()
                val ringGap = 17.dp.toPx()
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .size(168.dp)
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
@Composable
fun ListeningReceiptDialog(
    snapshot: ListeningAnalyticsSnapshot,
    userName: String = "",
    onDismiss: () -> Unit,
    onSaveImage: () -> Unit = {},
    onShareReceipt: () -> Unit = {}
) {
    val displayName = remember(userName) {
        userName.trim().ifBlank { "LISTENER" }.uppercase()
    }
    val tracks = remember(snapshot.topTracks) { snapshot.topTracks.take(10) }
    val itemCount = remember(tracks, snapshot.totalPlays) {
        tracks.sumOf { it.plays }.takeIf { it > 0 } ?: snapshot.totalPlays
    }
    val totalMs = remember(tracks, snapshot.quickFacts.totalListenedMs) {
        tracks.sumOf { it.listenedMs }.takeIf { it > 0L } ?: snapshot.quickFacts.totalListenedMs
    }
    val dateLine = remember { ReceiptImageExporter.formatFullDateUpper() }
    val authCode = remember(snapshot) { ReceiptImageExporter.computeAuthCode(snapshot) }
    val orderNum = remember(snapshot.totalPlays) { ReceiptImageExporter.formatOrderNumber(snapshot.totalPlays) }
    val barcodeWeights = remember(snapshot.periodLabel, snapshot.totalPlays) {
        ReceiptImageExporter.buildBarcodeWeights("${snapshot.periodLabel}_${snapshot.totalPlays}")
    }
    val ink = Color(0xFF18181B)
    val inkSoft = Color(0xFF27272A)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF120608))
                .windowInsetsPadding(WindowInsets.systemBars)
                .testTag("analytics_receipt_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top bar: down chevron + centered title
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp)
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(48.dp)
                            .testTag("analytics_receipt_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Close receipt",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Text(
                        text = "Share your receipt",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                // Scrollable crumpled thermal receipt paper
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .background(Color(0xFFEDEDEF))
                    ) {
                        coil.compose.AsyncImage(
                            model = com.sdmusic.app.R.drawable.img_receipt_paper,
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            item(key = "header") {
                                Text(
                                    text = "SD MUSIC",
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.5).sp,
                                    color = ink,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = snapshot.range.label.uppercase(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    letterSpacing = 0.8.sp,
                                    color = inkSoft
                                )
                                Spacer(Modifier.height(22.dp))
                                Text(
                                    text = "ORDER $orderNum FOR ${displayName.take(22)}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = inkSoft,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = dateLine,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = inkSoft,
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
                                        color = inkSoft
                                    )
                                    Text(
                                        text = "Amt",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = inkSoft
                                    )
                                }
                                ReceiptThermalDashedDivider(inkSoft)
                            }

                            if (tracks.isEmpty()) {
                                item(key = "empty") {
                                    Text(
                                        text = "—   NO PLAYS RECORDED YET",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = inkSoft,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 10.dp)
                                    )
                                }
                            } else {
                                items(tracks.size, key = { idx -> "r_${tracks[idx].track.videoId}_$idx" }) { idx ->
                                    val stat = tracks[idx]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 5.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = stat.plays.toString(),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = inkSoft,
                                            modifier = Modifier.width(34.dp)
                                        )
                                        Text(
                                            text = "${stat.track.title} - ${stat.track.artist}".uppercase(),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp,
                                            color = inkSoft,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 10.dp)
                                        )
                                        Text(
                                            text = ReceiptImageExporter.formatTrackAmt(
                                                stat.listenedMs / stat.plays.coerceAtLeast(1),
                                                stat.track.durationSeconds
                                            ),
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
                                ReceiptRow("TOTAL:", ReceiptImageExporter.formatTotalHMS(totalMs))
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
                                    text = "CARDHOLDER: ${displayName.take(24)}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = inkSoft,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(22.dp))
                                Text(
                                    text = "THANK YOU FOR LISTENING!",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.5.sp,
                                    letterSpacing = 0.6.sp,
                                    color = inkSoft,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(10.dp))
                                // Realistic vertical barcode
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth(0.76f)
                                        .height(48.dp)
                                ) {
                                    val totalUnits = barcodeWeights.sum() + (barcodeWeights.size - 1) * 1.15f
                                    val unitPx = size.width / totalUnits
                                    var x = 0f
                                    barcodeWeights.forEachIndexed { idx, weight ->
                                        val w = weight * unitPx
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
                                Spacer(Modifier.height(8.dp))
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
                }

                // Bottom pinned action buttons: [↓ Save image]  [↗ Share]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onSaveImage,
                        shape = CircleShape,
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.36f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("analytics_receipt_save_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text("Save image", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    Button(
                        onClick = onShareReceipt,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF111827)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("analytics_receipt_share_confirm_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text("Share", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiptRow(label: String, value: String) {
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
            fontSize = 12.sp,
            color = Color(0xFF27272A)
        )
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = Color(0xFF18181B)
        )
    }
}

@Composable
private fun ReceiptThermalDashedDivider(color: Color) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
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
