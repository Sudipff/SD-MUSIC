package com.sdmusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Suppress("UNUSED_PARAMETER")
fun Modifier.activeTrackHighlight(
    isActive: Boolean,
    shape: Shape = RoundedCornerShape(14.dp)
): Modifier = this

@Suppress("UNUSED_PARAMETER")
fun Modifier.activePlaylistHighlight(
    isActive: Boolean,
    shape: Shape = RoundedCornerShape(16.dp)
): Modifier = this

@Composable
fun ActivePlaybackBadge(
    isPlaying: Boolean,
    label: String? = null,
    modifier: Modifier = Modifier
) {
    val badgeText = label ?: if (isPlaying) "PLAYING" else "PAUSED"
    val icon = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.Pause
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = badgeText,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                letterSpacing = 0.5.sp
            ),
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1
        )
    }
}
