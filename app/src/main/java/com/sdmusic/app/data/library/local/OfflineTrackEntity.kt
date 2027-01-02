package com.sdmusic.app.data.library.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent SQLite record for a downloaded or auto-saved offline track stored inside
 * app-private `filesDir` (never `cacheDir`), so Speed Boost / cleaner apps cannot wipe
 * the download index or files.
 */
@Entity(tableName = "offline_tracks")
data class OfflineTrackEntity(
    @PrimaryKey
    @ColumnInfo(name = "video_id")
    val videoId: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "artist")
    val artist: String,

    @ColumnInfo(name = "thumbnail")
    val thumbnail: String,

    @ColumnInfo(name = "duration")
    val duration: String?,

    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Int?,

    @ColumnInfo(name = "album_name")
    val albumName: String?,

    @ColumnInfo(name = "album_browse_id")
    val albumBrowseId: String?,

    @ColumnInfo(name = "artists_json")
    val artistsJson: String,

    @ColumnInfo(name = "local_path")
    val localPath: String,

    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,

    @ColumnInfo(name = "downloaded_at_ms")
    val downloadedAtMs: Long,

    @ColumnInfo(name = "is_manual_download")
    val isManualDownload: Boolean
)

fun OfflineTrack.toEntity(isManualDownload: Boolean): OfflineTrackEntity {
    val artistsArray = JSONArray().apply {
        track.artists.forEach { artistRef ->
            put(
                JSONObject()
                    .put("name", artistRef.name)
                    .put("browseId", artistRef.browseId ?: "")
            )
        }
    }
    return OfflineTrackEntity(
        videoId = track.videoId,
        title = track.title,
        artist = track.artist,
        thumbnail = track.thumbnail,
        duration = track.duration,
        durationSeconds = track.durationSeconds,
        albumName = track.album?.name,
        albumBrowseId = track.album?.browseId,
        artistsJson = artistsArray.toString(),
        localPath = localPath,
        sizeBytes = sizeBytes,
        downloadedAtMs = downloadedAtMs,
        isManualDownload = isManualDownload
    )
}

fun OfflineTrackEntity.toOfflineTrack(resolvedPath: String = localPath, resolvedSizeBytes: Long = sizeBytes): OfflineTrack {
    val artists = runCatching {
        val arr = JSONArray(artistsJson)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isNotEmpty()) {
                    add(
                        MusicArtistRef(
                            name = name,
                            browseId = obj.optString("browseId").trim().ifBlank { null }
                        )
                    )
                }
            }
        }
    }.getOrDefault(emptyList())

    val album = albumName?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
        MusicAlbumRef(
            name = name,
            browseId = albumBrowseId?.trim()?.ifBlank { null }
        )
    }

    return OfflineTrack(
        track = QueueTrack(
            videoId = videoId,
            title = title,
            artist = artist,
            thumbnail = thumbnail,
            duration = duration?.takeIf { it.isNotBlank() },
            durationSeconds = durationSeconds?.takeIf { it > 0 },
            artists = artists,
            album = album
        ),
        localPath = resolvedPath,
        sizeBytes = resolvedSizeBytes,
        downloadedAtMs = downloadedAtMs
    )
}
