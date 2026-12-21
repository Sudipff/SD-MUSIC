package com.sdmusic.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.data.model.*
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.isSdDarkTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrackMetadataCard(
    metadata: MusicTrackMetadataResponse?,
    loading: Boolean,
    contextLabel: String = "Track Info",
    activeVideoId: String?,
    isPlaying: Boolean,
    streamQualityLabel: String?,
    onPlayTrack: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onQueueTrack: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit,
    onOpenLyrics: (() -> Unit)? = null,
    glassStyle: Boolean = false,
    excludedVideoIds: Set<String> = emptySet()
) {
    val metaStateKey = when {
        loading && metadata == null -> 0
        metadata != null -> 1
        else -> 2
    }
    AnimatedContent(
        targetState = metaStateKey,
        transitionSpec = { SdMotion.contentCrossfade() },
        label = "track_metadata_state"
    ) { state ->
        if (state == 0) {
            MetadataCardLoadingPlaceholder(glassStyle = glassStyle)
            return@AnimatedContent
        }
        if (state == 2) return@AnimatedContent
    val data = metadata ?: return@AnimatedContent
    val track = data.track
    val isCurrent = activeVideoId != null && activeVideoId == track.videoId
    if (track.videoId in excludedVideoIds && !isCurrent) return@AnimatedContent
    val visibleRelated = remember(data.relatedTracks, excludedVideoIds) {
        if (excludedVideoIds.isEmpty()) data.relatedTracks
        else data.relatedTracks.filter { it.videoId == null || it.videoId !in excludedVideoIds }
    }

    val trackItem = remember(track) {
        MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = track.videoId,
            title = track.title,
            subtitle = track.subtitle,
            artists = track.artists,
            album = track.album,
            duration = track.duration,
            durationSeconds = track.durationSeconds,
            thumbnail = track.thumbnail,
            year = track.releaseYear,
            views = track.views
        )
    }

    val isDark = isSdDarkTheme()
    val cardContainerColor = if (glassStyle) {
        MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.36f else 0.56f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardBorderColor = if (glassStyle) {
        Color.White.copy(alpha = if (isDark) 0.24f else 0.78f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cardContainerColor),
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isCompact = maxWidth < 340.dp
            val cardPadding = if (isCompact) 8.dp else 10.dp
            val artSize = if (isCompact) 56.dp else 64.dp

        Column(
            modifier = Modifier.padding(cardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radio,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = contextLabel.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (track.lyricsAvailable && onOpenLyrics != null) {
                    TextButton(
                        onClick = onOpenLyrics,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Lyrics, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Lyrics",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(artSize)
                        .clickable { onPlayTrack(trackItem, listOf(trackItem) + visibleRelated) }
                ) {
                    ArtworkImage(
                        url = track.thumbnail,
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        shape = ArtworkShape.ROUNDED,
                        decodeSizePx = 192,
                        fallbackUrl = track.videoId.takeIf { it.isNotBlank() }?.let {
                            "https://i.ytimg.com/vi/$it/hqdefault.jpg"
                        }
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val primaryArtist = track.artists.firstOrNull()
                    if (primaryArtist?.browseId != null) {
                        Text(
                            text = track.artists.displayNames(track.subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                onOpenArtist(primaryArtist.browseId, primaryArtist.name)
                            }
                        )
                    } else {
                        Text(
                            text = track.artists.displayNames(track.subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val albumRef = track.album ?: data.album?.let { MusicAlbumRef(it.title, it.browseId) }
                    if (albumRef != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.clickable(enabled = !albumRef.browseId.isNullOrBlank()) {
                                albumRef.browseId?.let { onOpenAlbum(it, albumRef.name) }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = albumRef.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricItem(
                    label = "Duration",
                    value = track.duration ?: "Full track",
                    modifier = Modifier.weight(1f)
                )
                MetricItem(
                    label = "Release",
                    value = track.releaseYear ?: data.album?.year ?: "Single",
                    modifier = Modifier.weight(1f)
                )
                MetricItem(
                    label = if (streamQualityLabel != null) "Audio" else "Plays",
                    value = streamQualityLabel ?: track.views ?: if (track.lyricsAvailable) "Lyrics ready" else "Verified",
                    modifier = Modifier.weight(1f)
                )
            }

            if (visibleRelated.isNotEmpty()) {
                Text(
                    text = "UP NEXT RADIO",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (glassStyle) {
                        if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.48f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        visibleRelated.take(3).forEachIndexed { idx, rel ->
                            val isRelCurrent = activeVideoId != null && rel.videoId == activeVideoId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPlayTrack(rel, visibleRelated) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ArtworkImage(
                                    url = rel.thumbnail,
                                    contentDescription = rel.title,
                                    decodeSizePx = 128,
                                    modifier = Modifier.size(38.dp),
                                    fallbackUrl = rel.videoId?.takeIf { it.isNotBlank() }?.let {
                                        "https://i.ytimg.com/vi/$it/hqdefault.jpg"
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rel.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isRelCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            rel.artists.displayNames(rel.subtitle).takeIf { it.isNotBlank() },
                                            rel.duration
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (idx < minOf(2, visibleRelated.lastIndex)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                            }
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onPlayTrack(trackItem, listOf(trackItem) + visibleRelated) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = if (isCurrent && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isCurrent && isPlaying) "Pause track" else "Play track",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = { onQueueTrack(trackItem) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Queue",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                val albumBrowse = data.album?.browseId ?: track.album?.browseId
                if (!albumBrowse.isNullOrBlank()) {
                    TextButton(
                        onClick = { onOpenAlbum(albumBrowse, data.album?.title ?: track.album?.name) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "Album",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtistMetadataCard(
    metadata: MusicTrackMetadataResponse?,
    loading: Boolean,
    activeVideoId: String?,
    onPlayTrack: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit,
    glassStyle: Boolean = false,
    excludedVideoIds: Set<String> = emptySet()
) {
    if (loading && metadata == null) {
        MetadataCardLoadingPlaceholder(glassStyle = glassStyle)
        return
    }
    val data = metadata ?: return
    val artist = data.artist ?: return
    val visibleTopSongs = remember(artist.topSongs, excludedVideoIds) {
        if (excludedVideoIds.isEmpty()) artist.topSongs
        else artist.topSongs.filter { it.videoId == null || it.videoId !in excludedVideoIds }
    }
    var bioExpanded by remember(artist.browseId) { mutableStateOf(false) }
    val isDark = isSdDarkTheme()
    val cardContainerColor = if (glassStyle) {
        MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.36f else 0.56f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardBorderColor = if (glassStyle) {
        Color.White.copy(alpha = if (isDark) 0.24f else 0.78f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cardContainerColor),
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isCompact = maxWidth < 340.dp
            val cardPadding = if (isCompact) 8.dp else 10.dp
            val avatarSize = if (isCompact) 52.dp else 60.dp
            val releaseWidth = if (isCompact) 94.dp else 104.dp

        Column(
            modifier = Modifier.padding(cardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "ARTIST INFO",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = { onOpenArtist(artist.browseId, artist.name) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = "Full profile",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(16.dp))
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.clickable { onOpenArtist(artist.browseId, artist.name) }
            ) {
                ArtworkImage(
                    url = artist.thumbnail,
                    contentDescription = artist.name,
                    modifier = Modifier.size(avatarSize),
                    shape = ArtworkShape.CIRCLE,
                    decodeSizePx = 192
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = artist.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val summary = listOfNotNull(
                        artist.subscribers,
                        if (artist.albums.isNotEmpty()) "${artist.albums.size} albums" else null,
                        if (artist.singles.isNotEmpty()) "${artist.singles.size} singles" else null
                    ).joinToString(" · ").ifEmpty { "Verified Artist" }
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val bio = artist.description?.trim().orEmpty()
            if (bio.isNotEmpty()) {
                val isLong = bio.length > 155
                Column(
                    modifier = Modifier.animateContentSize(SdMotion.intSizeSpring()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (!bioExpanded && isLong) "${bio.take(152).trimEnd()}..." else bio,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isLong) {
                        Text(
                            text = if (bioExpanded) "Show less" else "Read more",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { bioExpanded = !bioExpanded }
                        )
                    }
                }
            }

            if (visibleTopSongs.isNotEmpty()) {
                Text(
                    text = "POPULAR BY ${artist.name.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        visibleTopSongs.take(3).forEachIndexed { idx, song ->
                            val isSongCurrent = activeVideoId != null && song.videoId == activeVideoId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPlayTrack(song, visibleTopSongs) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(16.dp)
                                )
                                ArtworkImage(
                                    url = song.thumbnail,
                                    contentDescription = song.title,
                                    decodeSizePx = 128,
                                    modifier = Modifier.size(38.dp),
                                    fallbackUrl = song.videoId?.takeIf { it.isNotBlank() }?.let {
                                        "https://i.ytimg.com/vi/$it/hqdefault.jpg"
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSongCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = listOfNotNull(song.album?.name, song.views ?: song.duration)
                                            .joinToString(" · ")
                                            .ifEmpty { artist.name },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (idx < minOf(2, visibleTopSongs.lastIndex)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                            }
                        }
                    }
                }
            }

            val releases = remember(artist.albums, artist.singles) {
                (artist.albums + artist.singles).take(6)
            }
            if (releases.isNotEmpty()) {
                Text(
                    text = "RELEASES",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(
                        items = releases,
                        key = { idx, it -> "meta_rel_${it.browseId ?: it.title}_$idx" },
                        contentType = { _, _ -> "release_thumb" }
                    ) { _, rel ->
                        Column(
                            modifier = Modifier
                                .width(releaseWidth)
                                .clickable(enabled = !rel.browseId.isNullOrBlank()) {
                                    rel.browseId?.let { onOpenAlbum(it, rel.title) }
                                }
                        ) {
                            ArtworkImage(
                                url = rel.thumbnail,
                                contentDescription = rel.title,
                                modifier = Modifier.size(releaseWidth),
                                shape = ArtworkShape.ROUNDED,
                                decodeSizePx = 256
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = rel.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = rel.year ?: rel.subtitle.ifEmpty { "Release" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (visibleTopSongs.isNotEmpty()) {
                    Button(
                        onClick = { onPlayTrack(visibleTopSongs.first(), visibleTopSongs) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Play top songs",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedButton(
                    onClick = { onOpenArtist(artist.browseId, artist.name) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Person, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Explore artist",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun MetricItem(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(end = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MetadataCardLoadingPlaceholder(glassStyle: Boolean = false) {
    ShimmerMetadataCardSkeleton(glassStyle = glassStyle)
}
