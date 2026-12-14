package com.sdmusic.app.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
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
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.ui.components.*
import com.sdmusic.app.ui.theme.SdIndigo
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState

private val GROUP_TOP_SHAPE = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
private val GROUP_BOTTOM_SHAPE = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
private val GROUP_SINGLE_SHAPE = RoundedCornerShape(20.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDiscoverScreen(
    uiState: MusicBrowserUiState,
    playerState: MusicPlayerUiState,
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
    onOpenSettings: () -> Unit
) {
    val activeFilters = remember(prefs.searchSource) {
        if (prefs.searchSource == MusicSearchSource.YTMUSIC) YTMUSIC_FILTERS else YOUTUBE_FILTERS
    }
    val activeMetadata = if (playerState.activeTrack != null) playerState.trackMetadata else uiState.spotlightMetadata
    val activeMetadataLoading = if (playerState.activeTrack != null) playerState.metadataLoading else uiState.spotlightMetadataLoading
    val selectedLangLabels = remember(prefs.selectedLanguages) {
        prefs.selectedLanguages.map { id ->
            MUSIC_LANGUAGE_OPTIONS.firstOrNull { it.id == id }?.label ?: id
        }
    }
    val selectedMoodLabel = remember(uiState.selectedMood) {
        HOME_MOOD_CHIPS.firstOrNull { it.id == uiState.selectedMood }?.label ?: "All"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top App Bar with SD MUSIC Logo + Expandable Search Bar + Settings Button
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (!uiState.isHeaderSearchOpen) {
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
                                .clip(RoundedCornerShape(11.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SD MUSIC",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.6.sp
                            )
                            Text(
                                text = prefs.searchSource.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalIconButton(onClick = onOpenSearch) {
                            Icon(Icons.Rounded.Search, contentDescription = "Search music")
                        }
                        FilledTonalIconButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Music settings")
                        }
                    }
                } else {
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
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(null) }),
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalIconButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Music settings")
                        }
                    }

                    // Autocomplete Suggestions Dropdown
                    if (uiState.showSuggestions && uiState.suggestions.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            tonalElevation = 6.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                uiState.suggestions.take(6).forEachIndexed { idx, suggestion ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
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
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Notice Banner
        if (!uiState.noticeMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = uiState.noticeMessage,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        val isShowingSearch = uiState.submittedQuery.isNotBlank() || uiState.searchLoading

        if (isShowingSearch) {
            // Virtualized Search Results View
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 10.dp,
                    bottom = if (playerState.activeTrack != null) 96.dp else 24.dp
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
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectSearchFilter(filter.id) },
                                    label = { Text(filter.label, fontWeight = FontWeight.Bold) }
                                )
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
                                message = uiState.searchError,
                                onRetry = { onSubmitSearch(uiState.submittedQuery) }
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
                } else if (uiState.searchResults.isEmpty()) {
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
                        val isCurrent = isPlayable && playerState.activeTrack?.videoId == item.videoId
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
            PullToRefreshBox(
                isRefreshing = uiState.isPullRefreshing,
                onRefresh = onRefreshPrepend,
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 12.dp,
                        bottom = if (playerState.activeTrack != null) 104.dp else 28.dp
                    )
                ) {
                    // Mood & Activity Chips
                    item(key = "home_mood_chips", contentType = "mood_chips") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 20.dp)
                        ) {
                            items(
                                items = HOME_MOOD_CHIPS,
                                key = { it.id },
                                contentType = { "mood_chip" }
                            ) { chip ->
                                val active = uiState.selectedMood == chip.id
                                FilterChip(
                                    selected = active,
                                    onClick = { onSelectMood(chip.id) },
                                    label = {
                                        Text(
                                            text = chip.label,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (uiState.recError != null && uiState.songMixes.isEmpty()) {
                        item(key = "home_rec_error", contentType = "error_banner") {
                            Box(modifier = Modifier.padding(bottom = 20.dp)) {
                                ErrorBannerCard(
                                    message = uiState.recError,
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
                                    modifier = Modifier.padding(bottom = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (playerState.activeTrack != null) "Now Playing · Track & Artist" else "Spotlight & Track Artist",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Black
                                        )
                                        if (playerState.activeTrack != null) {
                                            TextButton(onClick = onOpenNowPlaying) {
                                                Text("Open player", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                    TrackMetadataCard(
                                        metadata = activeMetadata,
                                        loading = activeMetadataLoading,
                                        contextLabel = if (playerState.activeTrack != null) "Now Playing" else "Spotlight Track",
                                        activeVideoId = playerState.activeTrack?.videoId,
                                        isPlaying = playerState.isPlaying,
                                        streamQualityLabel = playerState.activeStreamQualityLabel,
                                        onPlayTrack = onItemClick,
                                        onQueueTrack = onAddToQueue,
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum
                                    )
                                }
                            }
                        }

                        // 2. Featured Spotlight Hero Card
                        uiState.discoverSpotlight?.let { spotlight ->
                            item(key = "home_spotlight", contentType = "spotlight_card") {
                                Box(modifier = Modifier.padding(bottom = 20.dp)) {
                                    FeaturedSpotlightCard(
                                        spotlight = spotlight,
                                        isCurrent = playerState.activeTrack?.videoId == spotlight.track.videoId,
                                        isPlaying = playerState.isPlaying,
                                        onPlay = { onItemClick(spotlight.track, uiState.songMixes) },
                                        onPlayNext = { onPlayNext(spotlight.track) },
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum
                                    )
                                }
                            }
                        }

                        // 3. Artist Information Card
                        if (activeMetadata?.artist != null) {
                            item(key = "home_artist_meta", contentType = "metadata_card") {
                                Column(
                                    modifier = Modifier.padding(bottom = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Artist Information",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Black
                                    )
                                    ArtistMetadataCard(
                                        metadata = activeMetadata,
                                        loading = activeMetadataLoading,
                                        activeVideoId = playerState.activeTrack?.videoId,
                                        onPlayTrack = onItemClick,
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum
                                    )
                                }
                            }
                        }

                        // 4. Song Mixes List (Virtualized header + rows)
                        if (uiState.songMixes.isNotEmpty()) {
                            item(key = "home_mixes_header", contentType = "section_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (uiState.selectedMood == "all") "Song mixes" else "$selectedMoodLabel mixes",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Black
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
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        IconButton(
                                            onClick = onRefreshPrepend,
                                            enabled = !uiState.isPullRefreshing
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = "Fetch new tracks")
                                        }
                                        Button(
                                            onClick = onPlayAllMixes,
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Play all", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            itemsIndexed(
                                items = uiState.songMixes,
                                key = { idx, item -> "mix_${item.videoId ?: item.title}_$idx" },
                                contentType = { _, _ -> "track_row" }
                            ) { idx, item ->
                                val isLast = idx == uiState.songMixes.lastIndex
                                Box(modifier = if (isLast) Modifier.padding(bottom = 20.dp) else Modifier) {
                                    GroupedListRowContainer(
                                        isFirst = idx == 0,
                                        isLast = isLast
                                    ) {
                                        TrackListRow(
                                            item = item,
                                            isCurrent = playerState.activeTrack?.videoId == item.videoId,
                                            isPlaying = playerState.isPlaying,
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

                        // 5. Artists to Explore Strip
                        if (uiState.featuredArtists.isNotEmpty()) {
                            item(key = "home_featured_artists", contentType = "artist_strip") {
                                Column(
                                    modifier = Modifier.padding(bottom = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Artists to explore",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Black
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        items(
                                            items = uiState.featuredArtists,
                                            key = { it.browseId ?: it.title },
                                            contentType = { "artist_circle" }
                                        ) { artist ->
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .width(104.dp)
                                                    .clickable(enabled = !artist.browseId.isNullOrBlank()) {
                                                        artist.browseId?.let { onOpenArtist(it, artist.title) }
                                                    }
                                            ) {
                                                ArtworkImage(
                                                    url = artist.thumbnail,
                                                    contentDescription = artist.title,
                                                    shape = ArtworkShape.CIRCLE,
                                                    decodeSizePx = 224,
                                                    modifier = Modifier.size(92.dp)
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

                        // 6. Home Category Shelves (Speed dial, Listen together, Covers & remixes, From the community)
                        items(
                            items = uiState.homeSections,
                            key = { it.id.id },
                            contentType = { "home_shelf" }
                        ) { shelf ->
                            Column(
                                modifier = Modifier.padding(bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = shelf.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Black
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(
                                        items = shelf.items,
                                        key = { it.videoId ?: it.browseId ?: it.playlistId ?: it.title },
                                        contentType = { "shelf_card" }
                                    ) { item ->
                                        Column(
                                            modifier = Modifier
                                                .width(146.dp)
                                                .clickable { onItemClick(item, shelf.items) }
                                        ) {
                                            ArtworkImage(
                                                url = item.thumbnail,
                                                contentDescription = item.title,
                                                shape = ArtworkShape.LARGE,
                                                decodeSizePx = 320,
                                                modifier = Modifier.size(146.dp)
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = item.artists.displayNames(item.subtitle.ifEmpty { item.type.label }),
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

                        // 7. Paginated "See More" Recommendation Batches (Virtualized header + rows)
                        uiState.recBatches.forEach { batch ->
                            item(key = "batch_hdr_${batch.page}", contentType = "section_header") {
                                Text(
                                    text = batch.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(bottom = 10.dp)
                                )
                            }
                            itemsIndexed(
                                items = batch.items,
                                key = { idx, item -> "rec_${batch.page}_${item.videoId ?: item.title}_$idx" },
                                contentType = { _, _ -> "track_row" }
                            ) { idx, item ->
                                val isLast = idx == batch.items.lastIndex
                                Box(modifier = if (isLast) Modifier.padding(bottom = 20.dp) else Modifier) {
                                    GroupedListRowContainer(
                                        isFirst = idx == 0,
                                        isLast = isLast
                                    ) {
                                        TrackListRow(
                                            item = item,
                                            isCurrent = playerState.activeTrack?.videoId == item.videoId,
                                            isPlaying = playerState.isPlaying,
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

                        // See More Button
                        if (uiState.recHasMore) {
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
                                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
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

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF090E1E), Color(0xFF1E1B4B), Color(0xFF312E81))
                    )
                )
        ) {
            if (spotlight.track.thumbnail.isNotBlank()) {
                ArtworkImage(
                    url = spotlight.track.thumbnail,
                    contentDescription = null,
                    decodeSizePx = 96,
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(0.22f)
                        .then(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(14.dp)
                            else Modifier
                        )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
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
                        letterSpacing = 1.1.sp
                    )
                    spotlight.track.duration?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCBD5E1)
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
                        decodeSizePx = 256,
                        modifier = Modifier
                            .size(92.dp)
                            .clickable(onClick = onPlay)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = spotlight.headline,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val firstArtist = spotlight.track.artists.firstOrNull()
                        Text(
                            text = spotlight.track.artists.displayNames(spotlight.track.subtitle.ifEmpty { "Featured mix" }),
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

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onPlay,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF0F172A)
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isCurrent && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isCurrent && isPlaying) "Pause" else "Play Spotlight",
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    OutlinedButton(
                        onClick = onPlayNext,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.PlaylistPlay, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play next", fontWeight = FontWeight.Bold)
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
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

@Composable
fun ErrorBannerCard(message: String, onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text("Retry", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}
