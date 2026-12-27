package com.sdmusic.app.data.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.formatDurationSeconds
import java.io.File

/**
 * Scans audio files stored on the device via MediaStore so offline Home mode
 * can display both app-downloaded songs and local phone audio in the same layout.
 */
object DeviceAudioScanner {
    const val VIDEO_ID_PREFIX = "local_media_"
    private const val MIN_AUDIO_DURATION_MS = 5_000L
    private val ALBUM_ART_BASE_URI: Uri = Uri.parse("content://media/external/audio/albumart")

    fun isDeviceAudioId(videoId: String?): Boolean =
        !videoId.isNullOrBlank() && videoId.startsWith(VIDEO_ID_PREFIX)

    fun requiredAudioPermission(sdkInt: Int = Build.VERSION.SDK_INT): String {
        return if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun hasAudioPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            requiredAudioPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun scanDeviceAudioTracks(
        context: Context,
        existingOfflineTracks: List<OfflineTrack> = emptyList()
    ): List<OfflineTrack> {
        if (!hasAudioPermission(context)) return emptyList()
        return runCatching {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_MODIFIED,
                MediaStore.Audio.Media.IS_RINGTONE,
                MediaStore.Audio.Media.IS_NOTIFICATION,
                MediaStore.Audio.Media.IS_ALARM
            )
            val sortOrder = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
            val selection = "${MediaStore.Audio.Media.DURATION} >= ?"
            val selectionArgs = arrayOf(MIN_AUDIO_DURATION_MS.toString())

            val cursor = context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            ) ?: return emptyList()

            cursor.use { c ->
                readTracksFromCursor(c, existingOfflineTracks)
            }
        }.getOrDefault(emptyList())
    }

    internal fun readTracksFromCursor(
        cursor: Cursor,
        existingOfflineTracks: List<OfflineTrack> = emptyList()
    ): List<OfflineTrack> {
        val idIdx = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
        if (idIdx < 0) return emptyList()
        val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
        val displayNameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
        val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
        val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
        val albumIdIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
        val durationIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
        val sizeIdx = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
        val dateModifiedIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
        val ringtoneIdx = cursor.getColumnIndex(MediaStore.Audio.Media.IS_RINGTONE)
        val notificationIdx = cursor.getColumnIndex(MediaStore.Audio.Media.IS_NOTIFICATION)
        val alarmIdx = cursor.getColumnIndex(MediaStore.Audio.Media.IS_ALARM)

        val existingIds = existingOfflineTracks.mapTo(mutableSetOf()) { it.track.videoId }
        val existingPaths = existingOfflineTracks.mapTo(mutableSetOf()) { it.localPath.trim().lowercase() }
        val existingTitleDur = existingOfflineTracks.mapNotNullTo(mutableSetOf()) { offline ->
            val cleanTitle = offline.track.title.trim().lowercase()
            val dur = offline.track.durationSeconds ?: 0
            if (cleanTitle.isNotEmpty() && dur > 0) cleanTitle to dur else null
        }

        val results = mutableListOf<OfflineTrack>()
        val seenIds = mutableSetOf<String>()
        while (cursor.moveToNext()) {
            val isRingtone = ringtoneIdx >= 0 && cursor.getInt(ringtoneIdx) != 0
            val isNotification = notificationIdx >= 0 && cursor.getInt(notificationIdx) != 0
            val isAlarm = alarmIdx >= 0 && cursor.getInt(alarmIdx) != 0
            if (isRingtone || isNotification || isAlarm) continue

            val mediaId = cursor.getLong(idIdx)
            val videoId = "$VIDEO_ID_PREFIX$mediaId"
            if (videoId in existingIds || !seenIds.add(videoId)) continue

            val contentUri = ContentUris.withAppendedId(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                mediaId
            ).toString()
            if (contentUri.lowercase() in existingPaths) continue

            val durationMs = if (durationIdx >= 0) cursor.getLong(durationIdx).coerceAtLeast(0L) else 0L
            if (durationMs < MIN_AUDIO_DURATION_MS) continue
            val durationSec = (durationMs / 1000L).toInt()

            val rawTitle = if (titleIdx >= 0) cursor.getString(titleIdx)?.trim().orEmpty() else ""
            val fallbackName = if (displayNameIdx >= 0) {
                cursor.getString(displayNameIdx)?.trim().orEmpty().substringBeforeLast('.')
            } else {
                ""
            }
            val title = rawTitle.ifBlank { fallbackName }.ifBlank { "Audio track" }

            val normalizedTitle = title.lowercase()
            if (durationSec > 0 && existingTitleDur.any { (t, d) ->
                    t == normalizedTitle && kotlin.math.abs(d - durationSec) <= 2
                }
            ) {
                continue
            }

            val rawArtist = if (artistIdx >= 0) cursor.getString(artistIdx)?.trim().orEmpty() else ""
            val artist = if (rawArtist.isBlank() || rawArtist.equals("<unknown>", ignoreCase = true)) {
                "Device audio"
            } else {
                rawArtist
            }
            val rawAlbum = if (albumIdx >= 0) cursor.getString(albumIdx)?.trim().orEmpty() else ""
            val album = rawAlbum.takeUnless { it.isBlank() || it.equals("<unknown>", ignoreCase = true) }
            val albumId = if (albumIdIdx >= 0) cursor.getLong(albumIdIdx) else -1L
            val artUri = if (albumId > 0L) {
                ContentUris.withAppendedId(ALBUM_ART_BASE_URI, albumId).toString()
            } else {
                ""
            }
            val sizeBytes = if (sizeIdx >= 0) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L
            val dateModifiedSec = if (dateModifiedIdx >= 0) cursor.getLong(dateModifiedIdx).coerceAtLeast(0L) else 0L

            results.add(
                OfflineTrack(
                    track = QueueTrack(
                        videoId = videoId,
                        title = title,
                        artist = artist,
                        artists = listOf(MusicArtistRef(name = artist)),
                        album = album?.let { MusicAlbumRef(name = it) },
                        thumbnail = artUri,
                        duration = formatDurationSeconds(durationSec.toDouble()),
                        durationSeconds = durationSec
                    ),
                    localPath = contentUri,
                    sizeBytes = sizeBytes,
                    downloadedAtMs = if (dateModifiedSec > 0L) dateModifiedSec * 1000L else System.currentTimeMillis()
                )
            )
        }
        return results
    }
}

fun OfflineTrack.toHomeSearchItem(): MusicSearchItem {
    val thumb = track.thumbnail.ifBlank {
        localPath.takeIf { it.startsWith("file://") }?.let { "" }.orEmpty()
    }
    return MusicSearchItem(
        type = MusicItemType.SONG,
        videoId = track.videoId,
        title = track.title,
        subtitle = track.artist,
        artists = track.artists.ifEmpty {
            track.artist.takeIf { it.isNotBlank() }?.let { listOf(MusicArtistRef(name = it)) }.orEmpty()
        },
        album = track.album,
        duration = track.duration ?: track.durationSeconds?.takeIf { it > 0 }?.let {
            formatDurationSeconds(it.toDouble())
        },
        durationSeconds = track.durationSeconds,
        thumbnail = thumb
    )
}

fun resolveOfflineDisplayArtwork(offlineTrack: OfflineTrack, localArtworkFile: File?): String {
    if (localArtworkFile != null && localArtworkFile.exists() && localArtworkFile.length() > 1_024L) {
        return Uri.fromFile(localArtworkFile).toString()
    }
    return offlineTrack.track.thumbnail
}
