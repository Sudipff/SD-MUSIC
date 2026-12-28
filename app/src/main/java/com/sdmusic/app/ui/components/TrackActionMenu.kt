package com.sdmusic.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.sdmusic.app.data.model.MusicSearchItem

@Composable
fun TrackOverflowMenuButton(
    item: MusicSearchItem,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onOpenArtist: ((String, String?) -> Unit)? = null,
    onOpenAlbum: ((String, String?) -> Unit)? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    var expanded by remember { mutableStateOf(false) }

    IconButton(
        onClick = { expanded = true },
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("track_overflow_menu_${item.videoId ?: item.title}")
    ) {
        Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = "More options for ${item.title}",
            tint = iconTint
        )
        if (expanded) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Play now") },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = {
                        expanded = false
                        onPlayNow()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Play next") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null) },
                    onClick = {
                        expanded = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                    onClick = {
                        expanded = false
                        onAddToQueue()
                    }
                )
                if (onAddToPlaylist != null) {
                    DropdownMenuItem(
                        text = { Text("Add to Playlist") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                        onClick = {
                            expanded = false
                            onAddToPlaylist()
                        },
                        modifier = Modifier.testTag("track_menu_add_to_playlist")
                    )
                }
                val artistRef = item.artists.firstOrNull { !it.browseId.isNullOrBlank() }
                val artistBrowseId = artistRef?.browseId?.takeIf { it.isNotBlank() }
                if (artistRef != null && artistBrowseId != null && onOpenArtist != null) {
                    DropdownMenuItem(
                        text = { Text("Go to artist") },
                        leadingIcon = { Icon(Icons.Rounded.Person, null) },
                        onClick = {
                            expanded = false
                            onOpenArtist(artistBrowseId, artistRef.name)
                        }
                    )
                }
                val albumBrowseId = item.album?.browseId
                if (!albumBrowseId.isNullOrBlank() && onOpenAlbum != null) {
                    DropdownMenuItem(
                        text = { Text("Go to album") },
                        leadingIcon = { Icon(Icons.Rounded.Album, null) },
                        onClick = {
                            expanded = false
                            onOpenAlbum(albumBrowseId, item.album.name)
                        }
                    )
                }
            }
        }
    }
}
