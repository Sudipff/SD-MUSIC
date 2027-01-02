package com.sdmusic.app.ui.screens

import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import android.os.Build
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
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
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.GLASS_BLUR_RADIUS
import com.sdmusic.app.ui.theme.GLASS_FROSTED_ALPHA_DARK
import com.sdmusic.app.ui.theme.GLASS_SPECULAR_STRENGTH_DARK
import com.sdmusic.app.ui.theme.GlassContrastIcon
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberGlassTextShadow
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction
import androidx.compose.ui.unit.Dp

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
    onReceiptOverlayChanged: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var rangeMenuExpanded by remember { mutableStateOf(false) }
    var showReceiptDialog by remember { mutableStateOf(false) }
    var isSavingReceipt by remember { mutableStateOf(false) }
    var isSharingReceipt by remember { mutableStateOf(false) }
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

    val headerBlurState = rememberBackdropBlurState()
    val listState = rememberLazyListState()
    val headerScrollFraction = rememberHeaderScrollFraction(listState)

    val useNavRail = LocalUseNavigationRail.current
    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LaunchedEffect(showReceiptDialog, useNavRail) {
        onReceiptOverlayChanged?.invoke(showReceiptDialog && useNavRail)
    }
    DisposableEffect(Unit) {
        onDispose {
            onReceiptOverlayChanged?.invoke(false)
        }
    }

    BoxWithConstraints(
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
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val heroHeight = when {
            responsive.isLandscape && responsive.isShortScreen -> (maxHeight * 0.56f).coerceIn(188.dp, 248.dp)
            responsive.isExpanded -> 340.dp
            else -> 312.dp
        }
        val bottomClearance = navBottomPad + if (useNavRail) 96.dp else 176.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .backdropBlurSource(headerBlurState, backgroundColor = screenBaseColor)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(bottom = bottomClearance)
            ) {
                // 1. Edge-to-edge Top Song Poster extending underneath the top header
                item(key = "hero") {
                    AnalyticsHeroPoster(
                        snapshot = snapshot,
                        tintColor = midTintColor,
                        heroHeight = heroHeight,
                        onHeroHoldPlay = {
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
                                onHoldPlay = { onPlayTrack(ev.toQueueTrack()) },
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

        // Scroll-aware Liquid Glass Top Header above the Top Song poster
        AnalyticsTopHeaderBar(
            snapshot = snapshot,
            headerBlurState = headerBlurState,
            fallbackBackgroundColor = screenBaseColor,
            scrollFraction = headerScrollFraction,
            rangeMenuExpanded = rangeMenuExpanded,
            onToggleRangeMenu = { rangeMenuExpanded = it },
            onBack = onBack,
            onOpenReceipt = { showReceiptDialog = true },
            onSelectRange = { range ->
                rangeMenuExpanded = false
                onSelectRange(range)
            },
            onHeightChanged = {},
            isCompactLandscape = responsive.isLandscape,
            modifier = Modifier.align(Alignment.TopCenter)
        )
        if (showReceiptDialog) {
            ListeningReceiptDialog(
                snapshot = snapshot,
                userName = userName,
                isSaving = isSavingReceipt,
                isSharing = isSharingReceipt,
                inShell = useNavRail,
                onDismiss = { showReceiptDialog = false },
                onSaveImage = {
                    if (isSavingReceipt || isSharingReceipt) return@ListeningReceiptDialog
                    isSavingReceipt = true
                    coroutineScope.launch {
                        try {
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
                        } finally {
                            isSavingReceipt = false
                        }
                    }
                },
                onShareReceipt = {
                    if (isSavingReceipt || isSharingReceipt) return@ListeningReceiptDialog
                    isSharingReceipt = true
                    coroutineScope.launch {
                        try {
                            val shareResult = ReceiptImageExporter.shareReceiptImage(
                                context = context,
                                snapshot = snapshot,
                                userName = userName
                            )
                            if (shareResult.isFailure) {
                                val message = "Couldn't share receipt"
                                if (onShowNotice != null) {
                                    onShowNotice(message, true)
                                } else {
                                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        } finally {
                            isSharingReceipt = false
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun AnalyticsTopHeaderBar(
    snapshot: ListeningAnalyticsSnapshot,
    headerBlurState: BackdropBlurState,
    fallbackBackgroundColor: Color,
    scrollFraction: Float,
    rangeMenuExpanded: Boolean,
    onToggleRangeMenu: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenReceipt: () -> Unit,
    onSelectRange: (AnalyticsTimeRange) -> Unit,
    onHeightChanged: (Int) -> Unit,
    isCompactLandscape: Boolean = false,
    modifier: Modifier = Modifier
) {
    LiquidGlassTopHeaderBar(
        backdropBlurState = headerBlurState,
        fallbackBackgroundColor = fallbackBackgroundColor,
        blurRadius = 18.dp,
        scrollFraction = scrollFraction,
        onHeightChanged = onHeightChanged,
        modifier = modifier.testTag("analytics_top_header")
    ) {
        val headerTextShadow = rememberGlassTextShadow(isDark = true)
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.Center)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .widthIn(max = 720.dp)
                .fillMaxWidth()
        ) {
            val isNarrow = maxWidth < 360.dp
            val headerHPad = if (isNarrow) 10.dp else 14.dp
            val headerGap = if (isNarrow) 6.dp else 10.dp
            val rangeHPad = if (isNarrow) 10.dp else 14.dp
            val controlHeight = if (isCompactLandscape) 38.dp else 48.dp
            val backIconSize = if (isCompactLandscape) 21.dp else 26.dp
            val receiptIconSize = if (isCompactLandscape) 20.dp else 21.dp
            val dropdownIconSize = if (isCompactLandscape) 16.dp else 18.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = headerHPad, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(headerGap)
        ) {
            GlossyGlassSurface(
                shape = CircleShape,
                shadowElevation = 10.dp,
                frostedAlpha = GLASS_FROSTED_ALPHA_DARK,
                specularStrength = GLASS_SPECULAR_STRENGTH_DARK,
                forceDarkGlass = true,
                backdropBlurState = headerBlurState,
                blurRadius = GLASS_BLUR_RADIUS,
                modifier = Modifier.size(controlHeight)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .fillMaxSize()
                        .testTag("analytics_back_button")
                ) {
                    GlassContrastIcon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = "Back",
                        tint = Color.White,
                        isDark = true,
                        modifier = Modifier.size(backIconSize)
                    )
                }
            }

            Text(
                text = "Analytics",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = if (isNarrow) 18.sp else 22.sp,
                    shadow = headerTextShadow
                ),
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            GlossyGlassSurface(
                shape = CircleShape,
                shadowElevation = 10.dp,
                frostedAlpha = GLASS_FROSTED_ALPHA_DARK,
                specularStrength = GLASS_SPECULAR_STRENGTH_DARK,
                forceDarkGlass = true,
                backdropBlurState = headerBlurState,
                blurRadius = GLASS_BLUR_RADIUS,
                modifier = Modifier.size(controlHeight)
            ) {
                IconButton(
                    onClick = onOpenReceipt,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .fillMaxSize()
                        .testTag("analytics_header_receipt_button")
                ) {
                    GlassContrastIcon(
                        imageVector = Icons.Rounded.ReceiptLong,
                        contentDescription = "Listening receipt",
                        tint = Color.White,
                        isDark = true,
                        modifier = Modifier.size(receiptIconSize)
                    )
                }
            }

            Box {
                GlossyGlassSurface(
                    shape = CircleShape,
                    shadowElevation = 10.dp,
                    frostedAlpha = GLASS_FROSTED_ALPHA_DARK,
                    specularStrength = GLASS_SPECULAR_STRENGTH_DARK,
                    forceDarkGlass = true,
                    backdropBlurState = headerBlurState,
                    blurRadius = GLASS_BLUR_RADIUS,
                    modifier = Modifier
                        .height(controlHeight)
                        .widthIn(max = if (isNarrow) 136.dp else 188.dp)
                        .testTag("analytics_range_dropdown")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .clickable { onToggleRangeMenu(true) }
                            .padding(horizontal = rangeHPad),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 2.dp else 4.dp)
                    ) {
                        Text(
                            text = snapshot.range.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = if (isNarrow) 12.sp else 13.sp,
                                shadow = headerTextShadow
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        GlassContrastIcon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Select time range",
                            tint = Color.White,
                            isDark = true,
                            modifier = Modifier.size(dropdownIconSize)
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
    }
}

@Composable
private fun AnalyticsHeroPoster(
    snapshot: ListeningAnalyticsSnapshot,
    tintColor: Color,
    heroHeight: Dp = 312.dp,
    onHeroHoldPlay: () -> Unit
) {
    val top = snapshot.topTrack
    val heroTextShadow = rememberGlassTextShadow(isDark = true)
    val supportsBottomBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var holdProgress by remember(top?.track?.videoId) { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heroHeight)
            .pressAndHoldToPlay(
                enabled = top != null,
                onProgressChanged = { holdProgress = it },
                onHoldTrigger = onHeroHoldPlay
            )
            .testTag("analytics_hero_poster")
    ) {
        // Composite crisp artwork + bottom-only blur into an offscreen buffer that fades smoothly
        // to Transparent at 1.00f so the top stays completely clear (like PlaylistHero) while
        // the bottom blends seamlessly into the Analytics background with zero sharp cut.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.00f to Color.White,
                            0.68f to Color.White,
                            0.84f to Color.White.copy(alpha = 0.56f),
                            0.94f to Color.White.copy(alpha = 0.18f),
                            1.00f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            if (top != null && top.track.thumbnail.isNotBlank()) {
                // Full-bleed crisp artwork: completely sharp across the top and middle
                AsyncImage(
                    model = top.track.thumbnail,
                    contentDescription = top.track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                // Gentle blur veil confined strictly to the lower ~40% (never touches the top)
                if (supportsBottomBlur) {
                    AsyncImage(
                        model = top.track.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.00f to Color.Transparent,
                                        0.60f to Color.Transparent,
                                        0.78f to Color.White.copy(alpha = 0.65f),
                                        0.92f to Color.White,
                                        1.00f to Color.White
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            }
                            .blur(radius = 16.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                    )
                }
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

            // Smooth bottom fade matching ImmersivePlaylistHeroHeader (top stays crystal clear)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.00f to Color.Transparent,
                            0.48f to Color.Transparent,
                            0.68f to tintColor.copy(alpha = 0.42f),
                            0.86f to tintColor.copy(alpha = 0.78f),
                            1.00f to tintColor.copy(alpha = 0.92f)
                        )
                    )
            )
        }

        if (holdProgress > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawRect(color = Color.White.copy(alpha = 0.08f * holdProgress))
                        val barHeight = 3.dp.toPx()
                        drawRect(
                            color = AnalyticsSky,
                            topLeft = Offset(0f, size.height - barHeight),
                            size = Size(size.width * holdProgress, barHeight)
                        )
                    }
            )
        }

        // Bottom overlay: Top song title, artist & listened time
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 22.dp)
        ) {
            Text(
                text = if (top != null) "Top song" else "Listening analytics",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    shadow = heroTextShadow
                ),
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
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            shadow = heroTextShadow
                        ),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = top?.track?.artist ?: "Your plays, streaks & receipt appear here",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            shadow = heroTextShadow
                        ),
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (top != null) {
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Listened time",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                shadow = heroTextShadow
                            ),
                            color = Color.White.copy(alpha = 0.84f)
                        )
                        Text(
                            text = ListeningAnalyticsEngine.formatMinutesLabel(top.listenedMs),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 19.sp,
                                shadow = heroTextShadow
                            ),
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
