package com.sdmusic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.ErrorBannerCard
import com.sdmusic.app.ui.components.ShimmerSearchListSkeleton
import com.sdmusic.app.ui.components.ShimmerTrackRow
import com.sdmusic.app.ui.components.activePlaylistHighlight
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.components.rememberSdShimmerBrush
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import com.sdmusic.app.ui.viewmodel.MusicViewModel

@Composable
fun SearchScreen(
    uiState: MusicBrowserUiState,
    prefs: MusicUserPreferences,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    hasActiveTrack: Boolean,
    offlineIds: Set<String> = emptySet(),
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String?) -> Unit,
    onSelectFilter: (String) -> Unit,
    onLoadMore: () -> Unit,
    onItemClick: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit
) {
    val isDark = isSdDarkTheme()
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    val activeFilters = remember(prefs.searchSource) {
        if (prefs.searchSource == MusicSearchSource.YTMUSIC) YTMUSIC_FILTERS else YOUTUBE_FILTERS
    }

    LaunchedEffect(Unit) {
        if (uiState.submittedQuery.isBlank()) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val headerBlurState = rememberBackdropBlurState()
    val bgColor = MaterialTheme.colorScheme.background
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 104.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor),
        contentAlignment = Alignment.TopCenter
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val useNavRail = LocalUseNavigationRail.current
        val hPad = responsive.screenPadding
        val navPad = if (useNavRail) navBottom else navBottom + 74.dp
        val bottomClearance = if (isImeVisible) 16.dp else navPad + if (hasActiveTrack) 92.dp else 20.dp
        val visibleSearchResults = remember(uiState.searchResults, uiState.failedVideoIds, offlineIds) {
            val hiddenFailed = if (offlineIds.isEmpty()) uiState.failedVideoIds else uiState.failedVideoIds - offlineIds
            if (hiddenFailed.isEmpty()) uiState.searchResults
            else uiState.searchResults.filter { it.videoId == null || it.videoId !in hiddenFailed }
        }

        LazyColumn(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .widthIn(max = responsive.contentMaxWidth)
                .fillMaxSize()
                .backdropBlurSource(headerBlurState, bgColor)
                .imePadding()
                .testTag("search_results_list"),
            contentPadding = PaddingValues(top = effectiveHeaderTopPad + 4.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Live suggestions when typing
            if (uiState.showSuggestions && uiState.suggestions.isNotEmpty() && uiState.searchQuery != uiState.submittedQuery) {
                itemsIndexed(uiState.suggestions.take(8), key = { idx, s -> "sug_${idx}_$s" }) { _, suggestion ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                keyboard?.hide()
                                onSubmitSearch(suggestion)
                            }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.NorthWest,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (uiState.searchError != null) {
                item(key = "search_err") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        ErrorBannerCard(
                            error = uiState.searchError,
                            onRetry = { onSubmitSearch(uiState.submittedQuery) }
                        )
                    }
                }
            }

            if (uiState.searchLoading) {
                item(key = "search_loading") {
                    ShimmerSearchListSkeleton(
                        hPad = hPad,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            } else if (visibleSearchResults.isNotEmpty()) {
                if (responsive.trackColumns >= 2) {
                    val colCount = responsive.trackColumns
                    val rows = visibleSearchResults.chunked(colCount)
                    itemsIndexed(
                        items = rows,
                        key = { rIdx, rowItems -> "sr_row_${rIdx}_${MusicViewModel.searchItemKey(rowItems.first())}" }
                    ) { _, rowItems ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            rowItems.forEach { item ->
                                Box(modifier = Modifier.weight(1f)) {
                                    val isParentActive = activeParentId != null &&
                                        ActiveSourceKeys.forSearchItem(item) == activeParentId
                                    SearchResultRow(
                                        item = item,
                                        isCurrent = item.videoId != null && item.videoId == activeVideoId,
                                        isParentActive = isParentActive,
                                        isPlaying = isPlaying,
                                        horizontalPadding = 8.dp,
                                        onClick = {
                                            keyboard?.hide()
                                            onItemClick(item, visibleSearchResults)
                                        },
                                        onOpenMenu = { item.toQueueTrack()?.let(onOpenTrackMenu) }
                                    )
                                }
                            }
                            repeat((colCount - rowItems.size).coerceAtLeast(0)) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = visibleSearchResults,
                        key = { idx, item -> "${MusicViewModel.searchItemKey(item)}_$idx" }
                    ) { _, item ->
                        val isParentActive = activeParentId != null &&
                            ActiveSourceKeys.forSearchItem(item) == activeParentId
                        SearchResultRow(
                            item = item,
                            isCurrent = item.videoId != null && item.videoId == activeVideoId,
                            isParentActive = isParentActive,
                            isPlaying = isPlaying,
                            horizontalPadding = 16.dp,
                            onClick = {
                                keyboard?.hide()
                                onItemClick(item, visibleSearchResults)
                            },
                            onOpenMenu = { item.toQueueTrack()?.let(onOpenTrackMenu) }
                        )
                    }
                }

                if (uiState.searchLoadMoreError != null) {
                    item(key = "search_load_more_err") {
                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            ErrorBannerCard(
                                error = uiState.searchLoadMoreError,
                                onRetry = onLoadMore
                            )
                        }
                    }
                }

                if (uiState.searchHasMore) {
                    item(key = "search_see_more") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (uiState.searchLoadingMore) {
                                val shimmerBrush = rememberSdShimmerBrush()
                                repeat(3) {
                                    ShimmerTrackRow(brush = shimmerBrush, hPad = hPad, artSize = 54.dp)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    keyboard?.hide()
                                    onLoadMore()
                                },
                                enabled = !uiState.searchLoadingMore,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .testTag("search_see_more_button")
                            ) {
                                if (uiState.searchLoadingMore) {
                                    Text("Loading more...", fontWeight = FontWeight.SemiBold)
                                } else {
                                    Text("See More", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            } else if (uiState.submittedQuery.isNotBlank() && uiState.searchError == null) {
                item(key = "search_no_results") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 48.dp)
                            .testTag("search_empty_results"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SearchOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "No matching results",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (uiState.isOffline) {
                                "No offline downloaded songs match this search or filter."
                            } else {
                                "Try a different query or switch the filter above."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (uiState.submittedQuery.isBlank() && uiState.suggestions.isEmpty()) {
                item(key = "search_prompt") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "Find your favorite music",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Search across songs, artists, albums, and playlists.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = bgColor,
            blurRadius = 26.dp,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = responsive.contentMaxWidth)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (responsive.isNarrow) 8.dp else 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("search_screen_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(
                                if (isDark) Color(0xFF1A1E26).copy(alpha = 0.72f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f)
                            )
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (uiState.searchQuery.isEmpty()) {
                                Text(
                                    text = "Search songs, artists, albums...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = uiState.searchQuery,
                                onValueChange = onQueryChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        keyboard?.hide()
                                        onSubmitSearch(uiState.searchQuery)
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .testTag("search_screen_input")
                            )
                        }
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onQueryChange("") }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 10.dp)
                ) {
                    items(activeFilters, key = { it.id.ifEmpty { "all" } }) { filter ->
                        val selected = uiState.searchFilter == filter.id
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(
                                    if (selected) Color(0xFF8FD3FE)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                                )
                                .clickable { onSelectFilter(filter.id) }
                                .padding(horizontal = 15.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color(0xFF0A1622) else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    item: MusicSearchItem,
    isCurrent: Boolean,
    isParentActive: Boolean = false,
    isPlaying: Boolean = false,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onOpenMenu: () -> Unit
) {
    val shape = if (item.type == MusicItemType.ARTIST) ArtworkShape.CIRCLE else ArtworkShape.ROUNDED
    val isHighlighted = isCurrent || isParentActive
    val parentKey = if (isParentActive) ActiveSourceKeys.forSearchItem(item) else null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isParentActive) {
                    Modifier.activePlaylistHighlight(true, RoundedCornerShape(14.dp))
                } else {
                    Modifier.activeTrackHighlight(isCurrent, RoundedCornerShape(14.dp))
                }
            )
            .clickable(onClick = onClick)
            .padding(
                horizontal = horizontalPadding,
                vertical = 8.dp
            )
            .then(
                when {
                    isCurrent && item.videoId != null -> Modifier.testTag("active_track_row_${item.videoId}")
                    isParentActive && parentKey != null -> Modifier.testTag("active_parent_card_$parentKey")
                    else -> Modifier
                }
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArtworkImage(
            url = item.thumbnail,
            contentDescription = item.title,
            modifier = Modifier.size(54.dp),
            shape = shape,
            decodeSizePx = 180
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${item.type.label} · ${item.subtitle}",
                style = MaterialTheme.typography.bodySmall,
                color = if (isHighlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (item.videoId != null) {
            IconButton(onClick = onOpenMenu) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track options",
                    tint = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
