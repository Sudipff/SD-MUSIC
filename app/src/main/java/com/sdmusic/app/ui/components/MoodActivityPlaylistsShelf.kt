package com.sdmusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.data.personalization.CuratedMoodPlaylist
import com.sdmusic.app.data.personalization.MoodActivityPlaylists

@Composable
fun MoodActivityPlaylistsShelf(
    hPad: Dp,
    titleFontSize: TextUnit = 22.sp,
    playlists: List<CuratedMoodPlaylist> = MoodActivityPlaylists.ALL,
    onSelectPlaylist: (CuratedMoodPlaylist) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("mood_activity_playlists_shelf"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Mood & Activity",
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = titleFontSize),
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = hPad)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = hPad),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.testTag("mood_activity_playlists_row")
        ) {
            items(playlists, key = { it.id }) { playlist ->
                MoodActivityPlaylistCard(
                    playlist = playlist,
                    onClick = { onSelectPlaylist(playlist) }
                )
            }
        }
    }
}

@Composable
private fun MoodActivityPlaylistCard(
    playlist: CuratedMoodPlaylist,
    onClick: () -> Unit
) {
    val startColor = Color(playlist.gradientStartHex)
    val endColor = Color(playlist.gradientEndHex)
    val icon = moodPlaylistIcon(playlist.iconKey)

    Box(
        modifier = Modifier
            .width(156.dp)
            .height(104.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(startColor, endColor)
                )
            )
            .clickable(onClick = onClick)
            .padding(12.dp)
            .testTag("mood_playlist_card_${playlist.id}")
    ) {
        // Subtle ambient highlight disc
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
        ) {
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = playlist.subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = Color.White.copy(alpha = 0.88f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 13.sp
            )
        }
    }
}

private fun moodPlaylistIcon(iconKey: String): ImageVector = when (iconKey) {
    "fitness" -> Icons.Rounded.FitnessCenter
    "focus" -> Icons.Rounded.CenterFocusStrong
    "night" -> Icons.Rounded.DirectionsCar
    "headphones" -> Icons.Rounded.Headphones
    "party" -> Icons.Rounded.Celebration
    "sunny" -> Icons.Rounded.WbSunny
    "favorite" -> Icons.Rounded.Favorite
    "rain" -> Icons.Rounded.Cloud
    else -> Icons.Rounded.AutoAwesome
}
