package com.sdmusic.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.R
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction
import com.sdmusic.app.ui.viewmodel.GaanaBrowserUiState
import java.util.Locale

private val GAANA_LANGUAGES = listOf(
    "hindi" to "Hindi",
    "bengali" to "Bengali",
    "punjabi" to "Punjabi",
    "english" to "English",
    "tamil" to "Tamil",
    "telugu" to "Telugu"
)

@Immutable
private data class GaanaPalette(
    val isDark: Boolean,
    val bgBase: Color,
    val topGlow: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val searchBg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val skyAccent: Color,
    val okGreen: Color,
    val errorRed: Color
)

private fun gaanaPalette(isDark: Boolean): GaanaPalette = if (isDark) {
    GaanaPalette(
        isDark = true,
        bgBase = Color(0xFF0B0E11),
        topGlow = Color(0xFF4F2B28),
        cardBg = Color(0xFF14181D).copy(alpha = 0.88f),
        cardBorder = Color.White.copy(alpha = 0.08f),
        searchBg = Color(0xFF1D232A).copy(alpha = 0.78f),
        textPrimary = Color(0xFFF5F7FA),
        textSecondary = Color(0xFFA0A8B3),
        skyAccent = Color(0xFFFF7A5C),
        okGreen = Color(0xFF34D399),
        errorRed = Color(0xFFF87171)
    )
} else {
    GaanaPalette(
        isDark = false,
        bgBase = Color(0xFFF3F6FA),
        topGlow = Color(0xFFFECACA),
        cardBg = Color.White.copy(alpha = 0.94f),
        cardBorder = Color(0xFFCBD5E1).copy(alpha = 0.75f),
        searchBg = Color(0xFFE8EEF5),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569),
        skyAccent = Color(0xFFDC2626),
        okGreen = Color(0xFF059669),
        errorRed = Color(0xFFDC2626)
    )
}

private fun formatDurationSec(seconds: Int?): String {
    if (seconds == null || seconds <= 0) return ""
    val m = seconds / 60
    val s = seconds % 60
    return String.format(Locale.US, "%d:%02d", m, s)
}

