package com.sdmusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import coil.compose.AsyncImage
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.model.AnalyticsAlbumStat
import com.sdmusic.app.data.model.AnalyticsArtistStat
import com.sdmusic.app.data.model.AnalyticsDailyBar
import com.sdmusic.app.data.model.AnalyticsLabeledCount
import com.sdmusic.app.data.model.AnalyticsMilestone
import com.sdmusic.app.data.model.AnalyticsQuickFacts
import com.sdmusic.app.data.model.AnalyticsTrackStat
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.QueueTrack

internal val AnalyticsCardBg = Color(0xFF20181A).copy(alpha = 0.78f)

internal const val ANALYTICS_HOLD_TO_PLAY_MS = 2200L

/**
 * Requires pressing and holding within touch slop for [holdDurationMs] (2.2s default)
 * before invoking [onHoldTrigger]. Quick taps do nothing, and dragging beyond touch slop
 * cancels immediately so parent LazyColumn scrolling and child buttons keep working.
 */
internal fun Modifier.pressAndHoldToPlay(
    enabled: Boolean = true,
    holdDurationMs: Long = ANALYTICS_HOLD_TO_PLAY_MS,
    onProgressChanged: (Float) -> Unit = {},
    onHoldTrigger: () -> Unit
): Modifier = composed {
    val currentOnHoldTrigger by rememberUpdatedState(onHoldTrigger)
    val currentOnProgressChanged by rememberUpdatedState(onProgressChanged)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    this.pointerInput(enabled, holdDurationMs) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val touchSlop = viewConfiguration.touchSlop
            val origin = down.position
            var triggered = false
            var active = true
            val holdJob = scope.launch {
                val startMs = withFrameMillis { it }
                while (isActive && active) {
                    val nowMs = withFrameMillis { it }
                    val elapsed = (nowMs - startMs).coerceAtLeast(0L)
                    val fraction = (elapsed.toFloat() / holdDurationMs.toFloat()).coerceIn(0f, 1f)
                    currentOnProgressChanged(fraction)
                    if (elapsed >= holdDurationMs) {
                        triggered = true
                        active = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnProgressChanged(0f)
                        currentOnHoldTrigger()
                        break
                    }
                }
            }
            try {
                while (active) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed || change.isConsumed) {
                        active = false
                    } else {
                        val moved = (change.position - origin).getDistance()
                        if (moved > touchSlop) {
                            active = false
                        } else if (triggered) {
                            change.consume()
                        }
                    }
                }
            } finally {
                active = false
                holdJob.cancel()
                currentOnProgressChanged(0f)
            }
        }
    }
}

