package com.sdmusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.toQueueTrack
import com.sdmusic.app.data.personalization.CuratedMoodPlaylist
import com.sdmusic.app.data.personalization.MoodActivityPlaylists
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState

enum class MixTileCoverType {
    LIKED_GRADIENT,
    ARCHIVE_COLLAGE,
    REPLAY_COLLAGE,
    SINGLE_WITH_BANNER,
    EDITORIAL_SUPERMIX,
    NEW_RELEASE_BANNER,
    DISCOVER_COLLAGE
}

@Immutable
data class MixTileCardData(
    val id: String,
    val title: String,
    val subtitle: String,
    val badgeTitle: String,
    val badgeNumber: String = "",
    val coverType: MixTileCoverType,
    val primaryArtwork: String = "",
    val collageArtworks: List<String> = emptyList(),
    val bannerTintColor: Color = Color(0xFFDDE3EC),
    val bannerDarkColor: Color = Color(0xFF14181F),
    val gradientStart: Color = Color(0xFF132A24),
    val gradientEnd: Color = Color(0xFF0A1714),
    val tracks: List<QueueTrack> = emptyList(),
    val moodPlaylist: CuratedMoodPlaylist? = null
)

/**
 * Intelligently builds the screenshot-inspired "Mix for you" grid from REAL user history,
 * liked songs, cross-playlist recommendation batches, and live curated mood playlists.
 */
