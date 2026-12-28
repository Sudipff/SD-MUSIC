package com.sdmusic.app.data.firestore

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.QueueTrack

@Keep
@IgnoreExtraProperties
data class LikedTrackDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val videoId: String = "",
    val title: String = "",
    val artist: String = "",
    val thumbnail: String = "",
    val duration: String? = null,
    val durationSeconds: Long? = null,
    val albumName: String? = null,
    val albumBrowseId: String? = null,
    val artistBrowseId: String? = null,
    val likedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toQueueTrack(): QueueTrack? {
        val resolvedId = videoId.ifBlank { id }.trim()
        if (resolvedId.isEmpty()) return null
        val resolvedArtist = artist.trim().ifBlank { "Unknown Artist" }
        val resolvedArtistId = artistBrowseId?.trim()?.takeIf { it.isNotBlank() }
        val resolvedAlbum = albumName?.trim()?.takeIf { it.isNotBlank() }
        val resolvedAlbumId = albumBrowseId?.trim()?.takeIf { it.isNotBlank() }
        return QueueTrack(
            videoId = resolvedId,
            title = title.trim().ifBlank { "Untitled" },
            artist = resolvedArtist,
            artists = listOf(MusicArtistRef(name = resolvedArtist, browseId = resolvedArtistId)),
            album = if (resolvedAlbum != null) MusicAlbumRef(resolvedAlbum, resolvedAlbumId) else null,
            thumbnail = thumbnail.trim(),
            duration = duration?.trim()?.takeIf { it.isNotBlank() },
            durationSeconds = durationSeconds?.takeIf { it > 0L }?.toInt()
        )
    }

    companion object {
        private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")

        fun isValidDocId(id: String): Boolean =
            id.length in 1..128 && VALID_ID_REGEX.matches(id)

        @Suppress("UNCHECKED_CAST")
        fun toCreateMap(userId: String, track: QueueTrack, likedAtMs: Long): Map<String, Any> {
            val cleanTitle = track.title.trim().ifBlank { "Untitled" }.take(300)
            val cleanArtist = track.artist.trim().ifBlank { "Unknown Artist" }.take(300)
            val cleanThumbnail = FirestoreTrackMapHelper.sanitizeHttpsUrl(track.thumbnail, 1000)
            val cleanDuration = track.duration?.trim()?.takeIf { it.isNotBlank() }?.take(32)
            val cleanDurationSec = track.durationSeconds?.takeIf { it in 0..86400 }?.toLong()
            val cleanAlbumName = track.album?.name?.trim()?.takeIf { it.isNotBlank() }?.take(200)
            val cleanAlbumBrowseId = track.album?.browseId?.trim()?.takeIf { it.isNotBlank() }?.take(128)
            val cleanArtistBrowseId = track.artists.firstOrNull()?.browseId?.trim()?.takeIf { it.isNotBlank() }?.take(128)

            return mapOf(
                "userId" to userId,
                "videoId" to track.videoId,
                "title" to cleanTitle,
                "artist" to cleanArtist,
                "thumbnail" to cleanThumbnail,
                "duration" to cleanDuration,
                "durationSeconds" to cleanDurationSec,
                "albumName" to cleanAlbumName,
                "albumBrowseId" to cleanAlbumBrowseId,
                "artistBrowseId" to cleanArtistBrowseId,
                "likedAtMs" to likedAtMs.coerceAtLeast(0L),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>
        }

        @Suppress("UNCHECKED_CAST")
        fun toUpdateMap(track: QueueTrack, likedAtMs: Long): Map<String, Any> {
            val cleanTitle = track.title.trim().ifBlank { "Untitled" }.take(300)
            val cleanArtist = track.artist.trim().ifBlank { "Unknown Artist" }.take(300)
            val cleanThumbnail = FirestoreTrackMapHelper.sanitizeHttpsUrl(track.thumbnail, 1000)
            val cleanDuration = track.duration?.trim()?.takeIf { it.isNotBlank() }?.take(32)
            val cleanDurationSec = track.durationSeconds?.takeIf { it in 0..86400 }?.toLong()
            val cleanAlbumName = track.album?.name?.trim()?.takeIf { it.isNotBlank() }?.take(200)
            val cleanAlbumBrowseId = track.album?.browseId?.trim()?.takeIf { it.isNotBlank() }?.take(128)
            val cleanArtistBrowseId = track.artists.firstOrNull()?.browseId?.trim()?.takeIf { it.isNotBlank() }?.take(128)

            return mapOf(
                "title" to cleanTitle,
                "artist" to cleanArtist,
                "thumbnail" to cleanThumbnail,
                "duration" to cleanDuration,
                "durationSeconds" to cleanDurationSec,
                "albumName" to cleanAlbumName,
                "albumBrowseId" to cleanAlbumBrowseId,
                "artistBrowseId" to cleanArtistBrowseId,
                "likedAtMs" to likedAtMs.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>
        }
    }
}
