package com.sdmusic.app.ui.screens

import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.model.AnalyticsAlbumStat
import com.sdmusic.app.data.model.AnalyticsArtistStat
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.ListeningAnalyticsSnapshot
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.ui.components.*
import com.sdmusic.app.ui.theme.GlossyGlassSurface

/**
 * Full Listening Analytics screen closely matching the user's reference screenshot:
 * dominant-tinted Top Song hero, floating glass controls, period paginator, shareable
 * listening receipt, quick facts, interactive heatmap calendar, yearly milestones,
 * recently played, top artists bento grid, top albums, top tracks, concentric music ratio,
 * 24-hour polar fingerprint clock, decades, genres, and daily range bars.
 */
@Composable
fun AnalyticsScreen(
    snapshot: ListeningAnalyticsSnapshot,
    offlineIds: Set<String>,
    onBack: () -> Unit,
    onSelectRange: (AnalyticsTimeRange) -> Unit,
    onStepPeriod: (Int) -> Unit,
    onPlayTrack: (QueueTrack) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onArtistClick: (AnalyticsArtistStat) -> Unit,
    onAlbumClick: (AnalyticsAlbumStat) -> Unit,
    userName: String = "",
    onShowNotice: ((String, Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var rangeMenuExpanded by remember { mutableStateOf(false) }
    var showReceiptDialog by remember { mutableStateOf(false) }
    var artistsExpanded by remember { mutableStateOf(false) }
    var albumsExpanded by remember { mutableStateOf(false) }
    var tracksExpanded by remember { mutableStateOf(false) }

    val heroArtworkUrl = snapshot.topTrack?.track?.thumbnail.orEmpty()
    val rawDominant = rememberPlaylistDominantColor(
        artworkUrls = remember(heroArtworkUrl) {
            if (heroArtworkUrl.isNotBlank()) listOf(heroArtworkUrl) else emptyList()
        },
        fallbackColor = Color(0xFF281214)
    )
    // Blend dominant artwork hue into deep warm maroon/dark base matching the screenshot
    val screenBaseColor = remember(rawDominant) {
        lerp(Color(0xFF14090B), rawDominant, 0.24f)
    }
    val midTintColor = remember(rawDominant) {
        lerp(Color(0xFF211013), rawDominant, 0.36f)
    }

    val shareReceiptText: (String) -> Unit = remember(context) {
        { text ->
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "SD Music Listening Receipt")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            runCatching {
                context.startActivity(Intent.createChooser(sendIntent, "Share listening receipt"))
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to midTintColor,
                    0.40f to screenBaseColor,
                    1.0f to Color(0xFF110709)
                )
            )
            .testTag("analytics_screen")
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(bottom = 176.dp)
        ) {
            // 1. Edge-to-edge Top Song Hero Header
            item(key = "hero") {
                AnalyticsHeroHeader(
                    snapshot = snapshot,
                    tintColor = midTintColor,
                    rangeMenuExpanded = rangeMenuExpanded,
                    onToggleRangeMenu = { rangeMenuExpanded = it },
                    onBack = onBack,
                    onOpenReceipt = { showReceiptDialog = true },
                    onSelectRange = { range ->
                        rangeMenuExpanded = false
                        onSelectRange(range)
                    },
                    onHeroClick = {
                        snapshot.topTrack?.track?.let(onPlayTrack)
                    }
                )
            }

            // 2. Period Paginator + Headline Plays Metric
            item(key = "period_headline") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .padding(top = 6.dp)
                ) {
                    PeriodPaginatorRow(
                        label = snapshot.periodLabel,
                        canGoBackward = snapshot.canGoBackward,
                        canGoForward = snapshot.canGoForward,
                        onPrev = { onStepPeriod(1) },
                        onNext = { onStepPeriod(-1) }
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(26.dp)
                    ) {
                        Column {
                            Text(
                                text = snapshot.totalPlays.toString(),
                                fontSize = 36.sp,
                                lineHeight = 38.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.testTag("analytics_total_plays")
                            )
                            Text(
                                text = "Songs played",
                                fontSize = 12.5.sp,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                        snapshot.totalPlaysDeltaPct?.let { delta ->
                            Column(modifier = Modifier.padding(bottom = 2.dp)) {
                                Text(
                                    text = formatSignedPct(delta),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (delta >= 0) AnalyticsMint else AnalyticsCoral
                                )
                                Text(
                                    text = "vs previous period",
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.56f)
                                )
                            }
                        }
                    }
                }
            }

            // 3. Your Listening Receipt Card
            item(key = "receipt_card") {
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(AnalyticsCardBg)
                        .clickable { showReceiptDialog = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("analytics_receipt_card"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MiniReceiptThumbnail()
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Your listening receipt",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${snapshot.range.label}, printed and ready to share.",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(AnalyticsSky)
                            .clickable { showReceiptDialog = true }
                            .testTag("analytics_receipt_share_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share listening receipt",
                            tint = Color(0xFF0A1926),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // 4. Quick facts 2x3 grid
            item(key = "quick_facts") {
                Spacer(Modifier.height(26.dp))
                QuickFactsGrid(
                    facts = snapshot.quickFacts,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }

            // 5. Listening calendar heatmap
            item(key = "calendar") {
                Spacer(Modifier.height(28.dp))
                ListeningCalendarHeatmap(
                    days = snapshot.calendarDays,
                    monthHeaders = snapshot.calendarMonthHeaders,
                    totalPlays = snapshot.calendarTotalPlays,
                    activeDays = snapshot.calendarActiveDays,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }

            // 6. Milestones in <year>
            item(key = "milestones") {
                Spacer(Modifier.height(28.dp))
                MilestonesSection(
                    yearLabel = snapshot.yearLabel,
                    milestones = snapshot.milestones,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }

            // 7. Your recently played
            item(key = "recently_played") {
                Spacer(Modifier.height(28.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                ) {
                    Text(
                        text = "Your recently played",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(10.dp))
                    if (snapshot.recentlyPlayed.isEmpty()) {
                        EmptyAnalyticsHint("Songs you play will appear right here.")
                    } else {
                        snapshot.recentlyPlayed.forEach { ev ->
                            RecentlyPlayedAnalyticsRow(
                                event = ev,
                                isOffline = ev.videoId in offlineIds,
                                onClick = { onPlayTrack(ev.toQueueTrack()) },
                                onOpenMenu = { onOpenTrackMenu(ev.toQueueTrack()) }
                            )
                        }
                    }
                }
            }

            // 8. Your top artists (hero + 2x2 grid)
            item(key = "top_artists") {
                Spacer(Modifier.height(26.dp))
                Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                    TopArtistsBentoSection(
                        artists = snapshot.topArtists,
                        expanded = artistsExpanded,
                        onToggleMore = { artistsExpanded = !artistsExpanded },
                        onArtistClick = onArtistClick
                    )
                }
            }

            // 9. Your top albums
            item(key = "top_albums") {
                Spacer(Modifier.height(24.dp))
                Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                    TopAlbumsSection(
                        albums = snapshot.topAlbums,
                        expanded = albumsExpanded,
                        onToggleMore = { albumsExpanded = !albumsExpanded },
                        onAlbumClick = onAlbumClick
                    )
                }
            }

            // 10. Your top tracks
            item(key = "top_tracks") {
                Spacer(Modifier.height(24.dp))
                Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                    TopTracksAnalyticsSection(
                        tracks = snapshot.topTracks,
                        expanded = tracksExpanded,
                        onToggleMore = { tracksExpanded = !tracksExpanded },
                        onPlayTrack = onPlayTrack,
                        onOpenMenu = onOpenTrackMenu
                    )
                }
            }

            // 11. Music ratio concentric rings
            item(key = "music_ratio") {
                Spacer(Modifier.height(28.dp))
                MusicRatioRingsCard(
                    ratio = snapshot.musicRatio,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }

            // 12. Listening fingerprint 24-hour polar clock
            item(key = "fingerprint") {
                Spacer(Modifier.height(30.dp))
                ListeningFingerprintChart(
                    hourlyDistribution = snapshot.hourlyDistribution,
                    busiestHour = snapshot.busiestHour,
                    busiestHourPlays = snapshot.busiestHourPlays,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }

            // 13. Music by decade
            item(key = "decades") {
                Spacer(Modifier.height(30.dp))
                HorizontalDistributionSection(
                    title = "Music by decade",
                    items = snapshot.decades,
                    caption = if (snapshot.decades.isNotEmpty()) {
                        "Based on the ${snapshot.decadeCoveragePct}% of plays that carry album or release year information."
                    } else {
                        "Release years appear automatically when played songs include album year metadata."
                    },
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }

            // 14. Top genres
            item(key = "genres") {
                Spacer(Modifier.height(28.dp))
                HorizontalDistributionSection(
                    title = "Top genres",
                    items = snapshot.genres,
                    caption = if (snapshot.genres.isNotEmpty()) {
                        "Based on the ${snapshot.genreCoveragePct}% of plays matched to a music genre. A song with several genres counts for each."
                    } else {
                        "Genres populate automatically as your listening history grows."
                    },
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }

            // 15. Date range daily bars
            item(key = "date_range") {
                Spacer(Modifier.height(28.dp))
                DateRangeBarsSection(
                    bars = snapshot.dailyBars,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }

            // 16. Footer version
            item(key = "footer") {
                Spacer(Modifier.height(34.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "© 2026 SD Music v${BuildConfig.VERSION_NAME}",
                        fontSize = 11.5.sp,
                        color = Color.White.copy(alpha = 0.42f),
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Your listening stats",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.34f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    if (showReceiptDialog) {
        ListeningReceiptDialog(
            snapshot = snapshot,
            userName = userName,
            onDismiss = { showReceiptDialog = false },
            onSaveImage = {
                coroutineScope.launch {
                    val result = ReceiptImageExporter.saveReceiptToGallery(
                        context = context,
                        snapshot = snapshot,
                        userName = userName
                    )
                    val isError = result.isFailure
                    val message = result.getOrElse { "Couldn't save receipt" }
                    if (onShowNotice != null) {
                        onShowNotice(message, isError)
                    } else {
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onShareReceipt = {
                coroutineScope.launch {
                    val fallbackText = ListeningAnalyticsEngine.formatListeningReceiptText(snapshot)
                    val shareResult = runCatching {
                        ReceiptImageExporter.shareReceiptImage(
                            context = context,
                            snapshot = snapshot,
                            userName = userName,
                            fallbackText = fallbackText
                        )
                    }
                    if (shareResult.isFailure) {
                        shareReceiptText(fallbackText)
                    }
                }
            }
        )
    }
}

@Composable
private fun AnalyticsHeroHeader(
    snapshot: ListeningAnalyticsSnapshot,
    tintColor: Color,
    rangeMenuExpanded: Boolean,
    onToggleRangeMenu: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenReceipt: () -> Unit,
    onSelectRange: (AnalyticsTimeRange) -> Unit,
    onHeroClick: () -> Unit
) {
    val top = snapshot.topTrack
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(296.dp)
            .clickable(enabled = top != null, onClick = onHeroClick)
    ) {
        if (top != null && top.track.thumbnail.isNotBlank()) {
            AsyncImage(
                model = top.track.thumbnail,
                contentDescription = top.track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF4A2520), tintColor)
                        )
                    )
            )
        }

        // Smooth edge fade into dominant screen tint
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.Black.copy(alpha = 0.42f),
                        0.20f to Color.Black.copy(alpha = 0.20f),
                        0.45f to Color.Transparent,
                        0.72f to tintColor.copy(alpha = 0.72f),
                        1.00f to tintColor
                    )
                )
        )

        // Floating glass header controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            GlossyGlassSurface(
                shape = CircleShape,
                shadowElevation = 6.dp,
                frostedAlpha = 0.16f,
                modifier = Modifier.size(48.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("analytics_back_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlossyGlassSurface(
                    shape = CircleShape,
                    shadowElevation = 6.dp,
                    frostedAlpha = 0.16f,
                    modifier = Modifier.size(48.dp)
                ) {
                    IconButton(
                        onClick = onOpenReceipt,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("analytics_header_receipt_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ReceiptLong,
                            contentDescription = "Listening receipt",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                Box {
                    GlossyGlassSurface(
                        shape = CircleShape,
                        shadowElevation = 6.dp,
                        frostedAlpha = 0.18f,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("analytics_range_dropdown")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .clickable { onToggleRangeMenu(true) }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = snapshot.range.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Select time range",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = rangeMenuExpanded,
                        onDismissRequest = { onToggleRangeMenu(false) },
                        containerColor = Color(0xFF1F1618)
                    ) {
                        AnalyticsTimeRange.entries.forEach { range ->
                            val selected = range == snapshot.range
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = range.label,
                                        color = if (selected) AnalyticsSky else Color.White,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = { onSelectRange(range) }
                            )
                        }
                    }
                }
            }
        }

        // Bottom overlay: Top song title, artist & listened time
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Text(
                text = if (top != null) "Top song" else "Listening analytics",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = top?.track?.title ?: "Start listening to unlock stats",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = top?.track?.artist ?: "Your plays, streaks & receipt appear here",
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (top != null) {
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Listened time",
                            fontSize = 11.5.sp,
                            color = Color.White.copy(alpha = 0.74f)
                        )
                        Text(
                            text = ListeningAnalyticsEngine.formatMinutesLabel(top.listenedMs),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = AnalyticsSky
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodPaginatorRow(
    label: String,
    canGoBackward: Boolean,
    canGoForward: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onPrev,
            enabled = canGoBackward,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = if (canGoBackward) 0.14f else 0.06f))
                .testTag("analytics_period_prev")
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronLeft,
                contentDescription = "Previous period",
                tint = Color.White.copy(alpha = if (canGoBackward) 0.92f else 0.30f),
                modifier = Modifier.size(22.dp)
            )
        }

        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 10.dp)
                .testTag("analytics_period_label")
        )

        IconButton(
            onClick = onNext,
            enabled = canGoForward,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = if (canGoForward) 0.14f else 0.06f))
                .testTag("analytics_period_next")
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Next period",
                tint = Color.White.copy(alpha = if (canGoForward) 0.92f else 0.30f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
