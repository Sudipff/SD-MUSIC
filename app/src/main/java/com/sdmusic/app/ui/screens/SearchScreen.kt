package com.sdmusic.app.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import java.util.Locale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.sdmusic.app.ui.motion.LocalSdDialogRequestDismiss
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.ErrorBannerCard
import com.sdmusic.app.ui.components.RouteSkeletonLoader
import com.sdmusic.app.ui.components.RouteSkeletonSpec
import com.sdmusic.app.ui.components.ShimmerTrackRow
import com.sdmusic.app.ui.components.SkeletonRouteKey
import com.sdmusic.app.ui.components.activePlaylistHighlight
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.components.rememberSdShimmerBrush
import androidx.compose.foundation.lazy.rememberLazyListState
import com.sdmusic.app.ui.theme.GLASS_BLUR_RADIUS
import com.sdmusic.app.ui.theme.GlassContrastIcon
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.glassFrostedAlpha
import com.sdmusic.app.ui.theme.glassPrimaryTextColor
import com.sdmusic.app.ui.theme.glassSecondaryTextColor
import com.sdmusic.app.ui.theme.glassSpecularStrength
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberGlassTextShadow
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import com.sdmusic.app.ui.viewmodel.MusicViewModel

private val SEARCH_SKY_PILL = Color(0xFF8FD3FE)
private val SEARCH_SKY_TEXT = Color(0xFF0A1622)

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
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onRemoveSearchHistoryItem: (String) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    isAutocompleteOnly: Boolean = false,
    isResultsPage: Boolean = false,
    offlineSizesById: Map<String, Long> = emptyMap(),
    knownStreamSizesById: Map<String, Long> = emptyMap()
) {
    val isDark = isSdDarkTheme()
    var isSearchFocused by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var pendingRemoveQuery by remember { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val voiceSearchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                keyboard?.hide()
                onSubmitSearch(spoken)
            }
        }
    }

    val activeFilters = remember(prefs.searchSource) {
        if (prefs.searchSource == MusicSearchSource.YTMUSIC) YTMUSIC_FILTERS else YOUTUBE_FILTERS
    }

    LaunchedEffect(isResultsPage) {
        if (!isResultsPage && uiState.submittedQuery.isBlank()) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val headerBlurState = rememberBackdropBlurState()
    val listState = rememberLazyListState()
    val headerScrollFraction = rememberHeaderScrollFraction(listState)
    val bgColor = MaterialTheme.colorScheme.background
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val showAutoCompleteSuggestions = uiState.showSuggestions &&
        uiState.suggestions.isNotEmpty() &&
        (isAutocompleteOnly || uiState.searchQuery != uiState.submittedQuery)
    val showResultsFilterBar = !isAutocompleteOnly && !showAutoCompleteSuggestions
    val minHeaderPad = if (showResultsFilterBar) statusTopPad + 104.dp else statusTopPad + 64.dp
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, minHeaderPad)
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
    val itemFadeInSpec: FiniteAnimationSpec<Float> = remember(reducedMotion) {
        if (reducedMotion) tween(100) else tween(220, easing = SdMotion.EmphasizedDecelerate)
    }
    val itemFadeOutSpec: FiniteAnimationSpec<Float> = remember(reducedMotion) {
        if (reducedMotion) tween(90) else tween(160, easing = SdMotion.EmphasizedAccelerate)
    }
    val itemPlacementSpec: FiniteAnimationSpec<IntOffset> = remember(reducedMotion) {
        if (reducedMotion) tween(100) else SdMotion.intOffsetSpring()
    }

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
            state = listState,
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
            val showRecentSearches = prefs.searchHistory.isNotEmpty() &&
                uiState.searchQuery.isBlank() &&
                (isSearchFocused || uiState.submittedQuery.isBlank()) &&
                !uiState.searchLoading
            if (showRecentSearches) {
                item(key = "search_history_header") {
                    Row(
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = itemFadeInSpec,
                                placementSpec = itemPlacementSpec,
                                fadeOutSpec = itemFadeOutSpec
                            )
                            .fillMaxWidth()
                            .padding(start = hPad, end = (hPad - 4.dp).coerceAtLeast(0.dp), top = 4.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Recent Searches",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showClearHistoryDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("search_clear_history_button")
                        ) {
                            Text(
                                text = "Clear History",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                itemsIndexed(
                    items = prefs.searchHistory,
                    key = { idx, q -> "recent_q_${idx}_$q" }
                ) { idx, pastQuery ->
                    Row(
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = itemFadeInSpec,
                                placementSpec = itemPlacementSpec,
                                fadeOutSpec = itemFadeOutSpec
                            )
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                keyboard?.hide()
                                focusManager.clearFocus(force = true)
                                onSubmitSearch(pastQuery)
                            }
                            .padding(start = hPad, end = (hPad - 10.dp).coerceAtLeast(4.dp))
                            .testTag("search_history_item_$idx"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = pastQuery,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { pendingRemoveQuery = pastQuery },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("search_history_remove_$idx")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove $pastQuery from search history",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Clean inline autocomplete suggestions (never overlaid on top of search results)
            if (showAutoCompleteSuggestions) {
                item(key = "search_autocomplete_dropdown") {
                    Column(
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = itemFadeInSpec,
                                placementSpec = itemPlacementSpec,
                                fadeOutSpec = itemFadeOutSpec
                            )
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .testTag("search_autocomplete_dropdown")
                    ) {
                        uiState.suggestions.take(8).forEachIndexed { idx, suggestion ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
                                    thickness = 0.6.dp,
                                    modifier = Modifier.padding(horizontal = hPad)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        keyboard?.hide()
                                        focusManager.clearFocus(force = true)
                                        onSubmitSearch(suggestion)
                                    }
                                    .padding(start = hPad, end = (hPad - 10.dp).coerceAtLeast(4.dp))
                                    .testTag("search_suggestion_item_$idx"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                                Text(
                                    text = suggestion,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onQueryChange(suggestion) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("search_suggestion_fill_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.NorthWest,
                                        contentDescription = "Use suggestion $suggestion",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!isAutocompleteOnly && !showAutoCompleteSuggestions) {
                if (uiState.searchError != null) {
                    item(key = "search_err") {
                        Box(
                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            ErrorBannerCard(
                                error = uiState.searchError,
                                onRetry = { onSubmitSearch(uiState.submittedQuery) }
                            )
                        }
                    }
                }

                if (uiState.searchLoading) {
                    item(key = "search_loading") {
                        RouteSkeletonLoader(
                            route = SkeletonRouteKey.SEARCH,
                            spec = RouteSkeletonSpec(
                                route = SkeletonRouteKey.SEARCH,
                                hPad = hPad,
                                searchFilter = uiState.searchFilter,
                                columnCount = responsive.trackColumns,
                                itemCount = if (responsive.trackColumns >= 2) 8 else 7
                            ),
                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec
                                )
                                .padding(top = 6.dp)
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
                                    .animateItem(
                                        fadeInSpec = itemFadeInSpec,
                                        placementSpec = itemPlacementSpec,
                                        fadeOutSpec = itemFadeOutSpec
                                    )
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
                            Box(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec
                                )
                            ) {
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
                    }

                    if (uiState.searchLoadMoreError != null) {
                        item(key = "search_load_more_err") {
                            Box(
                                modifier = Modifier
                                    .animateItem(
                                        fadeInSpec = itemFadeInSpec,
                                        placementSpec = itemPlacementSpec,
                                        fadeOutSpec = itemFadeOutSpec
                                    )
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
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
                                .animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec
                                )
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
                }
            }
        }

        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = bgColor,
            blurRadius = 18.dp,
            scrollFraction = headerScrollFraction,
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
                    IconButton(
                        onClick = {
                            keyboard?.hide()
                            focusManager.clearFocus(force = true)
                            onBack()
                        },
                        modifier = Modifier.size(48.dp).testTag("search_screen_back")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }

                    val searchTextShadow = rememberGlassTextShadow(isDark)
                    val searchPrimaryText = glassPrimaryTextColor(isDark)
                    val searchSecondaryText = glassSecondaryTextColor(isDark)
                    GlossyGlassSurface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = CircleShape,
                        shadowElevation = 10.dp,
                        frostedAlpha = glassFrostedAlpha(isDark),
                        specularStrength = glassSpecularStrength(isDark),
                        backdropBlurState = headerBlurState,
                        blurRadius = GLASS_BLUR_RADIUS
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(start = 14.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            GlassContrastIcon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = searchSecondaryText,
                                isDark = isDark,
                                modifier = Modifier.size(20.dp)
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (uiState.searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search songs or paste link...",
                                        style = MaterialTheme.typography.bodyMedium.copy(shadow = searchTextShadow),
                                        color = searchSecondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = uiState.searchQuery,
                                    onValueChange = onQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        color = searchPrimaryText,
                                        shadow = searchTextShadow
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            keyboard?.hide()
                                            focusManager.clearFocus(force = true)
                                            onSubmitSearch(uiState.searchQuery)
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .onFocusChanged { focusState ->
                                            isSearchFocused = focusState.isFocused
                                        }
                                        .testTag("search_screen_input")
                                )
                            }
                            AnimatedContent(
                                targetState = uiState.searchQuery.isNotEmpty(),
                                transitionSpec = {
                                    (fadeIn(tween(150)) + scaleIn(initialScale = 0.85f, animationSpec = tween(150)))
                                        .togetherWith(fadeOut(tween(120)) + scaleOut(targetScale = 0.85f, animationSpec = tween(120)))
                                },
                                label = "search_trailing_action"
                            ) { hasText ->
                                if (hasText) {
                                    IconButton(
                                        onClick = { onQueryChange("") },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("search_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear search",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = {
                                            keyboard?.hide()
                                            val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                                putExtra(
                                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                                )
                                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a song, artist, or album")
                                            }
                                            try {
                                                voiceSearchLauncher.launch(speechIntent)
                                            } catch (_: ActivityNotFoundException) {
                                                Toast.makeText(
                                                    context,
                                                    "Voice search is not available on this device",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("search_voice_button")
                                    ) {
                                        GlassContrastIcon(
                                            imageVector = Icons.Rounded.Mic,
                                            contentDescription = "Voice search",
                                            tint = searchSecondaryText,
                                            isDark = isDark,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showResultsFilterBar,
                    enter = if (reducedMotion) fadeIn(tween(110)) else SdMotion.expandVerticalSpring(),
                    exit = if (reducedMotion) fadeOut(tween(90)) else SdMotion.shrinkVerticalSpring()
                ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(bottom = 10.dp)
                        .testTag("search_filters_row")
                ) {
                    items(activeFilters, key = { it.id.ifEmpty { "all" } }) { filter ->
                        val selected = uiState.searchFilter == filter.id
                        val filterKey = filter.id.ifEmpty { "all" }
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) {
                                SEARCH_SKY_PILL.copy(alpha = if (isDark) 0.22f else 0.28f)
                            } else {
                                Color.Transparent
                            },
                            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                            label = "search_chip_bg_$filterKey"
                        )
                        val pillBorder by animateColorAsState(
                            targetValue = if (selected) {
                                SEARCH_SKY_PILL.copy(alpha = if (isDark) 0.78f else 0.92f)
                            } else {
                                Color.Transparent
                            },
                            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                            label = "search_chip_border_$filterKey"
                        )
                        val pillTextColor by animateColorAsState(
                            targetValue = when {
                                selected && isDark -> SEARCH_SKY_PILL
                                selected -> SEARCH_SKY_TEXT
                                isDark -> Color.White
                                else -> Color(0xFF0F172A)
                            },
                            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                            label = "search_chip_text_$filterKey"
                        )
                        val chipTextShadow = rememberGlassTextShadow(isDark)
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .clickable(role = Role.Tab) { onSelectFilter(filter.id) }
                                .testTag("search_filter_$filterKey"),
                            contentAlignment = Alignment.Center
                        ) {
                            GlossyGlassSurface(
                                modifier = Modifier.height(if (responsive.isLandscapeCompactPhone) 31.dp else 35.dp),
                                shape = CircleShape,
                                shadowElevation = if (selected) 6.dp else 10.dp,
                                frostedAlpha = glassFrostedAlpha(isDark),
                                specularStrength = if (selected) 0.72f else glassSpecularStrength(isDark),
                                backdropBlurState = headerBlurState,
                                blurRadius = GLASS_BLUR_RADIUS,
                                surfaceTintColor = pillBg,
                                borderColorOverride = if (selected) pillBorder else Color.Unspecified
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = if (responsive.isNarrow) 12.dp else 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = filter.label,
                                        style = MaterialTheme.typography.labelMedium.copy(shadow = chipTextShadow),
                                        fontWeight = FontWeight.SemiBold,
                                        color = pillTextColor,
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
        }

        if (showClearHistoryDialog) {
            SdAnimatedAlertDialog(
                onDismissRequest = { showClearHistoryDialog = false },
                title = { Text("Clear search history?") },
                text = { Text("This will remove all of your recent search queries.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showClearHistoryDialog = false
                            onClearSearchHistory()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("confirm_clear_search_history_button")
                    ) {
                        Text("Clear History", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    val requestDismiss = LocalSdDialogRequestDismiss.current
                    TextButton(
                        onClick = { requestDismiss?.invoke() ?: run { showClearHistoryDialog = false } },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancel")
                    }
                },
                modifier = Modifier.testTag("confirm_clear_search_history_dialog")
            )
        }

        pendingRemoveQuery?.let { queryToRemove ->
            SdAnimatedAlertDialog(
                onDismissRequest = { pendingRemoveQuery = null },
                title = { Text("Remove search?") },
                text = { Text("Remove \"$queryToRemove\" from your recent searches?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingRemoveQuery = null
                            onRemoveSearchHistoryItem(queryToRemove)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("confirm_remove_search_history_item_button")
                    ) {
                        Text("Remove", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    val requestDismiss = LocalSdDialogRequestDismiss.current
                    TextButton(
                        onClick = { requestDismiss?.invoke() ?: run { pendingRemoveQuery = null } },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancel")
                    }
                },
                modifier = Modifier.testTag("confirm_remove_search_history_item_dialog")
            )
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
    onOpenMenu: () -> Unit,
    sizeLabel: String = ""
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
            val subtitleText = remember(item.type.label, item.subtitle, sizeLabel) {
                listOfNotNull(
                    item.type.label,
                    item.subtitle.takeIf { it.isNotBlank() },
                    sizeLabel.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            }
            Text(
                text = subtitleText,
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
