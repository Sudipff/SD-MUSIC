package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.R
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.ui.components.*
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.springTouchScale
import com.sdmusic.app.ui.theme.GlassFilterChip
import com.sdmusic.app.ui.theme.GlassIconButton
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.SdIndigo
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState

private val GROUP_TOP_SHAPE = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
private val GROUP_BOTTOM_SHAPE = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
private val GROUP_SINGLE_SHAPE = RoundedCornerShape(20.dp)
private val SPOTLIGHT_BG_BRUSH = Brush.linearGradient(
    listOf(Color(0xFF090E1E), Color(0xFF1E1B4B), Color(0xFF312E81))
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeDiscoverScreen(
    uiState: MusicBrowserUiState,
    activeVideoId: String?,
    isPlaying: Boolean,
    activeTrackMetadata: MusicTrackMetadataResponse?,
    activeTrackMetadataLoading: Boolean,
    prefs: MusicUserPreferences,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSubmitSearch: (String?) -> Unit,
    onSelectSearchFilter: (String) -> Unit,
    onSelectMood: (String) -> Unit,
    onRefreshPrepend: () -> Unit,
    onRetryDiscovery: () -> Unit,
    onLoadMore: () -> Unit,
    onItemClick: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onPlayAllMixes: () -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetrySpotlightMetadata: () -> Unit = {}
) {
    val hasActiveTrack = activeVideoId != null
    val activeFilters = remember(prefs.searchSource) {
        if (prefs.searchSource == MusicSearchSource.YTMUSIC) YTMUSIC_FILTERS else YOUTUBE_FILTERS
    }
    val activeMetadata = if (hasActiveTrack) activeTrackMetadata else uiState.spotlightMetadata
    val activeMetadataLoading = if (hasActiveTrack) activeTrackMetadataLoading else uiState.spotlightMetadataLoading
    val selectedLangLabels = remember(prefs.selectedLanguages) {
        prefs.selectedLanguages.map { id ->
            MUSIC_LANGUAGE_OPTIONS.firstOrNull { it.id == id }?.label ?: id
        }
    }
    val selectedMoodLabel = remember(uiState.selectedMood) {
        HOME_MOOD_CHIPS.firstOrNull { it.id == uiState.selectedMood }?.label ?: "All"
    }
    val mixPairs = remember(uiState.songMixes) { uiState.songMixes.chunked(2) }
    val recBatchPairs = remember(uiState.recBatches) {
        uiState.recBatches.associate { it.page to it.items.chunked(2) }
    }

    val density = LocalDensity.current
    val isDark = isSdDarkTheme()
    val statusTopPad = WindowInsets.safeDrawing.only(WindowInsetsSides.Top).asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerTopClearance = if (headerHeightPx > 0) {
        with(density) { headerHeightPx.toDp() }
    } else {
        statusTopPad + 76.dp
    }

    val isShowingSearch = uiState.submittedQuery.isNotBlank() || uiState.searchLoading
    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBackdropBlurState = rememberBackdropBlurState()
    val screenBackgroundColor = MaterialTheme.colorScheme.background

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val hPad = responsive.horizontalMargin
        val sectionGap = responsive.sectionSpacing
        val shelfCardSize = responsive.shelfCardSize
        val artistCircleSize = responsive.artistCircleSize
        val artistColWidth = responsive.artistColumnWidth
        val searchBottomPad = navBottomPad + if (hasActiveTrack) 96.dp else 20.dp
        val feedBottomPad = navBottomPad + if (hasActiveTrack) 96.dp else 24.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .backdropBlurSource(
                    state = headerBackdropBlurState,
                    backgroundColor = screenBackgroundColor
                )
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter
        ) {
        AnimatedContent(
            targetState = isShowingSearch,
            transitionSpec = { SdMotion.contentCrossfade() },
            label = "home_search_vs_discover"
        ) { showSearch ->
        if (showSearch) {
            val searchListState = rememberLazyListState()
            // Virtualized Search Results View
            LazyColumn(
                state = searchListState,
                modifier = Modifier
                    .widthIn(max = responsive.contentMaxWidth)
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(
                    start = hPad,
                    end = hPad,
                    top = headerTopClearance + 6.dp,
                    bottom = searchBottomPad
                )
            ) {
                item(key = "search_filters_bar", contentType = "filter_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(
                                items = activeFilters,
                                key = { it.id.ifEmpty { "all" } },
                                contentType = { "filter_chip" }
                            ) { filter ->
                                val selected = uiState.searchFilter == filter.id
                                GlassFilterChip(
                                    selected = selected,
                                    onClick = { onSelectSearchFilter(filter.id) },
                                    modifier = Modifier
                                        .heightIn(min = 38.dp)
                                        .springTouchScale(pressedScale = 0.94f)
                                        .testTag("search_filter_chip_${filter.id.ifEmpty { "all" }}")
                                ) {
                                    Text(
                                        text = filter.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                        TextButton(onClick = onCloseSearch) {
                            Text("Discover", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (uiState.searchError != null) {
                    item(key = "search_error", contentType = "error_banner") {
                        Box(modifier = Modifier.padding(bottom = 12.dp)) {
                            ErrorBannerCard(
                                error = uiState.searchError,
                                onRetry = if (uiState.searchError.isRetryable) {
                                    { onSubmitSearch(uiState.submittedQuery) }
                                } else null
                            )
                        }
                    }
                }

                if (uiState.searchLoading) {
                    item(key = "search_loading", contentType = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (uiState.searchResults.isEmpty() && uiState.searchError == null) {
                    item(key = "search_empty", contentType = "empty_state") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "No results for \"${uiState.submittedQuery}\"",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Try another keyword, clear the filter, or switch between YouTube Music and YouTube in Settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = uiState.searchResults,
                        key = { idx, item -> "sr_${item.videoId ?: item.browseId ?: item.playlistId ?: item.title}_$idx" },
                        contentType = { _, _ -> "search_row" }
                    ) { idx, item ->
                        val isPlayable = (item.type == MusicItemType.SONG || item.type == MusicItemType.VIDEO) && item.videoId != null
                        val isCurrent = isPlayable && activeVideoId == item.videoId
                        val metaParts = remember(item) {
                            listOfNotNull(
                                item.type.label,
                                item.artists.displayNames(item.subtitle).takeIf { it.isNotBlank() },
                                item.album?.name,
                                item.year,
                                item.trackCount,
                                item.views,
                                item.duration
                            ).distinct().joinToString(" · ")
                        }

                        GroupedListRowContainer(
                            isFirst = idx == 0,
                            isLast = idx == uiState.searchResults.lastIndex
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                        else Color.Transparent
                                    )
                                    .clickable { onItemClick(item, uiState.searchResults) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ArtworkImage(
                                    url = item.thumbnail,
                                    contentDescription = item.title,
                                    shape = if (item.type == MusicItemType.ARTIST) ArtworkShape.CIRCLE else ArtworkShape.ROUNDED,
                                    decodeSizePx = 160,
                                    modifier = Modifier.size(48.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = metaParts,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isPlayable) {
                                    TrackOverflowMenuButton(
                                        item = item,
                                        onPlayNow = { onItemClick(item, uiState.searchResults) },
                                        onPlayNext = { onPlayNext(item) },
                                        onAddToQueue = { onAddToQueue(item) },
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Home Discovery Feed with Pull-to-Refresh Prepend (fully virtualized)
            val pullRefreshState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = uiState.isPullRefreshing,
                onRefresh = onRefreshPrepend,
                state = pullRefreshState,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullRefreshState,
                        isRefreshing = uiState.isPullRefreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = headerTopClearance)
                    )
                },
                modifier = Modifier
                    .widthIn(max = responsive.contentMaxWidth)
                    .fillMaxSize()
            ) {
                val discoverListState = rememberLazyListState()
                LazyColumn(
                    state = discoverListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = hPad,
                        end = hPad,
                        top = headerTopClearance + 6.dp,
                        bottom = feedBottomPad
                    )
                ) {
                    // Mood & Activity Chips
                    item(key = "home_mood_chips", contentType = "mood_chips") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(bottom = sectionGap)
                        ) {
                            items(
                                items = HOME_MOOD_CHIPS,
                                key = { it.id },
                                contentType = { "mood_chip" }
                            ) { chip ->
                                val active = uiState.selectedMood == chip.id
                                GlassFilterChip(
                                    selected = active,
                                    onClick = { onSelectMood(chip.id) },
                                    modifier = Modifier
                                        .heightIn(min = 38.dp)
                                        .springTouchScale(pressedScale = 0.94f)
                                        .testTag("home_mood_chip_${chip.id}")
                                ) {
                                    Text(
                                        text = chip.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.recError != null && uiState.songMixes.isEmpty()) {
                        item(key = "home_rec_error", contentType = "error_banner") {
                            Box(modifier = Modifier.padding(bottom = 20.dp)) {
                                ErrorBannerCard(
                                    error = uiState.recError,
                                    onRetry = onRetryDiscovery
                                )
                            }
                        }
                    }

                    if (uiState.recLoadingInitial) {
                        item(key = "home_rec_loading", contentType = "loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 64.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator()
                                    Text(
                                        text = "Curating SD MUSIC discovery feed...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        // 1. Spotlight / Now Playing Track Metadata Card
                        if (activeMetadata != null || activeMetadataLoading) {
                            item(key = "home_track_meta", contentType = "metadata_card") {
                                Column(
                                    modifier = Modifier.padding(bottom = sectionGap),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (hasActiveTrack) "Now Playing · Track & Artist" else "Spotlight & Track Artist",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Black,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (hasActiveTrack) {
                                            TextButton(
                                                onClick = onOpenNowPlaying,
                                                modifier = Modifier.heightIn(min = 40.dp)
                                            ) {
                                                Text("Open player", fontWeight = FontWeight.Bold, maxLines = 1)
                                            }
                                        }
                                    }
                                    TrackMetadataCard(
                                        metadata = activeMetadata,
                                        loading = activeMetadataLoading,
                                        contextLabel = if (hasActiveTrack) "Now Playing" else "Spotlight Track",
                                        activeVideoId = activeVideoId,
                                        isPlaying = isPlaying,
                                        streamQualityLabel = null,
                                        onPlayTrack = onItemClick,
                                        onQueueTrack = onAddToQueue,
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum
                                    )
                                }
                            }
                        } else if (
                            !hasActiveTrack &&
                            uiState.discoverSpotlight != null &&
                            uiState.spotlightMetadataError != null
                        ) {
                            item(key = "home_spotlight_meta_error", contentType = "error_banner") {
                                Box(modifier = Modifier.padding(bottom = 16.dp)) {
                                    ErrorBannerCard(
                                        error = uiState.spotlightMetadataError,
                                        onRetry = onRetrySpotlightMetadata
                                    )
                                }
                            }
                        }

                        // 2. Song Mixes List (Virtualized header + rows)
                        if (uiState.songMixes.isNotEmpty()) {
                            item(key = "home_mixes_header", contentType = "section_header") {
                                    Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    ) {
                                        Text(
                                            text = if (uiState.selectedMood == "all") "Song mixes" else "$selectedMoodLabel mixes",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Black,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (selectedLangLabels.isNotEmpty()) {
                                            Text(
                                                text = "Prioritized: ${selectedLangLabels.joinToString(", ")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        IconButton(
                                            onClick = onRefreshPrepend,
                                            enabled = !uiState.isPullRefreshing,
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = "Fetch new tracks")
                                        }
                                        Button(
                                            onClick = onPlayAllMixes,
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                            modifier = Modifier.heightIn(min = 44.dp)
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "Play all",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            if (responsive.trackColumns == 2) {
                                itemsIndexed(
                                    items = mixPairs,
                                    key = { rowIdx, pair -> "mix_pair_${pair.firstOrNull()?.videoId ?: rowIdx}_$rowIdx" },
                                    contentType = { _, _ -> "track_row_pair" }
                                ) { rowIdx, pair ->
                                    val isLastRow = rowIdx == mixPairs.lastIndex
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = if (isLastRow) sectionGap else 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(responsive.itemSpacing)
                                    ) {
                                        pair.forEach { item ->
                                            val isCurrent = activeVideoId == item.videoId
                                            Box(modifier = Modifier.weight(1f)) {
                                                GroupedListRowContainer(isFirst = true, isLast = true) {
                                                    TrackListRow(
                                                        item = item,
                                                        isCurrent = isCurrent,
                                                        isPlaying = isCurrent && isPlaying,
                                                        onClick = { onItemClick(item, uiState.songMixes) },
                                                        onPlayNext = { onPlayNext(item) },
                                                        onAddToQueue = { onAddToQueue(item) },
                                                        onOpenArtist = onOpenArtist,
                                                        onOpenAlbum = onOpenAlbum
                                                    )
                                                }
                                            }
                                        }
                                        if (pair.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = uiState.songMixes,
                                    key = { idx, item -> "mix_${item.videoId ?: item.title}_$idx" },
                                    contentType = { _, _ -> "track_row" }
                                ) { idx, item ->
                                    val isLast = idx == uiState.songMixes.lastIndex
                                    val isCurrent = activeVideoId == item.videoId
                                    Box(
                                        modifier = if (isLast) Modifier.padding(bottom = sectionGap) else Modifier
                                    ) {
                                        GroupedListRowContainer(
                                            isFirst = idx == 0,
                                            isLast = isLast
                                        ) {
                                            TrackListRow(
                                                item = item,
                                                isCurrent = isCurrent,
                                                isPlaying = isCurrent && isPlaying,
                                                onClick = { onItemClick(item, uiState.songMixes) },
                                                onPlayNext = { onPlayNext(item) },
                                                onAddToQueue = { onAddToQueue(item) },
                                                onOpenArtist = onOpenArtist,
                                                onOpenAlbum = onOpenAlbum
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Artists to Explore Strip
                        if (uiState.featuredArtists.isNotEmpty()) {
                            item(key = "home_featured_artists", contentType = "artist_strip") {
                                Column(
                                    modifier = Modifier.padding(bottom = sectionGap),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Artists to explore",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Black
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(responsive.itemSpacing)) {
                                        items(
                                            items = uiState.featuredArtists,
                                            key = { it.browseId ?: it.title },
                                            contentType = { "artist_circle" }
                                        ) { artist ->
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .width(artistColWidth)
                                                    .clickable(enabled = !artist.browseId.isNullOrBlank()) {
                                                        artist.browseId?.let { onOpenArtist(it, artist.title) }
                                                    }
                                            ) {
                                                ArtworkImage(
                                                    url = artist.thumbnail,
                                                    contentDescription = artist.title,
                                                    shape = ArtworkShape.CIRCLE,
                                                    decodeSizePx = 224,
                                                    modifier = Modifier.size(artistCircleSize)
                                                )
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    text = artist.title,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    textAlign = TextAlign.Center
                                                )
                                                Text(
                                                    text = artist.views ?: "Artist",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Home Category Shelves (loaded progressively one-by-one)
                        items(
                            items = uiState.homeSections,
                            key = { it.id.id },
                            contentType = { "home_shelf" }
                        ) { shelf ->
                            Column(
                                modifier = Modifier.padding(bottom = sectionGap),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = shelf.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Black
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(responsive.itemSpacing)) {
                                    items(
                                        items = shelf.items,
                                        key = { it.videoId ?: it.browseId ?: it.playlistId ?: it.title },
                                        contentType = { "shelf_card" }
                                    ) { item ->
                                        Column(
                                            modifier = Modifier
                                                .width(shelfCardSize)
                                                .clickable { onItemClick(item, shelf.items) }
                                        ) {
                                            ArtworkImage(
                                                url = item.thumbnail,
                                                contentDescription = item.title,
                                                shape = ArtworkShape.LARGE,
                                                decodeSizePx = 320,
                                                modifier = Modifier.size(shelfCardSize)
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val shelfSubtitle = remember(item.artists, item.subtitle, item.type) {
                                                item.artists.displayNames(item.subtitle.ifEmpty { item.type.label })
                                            }
                                            Text(
                                                text = shelfSubtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Paginated "See More" Recommendation Batches (Virtualized header + responsive rows)
                        uiState.recBatches.forEach { batch ->
                            item(key = "batch_hdr_${batch.page}", contentType = "section_header") {
                                Text(
                                    text = batch.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                            }
                            if (responsive.trackColumns == 2) {
                                val batchPairs = recBatchPairs[batch.page].orEmpty()
                                itemsIndexed(
                                    items = batchPairs,
                                    key = { rowIdx, pair -> "rec_pair_${batch.page}_${pair.firstOrNull()?.videoId ?: rowIdx}_$rowIdx" },
                                    contentType = { _, _ -> "track_row_pair" }
                                ) { rowIdx, pair ->
                                    val isLastRow = rowIdx == batchPairs.lastIndex
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = if (isLastRow) sectionGap else 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(responsive.itemSpacing)
                                    ) {
                                        pair.forEach { item ->
                                            val isCurrent = activeVideoId == item.videoId
                                            Box(modifier = Modifier.weight(1f)) {
                                                GroupedListRowContainer(isFirst = true, isLast = true) {
                                                    TrackListRow(
                                                        item = item,
                                                        isCurrent = isCurrent,
                                                        isPlaying = isCurrent && isPlaying,
                                                        onClick = { onItemClick(item, batch.items) },
                                                        onPlayNext = { onPlayNext(item) },
                                                        onAddToQueue = { onAddToQueue(item) },
                                                        onOpenArtist = onOpenArtist,
                                                        onOpenAlbum = onOpenAlbum
                                                    )
                                                }
                                            }
                                        }
                                        if (pair.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = batch.items,
                                    key = { idx, item -> "rec_${batch.page}_${item.videoId ?: item.title}_$idx" },
                                    contentType = { _, _ -> "track_row" }
                                ) { idx, item ->
                                    val isLast = idx == batch.items.lastIndex
                                    val isCurrent = activeVideoId == item.videoId
                                    Box(
                                        modifier = if (isLast) Modifier.padding(bottom = sectionGap) else Modifier
                                    ) {
                                        GroupedListRowContainer(
                                            isFirst = idx == 0,
                                            isLast = isLast
                                        ) {
                                            TrackListRow(
                                                item = item,
                                                isCurrent = isCurrent,
                                                isPlaying = isCurrent && isPlaying,
                                                onClick = { onItemClick(item, batch.items) },
                                                onPlayNext = { onPlayNext(item) },
                                                onAddToQueue = { onAddToQueue(item) },
                                                onOpenArtist = onOpenArtist,
                                                onOpenAlbum = onOpenAlbum
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Progressive top-to-bottom section loading indicator
                        uiState.loadingNextSectionLabel?.let { loadingLabel ->
                            item(key = "home_section_progress", contentType = "section_progress") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp)
                                        .testTag("home_progressive_section_loader"),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = loadingLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (uiState.recLoadMoreError != null && !uiState.recLoadingMore) {
                            item(key = "home_load_more_error", contentType = "error_banner") {
                                Box(modifier = Modifier.padding(bottom = 10.dp)) {
                                    ErrorBannerCard(
                                        error = uiState.recLoadMoreError,
                                        onRetry = onLoadMore
                                    )
                                }
                            }
                        }

                        // See More Button
                        if (uiState.recHasMore && uiState.loadingNextSectionLabel == null) {
                            item(key = "home_see_more", contentType = "see_more_btn") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    OutlinedButton(
                                        onClick = onLoadMore,
                                        enabled = !uiState.recLoadingMore,
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                                    ) {
                                        if (uiState.recLoadingMore) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Loading more mixes...")
                                        } else {
                                            Text("See More Mixes", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        // Featured Spotlight & Artist Information (placed at the very bottom; side-by-side on wide tablets)
                        val bottomSpotlight = uiState.discoverSpotlight
                        val hasBottomArtistInfo = activeMetadata?.artist != null
                        if (responsive.isExpanded && bottomSpotlight != null && hasBottomArtistInfo) {
                            item(key = "home_bottom_spotlight_and_artist", contentType = "bottom_spotlight_pair") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp, bottom = sectionGap),
                                    horizontalArrangement = Arrangement.spacedBy(responsive.itemSpacing),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        FeaturedSpotlightCard(
                                            spotlight = bottomSpotlight,
                                            isCurrent = activeVideoId == bottomSpotlight.track.videoId,
                                            isPlaying = isPlaying,
                                            onPlay = { onItemClick(bottomSpotlight.track, uiState.songMixes) },
                                            onPlayNext = { onPlayNext(bottomSpotlight.track) },
                                            onOpenArtist = onOpenArtist,
                                            onOpenAlbum = onOpenAlbum
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Artist Information",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Black
                                        )
                                        ArtistMetadataCard(
                                            metadata = activeMetadata,
                                            loading = activeMetadataLoading,
                                            activeVideoId = activeVideoId,
                                            onPlayTrack = onItemClick,
                                            onOpenArtist = onOpenArtist,
                                            onOpenAlbum = onOpenAlbum
                                        )
                                    }
                                }
                            }
                        } else {
                            bottomSpotlight?.let { spotlight ->
                                item(key = "home_spotlight", contentType = "spotlight_card") {
                                    Box(modifier = Modifier.padding(top = 8.dp, bottom = sectionGap)) {
                                        FeaturedSpotlightCard(
                                            spotlight = spotlight,
                                            isCurrent = activeVideoId == spotlight.track.videoId,
                                            isPlaying = isPlaying,
                                            onPlay = { onItemClick(spotlight.track, uiState.songMixes) },
                                            onPlayNext = { onPlayNext(spotlight.track) },
                                            onOpenArtist = onOpenArtist,
                                            onOpenAlbum = onOpenAlbum
                                        )
                                    }
                                }
                            }

                            if (hasBottomArtistInfo) {
                                item(key = "home_artist_meta", contentType = "metadata_card") {
                                    Column(
                                        modifier = Modifier.padding(bottom = sectionGap),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Artist Information",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Black
                                        )
                                        ArtistMetadataCard(
                                            metadata = activeMetadata,
                                            loading = activeMetadataLoading,
                                            activeVideoId = activeVideoId,
                                            onPlayTrack = onItemClick,
                                            onOpenArtist = onOpenArtist,
                                            onOpenAlbum = onOpenAlbum
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        }

        // Edge-to-Edge Sticky Glassmorphism / Glossy Top Header Bar (zero top, left, right margins)
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { headerHeightPx = it.height },
            contentAlignment = Alignment.TopCenter
        ) {
            GlossyGlassSurface(
                shape = RoundedCornerShape(
                    topStart = 0.dp,
                    topEnd = 0.dp,
                    bottomStart = 20.dp,
                    bottomEnd = 20.dp
                ),
                shadowElevation = 14.dp,
                frostedAlpha = if (isDark) 0.42f else 0.48f,
                specularStrength = 1.45f,
                backdropBlurState = headerBackdropBlurState,
                blurRadius = 36.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("app_glass_header_bar")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = responsive.contentMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                    AnimatedContent(
                        targetState = uiState.isHeaderSearchOpen,
                        transitionSpec = { SdMotion.contentCrossfade() },
                        label = "header_search_toggle"
                    ) { isSearchOpen ->
                        if (!isSearchOpen) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.sd_music_logo),
                                    contentDescription = "SD MUSIC Logo",
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            width = 1.dp,
                                            color = Color.White.copy(alpha = if (isDark) 0.32f else 0.85f),
                                            shape = RoundedCornerShape(12.dp)
                                        ),
                                    contentScale = ContentScale.Crop
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "SD MUSIC",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.6.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = prefs.searchSource.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                GlassIconButton(
                                    onClick = onOpenSearch,
                                    modifier = Modifier
                                        .springTouchScale(pressedScale = 0.92f)
                                        .testTag("header_search_button")
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = "Search music")
                                }
                                GlassIconButton(
                                    onClick = onOpenSettings,
                                    modifier = Modifier
                                        .springTouchScale(pressedScale = 0.92f)
                                        .testTag("header_settings_button")
                                ) {
                                    Icon(Icons.Rounded.Settings, contentDescription = "Music settings")
                                }
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = uiState.searchQuery,
                                        onValueChange = onSearchQueryChange,
                                        placeholder = {
                                            Text(
                                                text = if (prefs.searchSource == MusicSearchSource.YTMUSIC) {
                                                    "Search songs, artists, albums..."
                                                } else {
                                                    "Search YouTube videos, channels..."
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        singleLine = true,
                                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                                        trailingIcon = {
                                            IconButton(onClick = onCloseSearch) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Close search")
                                            }
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = if (isDark) {
                                                Color.White.copy(alpha = 0.08f)
                                            } else {
                                                Color.White.copy(alpha = 0.65f)
                                            },
                                            unfocusedContainerColor = if (isDark) {
                                                Color.White.copy(alpha = 0.05f)
                                            } else {
                                                Color.White.copy(alpha = 0.45f)
                                            },
                                            unfocusedBorderColor = if (isDark) {
                                                Color.White.copy(alpha = 0.20f)
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                            }
                                        ),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(null) }),
                                        modifier = Modifier.weight(1f)
                                    )
                                    GlassIconButton(
                                        onClick = onOpenSettings,
                                        modifier = Modifier
                                            .springTouchScale(pressedScale = 0.92f)
                                            .testTag("header_search_settings_button")
                                    ) {
                                        Icon(Icons.Rounded.Settings, contentDescription = "Music settings")
                                    }
                                }

                                // Autocomplete Suggestions Dropdown
                                AnimatedVisibility(
                                    visible = uiState.showSuggestions && uiState.suggestions.isNotEmpty(),
                                    enter = SdMotion.expandVerticalSpring(),
                                    exit = SdMotion.shrinkVerticalSpring()
                                ) {
                                    Column {
                                        Spacer(Modifier.height(6.dp))
                                        GlossyGlassSurface(
                                            shape = RoundedCornerShape(18.dp),
                                            shadowElevation = 8.dp,
                                            frostedAlpha = if (isDark) 0.56f else 0.62f,
                                            specularStrength = 1.25f,
                                            backdropBlurState = headerBackdropBlurState,
                                            blurRadius = 32.dp,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .heightIn(max = 260.dp)
                                                    .verticalScroll(rememberScrollState())
                                            ) {
                                                uiState.suggestions.take(6).forEachIndexed { idx, suggestion ->
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 48.dp)
                                                            .clickable { onSubmitSearch(suggestion) }
                                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Search,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Text(
                                                            text = suggestion,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    if (idx < minOf(5, uiState.suggestions.lastIndex)) {
                                                        HorizontalDivider(
                                                            color = if (isDark) {
                                                                Color.White.copy(alpha = 0.10f)
                                                            } else {
                                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun GroupedListRowContainer(
    isFirst: Boolean,
    isLast: Boolean,
    content: @Composable () -> Unit
) {
    val shape = when {
        isFirst && isLast -> GROUP_SINGLE_SHAPE
        isFirst -> GROUP_TOP_SHAPE
        isLast -> GROUP_BOTTOM_SHAPE
        else -> RectangleShape
    }
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    val dividerColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .drawBehind {
                val strokePx = 1.dp.toPx()
                val w = size.width
                val h = size.height
                drawLine(borderColor, Offset(0f, 0f), Offset(0f, h), strokeWidth = strokePx)
                drawLine(borderColor, Offset(w, 0f), Offset(w, h), strokeWidth = strokePx)
                if (isFirst) {
                    drawLine(borderColor, Offset(0f, 0f), Offset(w, 0f), strokeWidth = strokePx)
                }
                if (isLast) {
                    drawLine(borderColor, Offset(0f, h), Offset(w, h), strokeWidth = strokePx)
                }
            }
    ) {
        content()
        if (!isLast) {
            HorizontalDivider(color = dividerColor)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeaturedSpotlightCard(
    spotlight: MusicDiscoverSpotlight,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Featured Spotlight",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black
            )
            if (spotlight.moodLabel != "All") {
                Text(
                    text = spotlight.moodLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(SPOTLIGHT_BG_BRUSH)
        ) {
            val isCompact = maxWidth < 340.dp
            val spotlightArtSize = if (isCompact) 72.dp else 86.dp
            val cardPadding = if (isCompact) 12.dp else 14.dp

            if (spotlight.track.thumbnail.isNotBlank()) {
                ArtworkImage(
                    url = spotlight.track.thumbnail,
                    contentDescription = null,
                    decodeSizePx = 128,
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(0.18f)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(cardPadding),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = spotlight.eyebrow.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFA5B4FC),
                        letterSpacing = 1.1.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    spotlight.track.duration?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCBD5E1),
                            maxLines = 1
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(
                        url = spotlight.track.thumbnail,
                        contentDescription = spotlight.headline,
                        shape = ArtworkShape.LARGE,
                        decodeSizePx = 384,
                        modifier = Modifier
                            .size(spotlightArtSize)
                            .clickable(onClick = onPlay)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = spotlight.headline,
                            style = if (isCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val firstArtist = spotlight.track.artists.firstOrNull()
                        val spotlightArtistText = remember(spotlight.track.artists, spotlight.track.subtitle) {
                            spotlight.track.artists.displayNames(spotlight.track.subtitle.ifEmpty { "Featured mix" })
                        }
                        Text(
                            text = spotlightArtistText,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFC7D2FE),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(enabled = !firstArtist?.browseId.isNullOrBlank()) {
                                firstArtist?.browseId?.let { onOpenArtist(it, firstArtist.name) }
                            }
                        )
                        spotlight.track.album?.let { alb ->
                            Text(
                                text = alb.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable(enabled = !alb.browseId.isNullOrBlank()) {
                                    alb.browseId?.let { onOpenAlbum(it, alb.name) }
                                }
                            )
                        }
                    }
                }

                Text(
                    text = spotlight.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPlay,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF0F172A)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Icon(
                            imageVector = if (isCurrent && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isCurrent && isPlaying) "Pause" else "Play Spotlight",
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = onPlayNext,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play next", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun TrackListRow(
    item: MusicSearchItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit
) {
    val streamMeta = remember(item) {
        val artistText = item.artists.displayNames(item.subtitle.ifEmpty { "Music" })
        listOfNotNull(
            artistText,
            item.album?.name,
            item.views ?: item.duration
        ).distinct().joinToString(" · ")
    }

    val rowBg = if (isCurrent) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        Color.Transparent
    }
    val titleColor = if (isCurrent) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(modifier = Modifier.size(48.dp)) {
            ArtworkImage(
                url = item.thumbnail,
                contentDescription = item.title,
                decodeSizePx = 160,
                modifier = Modifier.fillMaxSize()
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SdIndigo.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = streamMeta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TrackOverflowMenuButton(
            item = item,
            onPlayNow = onClick,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onOpenArtist = onOpenArtist,
            onOpenAlbum = onOpenAlbum
        )
    }
}