fun buildIntelligentMixTiles(
    uiState: MusicBrowserUiState,
    libraryState: UserLibraryState
): List<MixTileCardData> {
    val excludedIds = libraryState.dislikedIds + (uiState.failedVideoIds - libraryState.offlineIds)

    val historySortedByPlays = libraryState.history
        .filter { it.track.videoId !in excludedIds }
        .sortedWith(compareByDescending<HistoryEntry> { it.playCount }.thenByDescending { it.playedAtMs })

    val historyOldestHighPlay = libraryState.history
        .filter { it.track.videoId !in excludedIds }
        .sortedWith(compareBy<HistoryEntry> { it.playedAtMs }.thenByDescending { it.playCount })

    val likedTracks = libraryState.likedTracks.filter { it.videoId !in excludedIds }

    val mixTracksFromApi = uiState.songMixes
        .mapNotNull { it.toQueueTrack() }
        .filter { it.videoId !in excludedIds }

    val discoverTracksFromBatches = uiState.recBatches
        .filter { it.page >= 99_200 }
        .flatMap { it.items }
        .mapNotNull { it.toQueueTrack() }
        .filter { it.videoId !in excludedIds }
        .distinctBy { it.videoId }

    val homeSectionTracks = uiState.homeSections
        .flatMap { it.items }
        .mapNotNull { it.toQueueTrack() }
        .filter { it.videoId !in excludedIds }

    val combinedPool = (
        historySortedByPlays.map { it.track } +
            likedTracks +
            discoverTracksFromBatches +
            mixTracksFromApi +
            homeSectionTracks
        ).distinctBy { it.videoId }

    // Helper to pick distinct artwork URLs safely
    fun artworksOf(list: List<QueueTrack>, limit: Int = 4): List<String> =
        list.map { it.thumbnail }.filter { it.isNotBlank() }.distinct().take(limit)

    val tiles = mutableListOf<MixTileCardData>()

    // 1. Liked Music
    tiles += MixTileCardData(
        id = "liked_music",
        title = "Liked Music",
        subtitle = if (likedTracks.isNotEmpty()) "${likedTracks.size} tracks · Auto playlist" else "Auto playlist",
        badgeTitle = "Liked",
        coverType = MixTileCoverType.LIKED_GRADIENT,
        gradientStart = Color(0xFFF34AA8),
        gradientEnd = Color(0xFF7B2CBF),
        tracks = likedTracks
    )

    // 2. Archive Mix (older high-play favorites)
    val archiveTracks = (historyOldestHighPlay.map { it.track } + combinedPool.reversed())
        .distinctBy { it.videoId }
        .take(24)
    val archiveLeadArtist = archiveTracks.firstOrNull()?.artist?.takeIf { it.isNotBlank() } ?: "Your classics"
    tiles += MixTileCardData(
        id = "archive_mix",
        title = "Archive Mix",
        subtitle = archiveLeadArtist,
        badgeTitle = "Archive",
        badgeNumber = "Mix",
        coverType = MixTileCoverType.ARCHIVE_COLLAGE,
        collageArtworks = artworksOf(archiveTracks, 3),
        gradientStart = Color(0xFF0A2A22),
        gradientEnd = Color(0xFF1B7A58),
        tracks = archiveTracks
    )

    // 3. My Mix 1..7 (intelligently grouped by top artists / seeds)
    val tracksByArtist = combinedPool
        .groupBy { primaryArtistName(it.artist) }
        .filterKeys { it.isNotBlank() && it != "Unknown Artist" }
        .entries
        .sortedByDescending { entry ->
            val playSum = entry.value.sumOf { tr ->
                libraryState.history.firstOrNull { it.track.videoId == tr.videoId }?.playCount ?: 0
            }
            playSum * 10 + entry.value.size
        }
        .map { it.key to it.value }

    val usedMixKeys = mutableSetOf<String>()
    for (idx in 0 until 7) {
        val artistGroup = tracksByArtist.getOrNull(idx)
        val seedTrack = combinedPool.getOrNull(idx)
        val mixQueue = when {
            artistGroup != null -> {
                val related = combinedPool.filter {
                    it.videoId !in artistGroup.second.map { t -> t.videoId }.toSet()
                }.take(12)
                (artistGroup.second + related).distinctBy { it.videoId }.take(25)
            }
            seedTrack != null -> {
                val rotated = combinedPool.drop(idx) + combinedPool.take(idx)
                rotated.take(25)
            }
            else -> emptyList()
        }
        val leadArtist = artistGroup?.first
            ?: seedTrack?.let { primaryArtistName(it.artist) }?.takeIf { it.isNotBlank() }
            ?: "Personalized picks"
        val coverUrl = artistGroup?.second?.firstOrNull { it.thumbnail.isNotBlank() }?.thumbnail
            ?: seedTrack?.thumbnail
            ?: combinedPool.firstOrNull { it.thumbnail.isNotBlank() }?.thumbnail.orEmpty()
        val numStr = "%02d".format(idx + 1)
        val idKey = "my_mix_${idx + 1}"
        usedMixKeys += idKey
        tiles += MixTileCardData(
            id = idKey,
            title = "My Mix ${idx + 1}",
            subtitle = leadArtist,
            badgeTitle = "My Mix",
            badgeNumber = numStr,
            coverType = MixTileCoverType.SINGLE_WITH_BANNER,
            primaryArtwork = coverUrl,
            bannerTintColor = Color(0xFFDCE3ED),
            bannerDarkColor = Color(0xFF14171D),
            tracks = mixQueue
        )
    }

    // 4. My Supermix (editorial split card)
    val supermixTracks = (historySortedByPlays.take(15).map { it.track } + likedTracks.take(10) + combinedPool)
        .distinctBy { it.videoId }
        .take(30)
    tiles += MixTileCardData(
        id = "my_supermix",
        title = "My Supermix",
        subtitle = supermixTracks.firstOrNull()?.let { primaryArtistName(it.artist) } ?: "All your favorites",
        badgeTitle = "My\nSuper\nmix",
        coverType = MixTileCoverType.EDITORIAL_SUPERMIX,
        collageArtworks = artworksOf(supermixTracks, 2),
        bannerTintColor = Color(0xFFF3F4F6),
        bannerDarkColor = Color(0xFF111318),
        tracks = supermixTracks
    )

    // 5. Replay Mix
    val replayTracks = (historySortedByPlays.map { it.track } + combinedPool)
        .distinctBy { it.videoId }
        .take(24)
    tiles += MixTileCardData(
        id = "replay_mix",
        title = "Replay Mix",
        subtitle = replayTracks.drop(1).firstOrNull()?.let { primaryArtistName(it.artist) } ?: "Most replayed",
        badgeTitle = "Replay",
        badgeNumber = "Mix",
        coverType = MixTileCoverType.REPLAY_COLLAGE,
        collageArtworks = artworksOf(replayTracks, 3),
        gradientStart = Color(0xFF2B2133),
        gradientEnd = Color(0xFF7B4A58),
        tracks = replayTracks
    )

    // 6. New Release Mix
    val freshTracks = (mixTracksFromApi + discoverTracksFromBatches + combinedPool)
        .distinctBy { it.videoId }
        .take(24)
    tiles += MixTileCardData(
        id = "new_release_mix",
        title = "New Release Mix",
        subtitle = "Fresh picks for you",
        badgeTitle = "New Release",
        badgeNumber = "Mix",
        coverType = MixTileCoverType.NEW_RELEASE_BANNER,
        primaryArtwork = freshTracks.drop(2).firstOrNull { it.thumbnail.isNotBlank() }?.thumbnail
            ?: freshTracks.firstOrNull { it.thumbnail.isNotBlank() }?.thumbnail.orEmpty(),
        bannerTintColor = Color(0xFFFF4D6D),
        bannerDarkColor = Color(0xFF1A090E),
        tracks = freshTracks
    )

    // 7. Discover Mix (powered by cross-playlist similarity engine!)
    val discoverPool = (discoverTracksFromBatches + mixTracksFromApi.reversed() + combinedPool.drop(5))
        .distinctBy { it.videoId }
        .take(28)
    tiles += MixTileCardData(
        id = "discover_mix",
        title = "Discover Mix",
        subtitle = discoverPool.firstOrNull()?.let { primaryArtistName(it.artist) } ?: "Cross-playlist finds",
        badgeTitle = "Discover",
        badgeNumber = "Mix",
        coverType = MixTileCoverType.DISCOVER_COLLAGE,
        collageArtworks = artworksOf(discoverPool, 3),
        gradientStart = Color(0xFF172554),
        gradientEnd = Color(0xFF2563EB),
        tracks = discoverPool
    )

    // 8. Intelligent Mood & Activity Mixes (01..03 + Supermix per mood, color-coded)
    val curatedById = MoodActivityPlaylists.ALL.associateBy { it.id }
    val moodConfigs = listOf(
        MoodMixSpec("romantic", "Romantic", listOf("romantic", "love", "ishq", "pyaar", "dil", "mohabbat", "jaan", "heart", "ballad"), Color(0xFFF6C0D0), curatedById["curated_romantic"]),
        MoodMixSpec("sad", "Sad Songs", listOf("sad", "alone", "broken", "pain", "tears", "dard", "bewafa", "judai", "rain", "miss"), Color(0xFFA8BCCB), curatedById["curated_rainy_day"]),
        MoodMixSpec("energy", "Energy", listOf("energy", "pump", "hype", "remix", "dj", "power", "rock", "banger", "fast"), Color(0xFFA3E635), curatedById["curated_workout"]),
        MoodMixSpec("feel_good", "Feel Good", listOf("happy", "good", "sun", "smile", "morning", "vibe", "joy", "fresh", "sweet"), Color(0xFFCDE6EC), curatedById["curated_morning"]),
        MoodMixSpec("chill", "Chill", listOf("chill", "lofi", "lo-fi", "calm", "slow", "soft", "acoustic", "relax", "breeze"), Color(0xFF9CD1EE), curatedById["curated_chill_lofi"]),
        MoodMixSpec("workout", "Workout", listOf("workout", "gym", "run", "fit", "bass", "beast", "trap", "energy", "training"), Color(0xFFF5A046), curatedById["curated_workout"]),
        MoodMixSpec("party", "Party", listOf("party", "dance", "club", "beat", "night", "disco", "dj", "wedding", "nach"), Color(0xFFD199F8), curatedById["curated_party"]),
        MoodMixSpec("focus", "Focus", listOf("focus", "study", "instrumental", "piano", "deep", "work", "ambient", "flute", "bgm"), Color(0xFF9CE3CC), curatedById["curated_focus"]),
        MoodMixSpec("sleep", "Sleep", listOf("sleep", "night", "lullaby", "dream", "peace", "midnight", "soothing", "slow"), Color(0xFFA6B4CC), curatedById["curated_late_night"])
    )

    // Distribute pool tracks smoothly across mood mixes for vivid, varied artwork & real playback
    moodConfigs.forEachIndexed { moodIndex, spec ->
        val keywordMatches = combinedPool.filter { tr ->
            val hay = "${tr.title} ${tr.artist} ${tr.album?.name.orEmpty()}".lowercase()
            spec.keywords.any { kw -> hay.contains(kw) }
        }
        val offsetBase = (moodIndex * 3).coerceAtMost((combinedPool.size - 1).coerceAtLeast(0))
        val rotatedFallback = if (combinedPool.isNotEmpty()) {
            combinedPool.drop(offsetBase) + combinedPool.take(offsetBase)
        } else {
            emptyList()
        }
        val moodTracks = (keywordMatches + rotatedFallback).distinctBy { it.videoId }.take(24)

        // Generate Mix 01..03 for this mood
        for (part in 0 until 3) {
            val partTracks = if (moodTracks.size > part * 2) {
                (moodTracks.drop(part * 2) + moodTracks.take(part * 2)).distinctBy { it.videoId }
            } else {
                moodTracks
            }
            val leadArt = partTracks.firstOrNull { it.thumbnail.isNotBlank() }?.thumbnail
                ?: combinedPool.getOrNull((moodIndex * 3 + part) % combinedPool.size.coerceAtLeast(1))?.thumbnail.orEmpty()
            val leadArtist = partTracks.firstOrNull()?.let { primaryArtistName(it.artist) }
                ?: spec.moodPlaylist?.subtitle
                ?: "Curated mix"
            tiles += MixTileCardData(
                id = "${spec.key}_mix_${part + 1}",
                title = "${spec.title} Mix ${part + 1}",
                subtitle = leadArtist,
                badgeTitle = "${spec.title} Mix",
                badgeNumber = "%02d".format(part + 1),
                coverType = MixTileCoverType.SINGLE_WITH_BANNER,
                primaryArtwork = leadArt,
                bannerTintColor = spec.tintColor,
                bannerDarkColor = Color(0xFF12151B),
                tracks = partTracks,
                moodPlaylist = spec.moodPlaylist
            )
        }

        // Mood Supermix editorial split card
        tiles += MixTileCardData(
            id = "${spec.key}_supermix",
            title = "${spec.title} Supermix",
            subtitle = moodTracks.lastOrNull()?.let { primaryArtistName(it.artist) }
                ?: spec.moodPlaylist?.subtitle
                ?: "Best of ${spec.title.lowercase()}",
            badgeTitle = "${spec.title}\nSuper\nmix",
            coverType = MixTileCoverType.EDITORIAL_SUPERMIX,
            collageArtworks = artworksOf(moodTracks.drop(1).ifEmpty { moodTracks }, 2),
            bannerTintColor = spec.tintColor,
            bannerDarkColor = Color(0xFF12151B),
            tracks = moodTracks,
            moodPlaylist = spec.moodPlaylist
        )
    }

    return tiles
}