@Composable
fun GaanaScreen(
    uiState: GaanaBrowserUiState,
    themeMode: AppThemeMode,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onPlayTrack: (MusicApiClient.GaanaSongMatch) -> Unit,
    onPlayFallback: (MusicApiClient.GaanaSongMatch) -> Unit,
    onLoadMore: () -> Unit = {},
    preferredBitrateKbps: Int = 160
) {
    BackHandler(onBack = onBack)

    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }
    val colors = remember(isDark) { gaanaPalette(isDark) }
    val headerBlurState = rememberBackdropBlurState()
    val listState = rememberLazyListState()
    val headerScrollFraction = rememberHeaderScrollFraction(listState)
    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 56.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgBase)
            .testTag("gaana_screen")
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val useNavRail = LocalUseNavigationRail.current
        val navPad = if (useNavRail) navBottom else navBottom + 74.dp
        val bottomClearance = navPad + if (hasMiniPlayer) 92.dp else 20.dp
        val outerHPad = responsive.horizontalMargin
        val maxContentW = responsive.contentMaxWidth.coerceAtMost(880.dp)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .backdropBlurSource(headerBlurState, colors.bgBase)
                .background(colors.bgBase)
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.topGlow.copy(alpha = if (colors.isDark) 0.58f else 0.42f),
                                colors.topGlow.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.14f, size.height * 0.08f),
                            radius = size.maxDimension * 0.7f
                        )
                    )
                },
            contentAlignment = Alignment.TopCenter
        ) {
            val shouldLoadMore by remember(
                listState,
                uiState.tracks.size,
                uiState.isLoading,
                uiState.isLoadingMore,
                uiState.hasMore
            ) {
                derivedStateOf {
                    if (uiState.isLoading || uiState.isLoadingMore || !uiState.hasMore || uiState.tracks.isEmpty()) {
                        false
                    } else {
                        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        val totalItems = listState.layoutInfo.totalItemsCount
                        totalItems > 0 && lastVisible >= totalItems - 4
                    }
                }
            }
            LaunchedEffect(shouldLoadMore) {
                if (shouldLoadMore) {
                    onLoadMore()
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = maxContentW)
                    .fillMaxSize()
                    .testTag("gaana_lazy_list"),
                contentPadding = PaddingValues(
                    start = outerHPad,
                    end = outerHPad,
                    top = effectiveHeaderTopPad + 8.dp,
                    bottom = bottomClearance
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // API Health Status Card
                item(key = "gaana_status_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.cardBg,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gaana_health_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val badgeColor = when (uiState.healthOk) {
                                    true -> colors.okGreen
                                    false -> colors.errorRed
                                    null -> colors.textSecondary
                                }
                                Icon(
                                    imageVector = when (uiState.healthOk) {
                                        true -> Icons.Rounded.CheckCircle
                                        false -> Icons.Rounded.ErrorOutline
                                        null -> Icons.Rounded.MusicNote
                                    },
                                    contentDescription = "Gaana API status",
                                    tint = badgeColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = uiState.apiBaseUrl.removePrefix("https://"),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = when (uiState.healthOk) {
                                        true -> "ONLINE"
                                        false -> "ERROR"
                                        null -> "CHECK"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor
                                )
                            }
                            Text(
                                text = uiState.healthMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            if (uiState.sourceLabel.isNotBlank()) {
                                Text(
                                    text = "Endpoint: ${uiState.sourceLabel}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.skyAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            uiState.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textPrimary.copy(alpha = 0.88f)
                                )
                            }
                        }
                    }
                }

                // Search bar
                item(key = "gaana_search_bar") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.searchBg,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("gaana_search_input")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Search Gaana songs",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    if (uiState.searchQuery.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.gaana_search_hint),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.textSecondary
                                        )
                                    }
                                    BasicTextField(
                                        value = uiState.searchQuery,
                                        onValueChange = onSearchQueryChange,
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(
                                            onSearch = { onSubmitSearch(uiState.searchQuery) }
                                        ),
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            color = colors.textPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        cursorBrush = SolidColor(colors.skyAccent),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("gaana_search_field")
                                    )
                                }
                                if (uiState.searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            onSearchQueryChange("")
                                            onSelectLanguage(uiState.selectedLanguage)
                                        },
                                        modifier = Modifier.testTag("gaana_clear_search_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.gaana_clear_search_cd),
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = { onSubmitSearch(uiState.searchQuery) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.skyAccent,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("gaana_search_submit_button")
                        ) {
                            Text(
                                text = stringResource(R.string.gaana_search_action),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Language filter chips for /api/new-releases
                item(key = "gaana_languages") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GAANA_LANGUAGES.forEach { (slug, label) ->
                            val selected = uiState.submittedQuery.isBlank() && uiState.selectedLanguage == slug
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectLanguage(slug) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.skyAccent.copy(alpha = 0.22f),
                                    selectedLabelColor = colors.skyAccent,
                                    labelColor = colors.textSecondary
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("gaana_lang_chip_$slug")
                            )
                        }
                    }
                }

                // Live stream resolution diagnostic card
                if (uiState.isResolvingStream || uiState.lastTrackTitle != null) {
                    item(key = "gaana_stream_diagnostic") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.cardBg,
                            border = BorderStroke(
                                1.dp,
                                when {
                                    uiState.lastStreamUrl != null -> colors.okGreen.copy(alpha = 0.55f)
                                    uiState.lastError != null -> colors.errorRed.copy(alpha = 0.55f)
                                    else -> colors.cardBorder
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gaana_stream_diagnostic_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (uiState.isResolvingStream) {
                                        CircularProgressIndicator(
                                            color = colors.skyAccent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (uiState.lastStreamUrl != null) {
                                                Icons.Rounded.CheckCircle
                                            } else {
                                                Icons.Rounded.ErrorOutline
                                            },
                                            contentDescription = "Stream resolution status",
                                            tint = if (uiState.lastStreamUrl != null) colors.okGreen else colors.errorRed,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Text(
                                        text = uiState.lastTrackTitle ?: stringResource(R.string.gaana_resolving_stream),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (uiState.isResolvingStream) {
                                    Text(
                                        text = stringResource(R.string.gaana_resolving_stream),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                                uiState.lastResolvedTrackId?.let { id ->
                                    Text(
                                        text = "track_id: $id",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = colors.textSecondary
                                    )
                                }
                                uiState.lastResolvedSeokey?.let { key ->
                                    Text(
                                        text = "seokey: $key",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = colors.textSecondary
                                    )
                                }
                                uiState.lastStreamUrl?.let { url ->
                                    Text(
                                        text = "HLS/Stream (${uiState.lastStreamMime.orEmpty()}): $url",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = colors.okGreen,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                uiState.lastError?.let { err ->
                                    Text(
                                        text = "Stream Error: $err",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.errorRed
                                    )
                                    uiState.lastFailedMatch?.let { failedMatch ->
                                        OutlinedButton(
                                            onClick = { onPlayFallback(failedMatch) },
                                            enabled = !uiState.isFallbackSearching,
                                            border = BorderStroke(1.dp, colors.skyAccent.copy(alpha = 0.7f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.skyAccent),
                                            modifier = Modifier
                                                .padding(top = 4.dp)
                                                .heightIn(min = 48.dp)
                                                .testTag("gaana_play_fallback_button")
                                        ) {
                                            if (uiState.isFallbackSearching) {
                                                CircularProgressIndicator(
                                                    color = colors.skyAccent,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.size(8.dp))
                                            }
                                            Text(stringResource(R.string.gaana_play_fallback_action))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Loading or empty state
                if (uiState.isLoading) {
                    item(key = "gaana_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.skyAccent)
                        }
                    }
                } else if (uiState.tracks.isEmpty()) {
                    item(key = "gaana_empty") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.cardBg,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gaana_empty_card")
                        ) {
                            Text(
                                text = uiState.statusMessage ?: stringResource(R.string.gaana_empty_tracks),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        items = uiState.tracks,
                        key = { index, track -> "${track.trackId}_${track.seokey}_$index" }
                    ) { _, track ->
                        GaanaTrackRow(
                            track = track,
                            colors = colors,
                            isResolving = uiState.isResolvingStream && uiState.lastTrackTitle == track.title,
                            preferredBitrateKbps = preferredBitrateKbps,
                            onClick = { onPlayTrack(track) }
                        )
                    }
                    if (uiState.isLoadingMore) {
                        item(key = "gaana_loading_more") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp)
                                    .testTag("gaana_loading_more"),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    color = colors.skyAccent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.size(10.dp))
                                Text(
                                    text = "Loading more songs…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    } else if (!uiState.hasMore) {
                        item(key = "gaana_end_of_list") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${uiState.tracks.size} songs loaded",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top Glass Header Bar
        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = colors.bgBase,
            blurRadius = 18.dp,
            accentTint = colors.skyAccent,
            scrollFraction = headerScrollFraction,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = maxContentW)
                    .fillMaxWidth()
                    .padding(horizontal = outerHPad, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("gaana_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = colors.textPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.gaana_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(R.string.gaana_settings_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("gaana_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.gaana_refresh_cd),
                        tint = colors.skyAccent
                    )
                }
            }
        }
    }
}

@Composable
private fun GaanaTrackRow(
    track: MusicApiClient.GaanaSongMatch,
    colors: GaanaPalette,
    isResolving: Boolean,
    preferredBitrateKbps: Int = 160,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.cardBg,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("gaana_track_row_${track.trackId.ifBlank { track.seokey }}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ArtworkImage(
                url = track.artworkUrl,
                contentDescription = "${track.title} artwork",
                shape = ArtworkShape.ROUNDED,
                decodeSizePx = 128,
                modifier = Modifier.size(50.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val durText = formatDurationSec(track.durationSeconds)
                val sizeLabel = remember(track.trackId, track.durationSeconds, preferredBitrateKbps) {
                    com.sdmusic.app.data.model.resolveDisplayAudioSizeText(
                        videoId = "gn_${track.trackId}",
                        durationSeconds = track.durationSeconds,
                        preferredBitrateKbps = preferredBitrateKbps
                    )
                }
                val subtitle = listOf(track.artists, track.album, durText, sizeLabel)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val idInfo = listOfNotNull(
                    track.trackId.takeIf { it.isNotBlank() }?.let { "id:$it" },
                    track.seokey.takeIf { it.isNotBlank() }?.let { "key:$it" }
                ).joinToString(" · ")
                if (idInfo.isNotBlank()) {
                    Text(
                        text = idInfo,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.skyAccent.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isResolving) {
                    CircularProgressIndicator(
                        color = colors.skyAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${track.title}",
                        tint = colors.skyAccent,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}