@Composable
internal fun QuickFactsGrid(
    facts: AnalyticsQuickFacts,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Quick facts",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(12.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            QuickFactCell(
                label = "Total listened time",
                value = ListeningAnalyticsEngine.formatDurationCompact(facts.totalListenedMs),
                deltaText = facts.totalListenedDeltaPct?.let(::formatSignedPct),
                deltaPositive = (facts.totalListenedDeltaPct ?: 0) >= 0,
                modifier = Modifier.weight(1f)
            )
            QuickFactCell(
                label = "Average per day",
                value = "${facts.averagePerDay} plays",
                deltaText = facts.averagePerDayDeltaPct?.let(::formatSignedPct),
                deltaPositive = (facts.averagePerDayDeltaPct ?: 0) >= 0,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            QuickFactCell(
                label = "Most active day",
                value = if (facts.mostActiveDayPlays > 0) {
                    "${facts.mostActiveDayPlays} plays · ${facts.mostActiveDayLabel}"
                } else "—",
                deltaText = facts.mostActiveDayDelta?.let { if (it >= 0) "+$it" else "$it" },
                deltaPositive = (facts.mostActiveDayDelta ?: 0) >= 0,
                modifier = Modifier.weight(1f)
            )
            QuickFactCell(
                label = "Artists",
                value = facts.uniqueArtists.toString(),
                deltaText = facts.uniqueArtistsDeltaPct?.let(::formatSignedPct),
                deltaPositive = (facts.uniqueArtistsDeltaPct ?: 0) >= 0,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            QuickFactCell(
                label = "Listening sessions",
                value = facts.listeningSessions.toString(),
                deltaText = facts.listeningSessionsDeltaPct?.let(::formatSignedPct),
                deltaPositive = (facts.listeningSessionsDeltaPct ?: 0) >= 0,
                modifier = Modifier.weight(1f)
            )
            QuickFactCell(
                label = "Longest session",
                value = if (facts.longestSessionMs > 0L) {
                    "${ListeningAnalyticsEngine.formatDurationCompact(facts.longestSessionMs)} · ${facts.longestSessionDateLabel}"
                } else "—",
                deltaText = null,
                deltaPositive = true,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuickFactCell(
    label: String,
    value: String,
    deltaText: String?,
    deltaPositive: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = Color.White.copy(alpha = 0.62f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = value,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (deltaText != null) {
                Text(
                    text = deltaText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (deltaPositive) AnalyticsMint else AnalyticsCoral,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
internal fun MilestonesSection(
    yearLabel: Int,
    milestones: List<AnalyticsMilestone>,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Milestones in $yearLabel",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(12.dp))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isNarrow = maxWidth < 320.dp
            val cardHPad = if (isNarrow) 8.dp else 11.dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 6.dp else 8.dp)
            ) {
                milestones.forEach { milestone ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 122.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(AnalyticsCardBg)
                            .padding(horizontal = cardHPad, vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = milestone.displayedMilestone.toString(),
                                    fontSize = if (isNarrow) 17.sp else 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = milestone.unitLabel,
                                    fontSize = if (isNarrow) 10.sp else 11.sp,
                                    lineHeight = 14.sp,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Column {
                                Text(
                                    text = milestone.achievedDateLabel ?: "In progress",
                                    fontSize = 10.sp,
                                    color = Color.White.copy(alpha = 0.48f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            Spacer(Modifier.height(5.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.5.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(milestone.progressFraction.coerceIn(0.05f, 1f))
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.80f))
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Next ${milestone.nextTarget}",
                                fontSize = 10.sp,
                                color = Color.White.copy(alpha = 0.52f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
internal fun RecentlyPlayedAnalyticsRow(
    event: ListeningEvent,
    isOffline: Boolean,
    onHoldPlay: () -> Unit,
    onOpenMenu: () -> Unit
) {
    var holdProgress by remember(event.id) { mutableFloatStateOf(0f) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .pressAndHoldToPlay(
                onProgressChanged = { holdProgress = it },
                onHoldTrigger = onHoldPlay
            )
            .drawWithContent {
                drawContent()
                if (holdProgress > 0.01f) {
                    drawRect(color = Color.White.copy(alpha = 0.08f * holdProgress))
                    val barHeight = 2.5.dp.toPx()
                    drawRect(
                        color = AnalyticsSky,
                        topLeft = Offset(0f, size.height - barHeight),
                        size = Size(size.width * holdProgress, barHeight)
                    )
                }
            }
            .padding(vertical = 5.dp)
            .testTag("analytics_recent_row_${event.videoId}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnalyticsArtworkBox(
            url = event.thumbnail,
            contentDescription = event.title,
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(7.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = event.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isOffline) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Downloaded",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = event.artist,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = ListeningAnalyticsEngine.formatEventTimestamp(event.timestampMs),
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.56f),
            maxLines = 1,
            softWrap = false
        )
        IconButton(onClick = onOpenMenu) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "More options for ${event.title}",
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
internal fun TopArtistsBentoSection(
    artists: List<AnalyticsArtistStat>,
    expanded: Boolean,
    onToggleMore: () -> Unit,
    onArtistClick: (AnalyticsArtistStat) -> Unit
) {
    val visible = if (expanded) artists.take(12) else artists.take(5)
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeaderWithMore(
            title = "Your top artists",
            showMore = artists.size > 5,
            expanded = expanded,
            onToggleMore = onToggleMore,
            testTag = "analytics_top_artists_more"
        )
        Spacer(Modifier.height(10.dp))

        if (visible.isEmpty()) {
            EmptyAnalyticsHint("Play a few songs to see your top artists.")
            return@Column
        }

        val hero = visible.first()
        ArtistImageCard(
            artist = hero,
            onClick = { onArtistClick(hero) },
            modifier = Modifier
                .fillMaxWidth()
                .height(172.dp)
                .clip(RoundedCornerShape(14.dp))
        )

        val gridItems = visible.drop(1)
        if (gridItems.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            gridItems.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    pair.forEach { artist ->
                        ArtistImageCard(
                            artist = artist,
                            onClick = { onArtistClick(artist) },
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1.0f)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun ArtistImageCard(
    artist: AnalyticsArtistStat,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(Color(0xFF1F2429))
            .clickable(onClick = onClick)
    ) {
        if (artist.thumbnail.isNotBlank()) {
            AsyncImage(
                model = artist.thumbnail,
                contentDescription = artist.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = artist.name,
                tint = Color.White.copy(alpha = 0.28f),
                modifier = Modifier
                    .size(48.dp)
                    .align(Alignment.Center)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.52f to Color.Black.copy(alpha = 0.20f),
                        1.0f to Color.Black.copy(alpha = 0.80f)
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            Text(
                text = artist.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${artist.plays} ${if (artist.plays == 1) "play" else "plays"}",
                fontSize = 11.5.sp,
                color = Color.White.copy(alpha = 0.80f)
            )
        }
    }
}

@Composable
internal fun TopAlbumsSection(
    albums: List<AnalyticsAlbumStat>,
    expanded: Boolean,
    onToggleMore: () -> Unit,
    onAlbumClick: (AnalyticsAlbumStat) -> Unit
) {
    val visible = if (expanded) albums.take(8) else albums.take(1)
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeaderWithMore(
            title = "Your top albums",
            showMore = albums.size > 1,
            expanded = expanded,
            onToggleMore = onToggleMore,
            testTag = "analytics_top_albums_more"
        )
        Spacer(Modifier.height(10.dp))

        if (visible.isEmpty()) {
            EmptyAnalyticsHint("Albums appear when played tracks include album information.")
            return@Column
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            visible.forEach { album ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(152.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1D1719))
                        .clickable { onAlbumClick(album) }
                ) {
                    if (album.thumbnail.isNotBlank()) {
                        AsyncImage(
                            model = album.thumbnail,
                            contentDescription = album.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Black.copy(alpha = 0.15f),
                                    0.45f to Color.Black.copy(alpha = 0.40f),
                                    1.0f to Color.Black.copy(alpha = 0.88f)
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(14.dp)
                    ) {
                        Text(
                            text = album.name,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (album.artistsLabel.isNotBlank()) {
                            Text(
                                text = album.artistsLabel,
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${album.plays} ${if (album.plays == 1) "play" else "plays"}",
                            fontSize = 11.5.sp,
                            color = Color.White.copy(alpha = 0.72f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TopTracksAnalyticsSection(
    tracks: List<AnalyticsTrackStat>,
    expanded: Boolean,
    onToggleMore: () -> Unit,
    onPlayTrack: (QueueTrack) -> Unit,
    onOpenMenu: (QueueTrack) -> Unit
) {
    val visible = if (expanded) tracks.take(15) else tracks.take(5)
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeaderWithMore(
            title = "Your top tracks",
            showMore = tracks.size > 5,
            expanded = expanded,
            onToggleMore = onToggleMore,
            testTag = "analytics_top_tracks_more"
        )
        Spacer(Modifier.height(8.dp))

        if (visible.isEmpty()) {
            EmptyAnalyticsHint("No tracks recorded in this period yet.")
            return@Column
        }

        visible.forEach { stat ->
            var holdProgress by remember(stat.track.videoId) { mutableFloatStateOf(0f) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .pressAndHoldToPlay(
                        onProgressChanged = { holdProgress = it },
                        onHoldTrigger = { onPlayTrack(stat.track) }
                    )
                    .drawWithContent {
                        drawContent()
                        if (holdProgress > 0.01f) {
                            drawRect(color = Color.White.copy(alpha = 0.08f * holdProgress))
                            val barHeight = 2.5.dp.toPx()
                            drawRect(
                                color = AnalyticsSky,
                                topLeft = Offset(0f, size.height - barHeight),
                                size = Size(size.width * holdProgress, barHeight)
                            )
                        }
                    }
                    .padding(vertical = 5.dp)
                    .testTag("analytics_top_track_row_${stat.track.videoId}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnalyticsArtworkBox(
                    url = stat.track.thumbnail,
                    contentDescription = stat.track.title,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(7.dp))
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stat.track.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stat.track.artist,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${stat.plays} ${if (stat.plays == 1) "play" else "plays"}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Text(
                        text = ListeningAnalyticsEngine.formatMinutesLabel(stat.listenedMs),
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.56f)
                    )
                }
                IconButton(onClick = { onOpenMenu(stat.track) }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "More options for ${stat.track.title}",
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun HorizontalDistributionSection(
    title: String,
    items: List<AnalyticsLabeledCount>,
    caption: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(10.dp))

        if (items.isEmpty()) {
            EmptyAnalyticsHint(caption)
            return@Column
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEachIndexed { idx, item ->
                val barColor = if (idx == 0) AnalyticsSky else Color(0xFF7CA7C9).copy(
                    alpha = (0.95f - idx * 0.14f).coerceAtLeast(0.45f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = item.label,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(min = 64.dp, max = 96.dp).fillMaxWidth(0.30f)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(14.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(item.fraction.coerceIn(0.06f, 1f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(barColor)
                        )
                    }
                    Text(
                        text = item.count.toString(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.widthIn(min = 24.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = caption,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = Color.White.copy(alpha = 0.50f)
        )
    }
}

@Composable
internal fun DateRangeBarsSection(
    bars: List<AnalyticsDailyBar>,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Date range",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(10.dp))

        if (bars.isEmpty()) {
            EmptyAnalyticsHint("Daily listening counts appear here as you play songs.")
            return@Column
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            bars.forEach { bar ->
                val fillFraction = if (bar.plays <= 0) 0f else bar.fraction.coerceIn(0.07f, 1f)
                val showLabelInside = fillFraction >= 0.34f
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = bar.label,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(min = 58.dp, max = 86.dp).fillMaxWidth(0.28f)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(22.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f)),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (fillFraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fillFraction)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(AnalyticsSky),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (showLabelInside) {
                                    Text(
                                        text = "${bar.plays} ${if (bar.plays == 1) "play" else "plays"}",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF0A1926),
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 9.dp)
                                    )
                                }
                            }
                        }
                        if (!showLabelInside && bar.plays > 0) {
                            Text(
                                text = "${bar.plays} ${if (bar.plays == 1) "play" else "plays"}",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                modifier = Modifier.padding(start = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SectionHeaderWithMore(
    title: String,
    showMore: Boolean,
    expanded: Boolean,
    onToggleMore: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        if (showMore) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleMore)
                    .padding(horizontal = 8.dp)
                    .testTag(testTag),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (expanded) "Less" else "More",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.74f)
                )
            }
        }
    }
}

@Composable
internal fun AnalyticsArtworkBox(
    url: String,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(Color(0xFF282022)),
        contentAlignment = Alignment.Center
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = contentDescription,
                tint = Color.White.copy(alpha = 0.35f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
internal fun EmptyAnalyticsHint(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = Color.White.copy(alpha = 0.55f)
    )
}

internal fun formatSignedPct(value: Int): String =
    if (value >= 0) "+$value%" else "$value%"