private data class MoodMixSpec(
    val key: String,
    val title: String,
    val keywords: List<String>,
    val tintColor: Color,
    val moodPlaylist: CuratedMoodPlaylist?
)

private fun primaryArtistName(rawArtist: String): String {
    val clean = rawArtist
        .split(",", "•", "&", "feat.", "Feat.", "ft.", "Ft.")
        .firstOrNull()
        ?.trim()
        .orEmpty()
    return clean.ifBlank { rawArtist.trim() }
}

@Composable
fun MixTileCard(
    data: MixTileCardData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("mix_tile_${data.id}"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1B1D22))
        ) {
            when (data.coverType) {
                MixTileCoverType.LIKED_GRADIENT -> LikedMusicTileArtwork()
                MixTileCoverType.ARCHIVE_COLLAGE,
                MixTileCoverType.REPLAY_COLLAGE,
                MixTileCoverType.DISCOVER_COLLAGE -> CollageFanTileArtwork(data)
                MixTileCoverType.EDITORIAL_SUPERMIX -> EditorialSupermixArtwork(data)
                MixTileCoverType.NEW_RELEASE_BANNER -> SingleBannerTileArtwork(data, isNewRelease = true)
                MixTileCoverType.SINGLE_WITH_BANNER -> SingleBannerTileArtwork(data, isNewRelease = false)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = data.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = data.subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 13.5.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BoxScope.LikedMusicTileArtwork() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFFF34AA8), Color(0xFFB536B3), Color(0xFF7B2CBF))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.ThumbUp,
            contentDescription = "Liked Music",
            tint = Color.White,
            modifier = Modifier.size(44.dp)
        )
    }
}

@Composable
private fun BoxScope.CollageFanTileArtwork(data: MixTileCardData) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(data.gradientStart, data.gradientEnd)
                )
            )
    ) {
        // Fan of 3 small rotated square album covers
        val art = data.collageArtworks
        if (art.isNotEmpty()) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val sideSize = (maxWidth * 0.42f).coerceIn(32.dp, 68.dp)
                val centerSize = (maxWidth * 0.46f).coerceIn(36.dp, 74.dp)
                val fanOffsetX = (maxWidth * 0.21f).coerceIn(14.dp, 34.dp)
                val fanOffsetY = (maxWidth * 0.05f).coerceIn(3.dp, 8.dp)
                if (art.size >= 3) {
                    AsyncImage(
                        model = art[2],
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .offset(x = fanOffsetX, y = -fanOffsetY)
                            .size(sideSize)
                            .rotate(10f)
                            .clip(RoundedCornerShape(5.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(5.dp))
                    )
                }
                if (art.size >= 2) {
                    AsyncImage(
                        model = art[1],
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .offset(x = -fanOffsetX, y = fanOffsetY)
                            .size(sideSize)
                            .rotate(-12f)
                            .clip(RoundedCornerShape(5.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(5.dp))
                    )
                }
                AsyncImage(
                    model = art[0],
                    contentDescription = data.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(centerSize)
                        .rotate(-2f)
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(6.dp))
                )
            }
        }

        // Top-right / bottom-right crisp stylized labels matching screenshot
        val labelColor = when (data.coverType) {
            MixTileCoverType.ARCHIVE_COLLAGE -> Color(0xFF86EFAC)
            MixTileCoverType.REPLAY_COLLAGE -> Color(0xFFE9D5FF)
            else -> Color(0xFFBFDBFE)
        }
        Text(
            text = data.badgeTitle,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = labelColor,
            maxLines = 1,
            modifier = Modifier
                .align(if (data.coverType == MixTileCoverType.DISCOVER_COLLAGE) Alignment.BottomStart else Alignment.TopEnd)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        )
        if (data.badgeNumber.isNotBlank() && data.coverType != MixTileCoverType.DISCOVER_COLLAGE) {
            Text(
                text = data.badgeNumber,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = labelColor.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun BoxScope.SingleBannerTileArtwork(
    data: MixTileCardData,
    isNewRelease: Boolean
) {
    if (data.primaryArtwork.isNotBlank()) {
        AsyncImage(
            model = data.primaryArtwork,
            contentDescription = data.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(data.bannerTintColor.copy(alpha = 0.5f), Color(0xFF1A1D24))
                    )
                )
        )
    }

    // Subtle dark top scrim for tiny disc icon contrast
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.36f), Color.Transparent))
            )
    )

    // Tiny top-left disc emblem matching screenshot
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(6.dp)
            .size(14.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(10.dp)
        )
    }

    if (isNewRelease) {
        // Vibrant coral/rose strip for New Release Mix
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            data.bannerTintColor.copy(alpha = 0.88f),
                            data.bannerTintColor.copy(alpha = 0.96f)
                        )
                    )
                )
                .padding(horizontal = 7.dp, vertical = 6.dp)
        ) {
            Text(
                text = "New\nRelease Mix",
                fontSize = 11.5.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = data.bannerDarkColor,
                maxLines = 2
            )
        }
    } else {
        // Classic frosted color-tinted bottom banner strip ("My Mix" | "01")
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(data.bannerTintColor.copy(alpha = 0.90f))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = data.badgeTitle,
                fontSize = 10.sp,
                lineHeight = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = data.bannerDarkColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (data.badgeNumber.isNotBlank()) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = data.badgeNumber,
                    fontSize = 14.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = data.bannerDarkColor
                )
            }
        }
    }
}

@Composable
private fun BoxScope.EditorialSupermixArtwork(data: MixTileCardData) {
    Row(modifier = Modifier.fillMaxSize()) {
        // Left soft pastel label column
        Box(
            modifier = Modifier
                .weight(0.56f)
                .fillMaxHeight()
                .background(data.bannerTintColor)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = data.badgeTitle,
                fontSize = 12.sp,
                lineHeight = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = data.bannerDarkColor,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Right stacked dual square thumbnails
        Column(
            modifier = Modifier
                .weight(0.44f)
                .fillMaxHeight()
        ) {
            val topUrl = data.collageArtworks.getOrNull(0).orEmpty()
            val bottomUrl = data.collageArtworks.getOrNull(1) ?: topUrl
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF1F232B))
            ) {
                if (topUrl.isNotBlank()) {
                    AsyncImage(
                        model = topUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF161920))
            ) {
                if (bottomUrl.isNotBlank()) {
                    AsyncImage(
                        model = bottomUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    // Tiny top-left disc emblem
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(5.dp)
            .size(12.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.25f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null,
            tint = data.bannerDarkColor.copy(alpha = 0.8f),
            modifier = Modifier.size(8.dp)
        )
    }
}
