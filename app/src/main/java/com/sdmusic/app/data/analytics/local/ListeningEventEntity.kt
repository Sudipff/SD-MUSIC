package com.sdmusic.app.data.analytics.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.QueueTrack
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Room SQLite entity persisting every individual playback event immediately to on-device SQLite.
 * Indexed on [timestampMs] and [videoId] for fast time-range queries (7d, 30d, 90d, this year, all time).
 */
@Entity(
    tableName = "listening_events",
    indices = [
        Index(value = ["timestamp_ms"]),
        Index(value = ["video_id"])
    ]
)
data class ListeningEventEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "video_id")
    val videoId: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "artist")
    val artist: String,
    @ColumnInfo(name = "artists_json")
    val artistsJson: String = "[]",
    @ColumnInfo(name = "album_name")
    val albumName: String? = null,
    @ColumnInfo(name = "album_browse_id")
    val albumBrowseId: String? = null,
    @ColumnInfo(name = "thumbnail")
    val thumbnail: String = "",
    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Int? = null,
    @ColumnInfo(name = "listened_ms")
    val listenedMs: Long = 0L,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "genre")
    val genre: String? = null,
    @ColumnInfo(name = "release_year")
    val releaseYear: Int? = null
) {
    fun toDomain(): ListeningEvent = ListeningEvent(
        id = id,
        videoId = videoId,
        title = title,
        artist = artist,
        artists = decodeArtists(artistsJson),
        albumName = albumName,
        albumBrowseId = albumBrowseId,
        thumbnail = thumbnail,
        durationSeconds = durationSeconds,
        listenedMs = listenedMs,
        timestampMs = timestampMs,
        genre = genre,
        releaseYear = releaseYear
    )

    companion object {
        fun fromDomain(event: ListeningEvent): ListeningEventEntity = ListeningEventEntity(
            id = event.id,
            videoId = event.videoId,
            title = event.title,
            artist = event.artist,
            artistsJson = encodeArtists(event.artists),
            albumName = event.albumName,
            albumBrowseId = event.albumBrowseId,
            thumbnail = event.thumbnail,
            durationSeconds = event.durationSeconds,
            listenedMs = event.listenedMs.coerceAtLeast(0L),
            timestampMs = event.timestampMs.coerceAtLeast(1L),
            genre = event.genre,
            releaseYear = event.releaseYear
        )

        fun fromQueueTrack(
            track: QueueTrack,
            id: String = UUID.randomUUID().toString(),
            timestampMs: Long = System.currentTimeMillis(),
            listenedMs: Long = 0L
        ): ListeningEventEntity = ListeningEventEntity(
            id = id,
            videoId = track.videoId,
            title = track.title,
            artist = track.artist,
            artistsJson = encodeArtists(track.artists),
            albumName = track.album?.name,
            albumBrowseId = track.album?.browseId,
            thumbnail = track.thumbnail,
            durationSeconds = track.durationSeconds,
            listenedMs = listenedMs.coerceAtLeast(0L),
            timestampMs = timestampMs.coerceAtLeast(1L),
            genre = null,
            releaseYear = null
        )

        private fun encodeArtists(artists: List<MusicArtistRef>): String {
            if (artists.isEmpty()) return "[]"
            val arr = JSONArray()
            for (ref in artists) {
                arr.put(
                    JSONObject().apply {
                        put("name", ref.name)
                        if (!ref.browseId.isNullOrBlank()) {
                            put("browseId", ref.browseId)
                        }
                    }
                )
            }
            return arr.toString()
        }

        private fun decodeArtists(raw: String): List<MusicArtistRef> {
            if (raw.isBlank() || raw == "[]") return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        if (name.isNotEmpty()) {
                            add(
                                MusicArtistRef(
                                    name = name,
                                    browseId = obj.optString("browseId").takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
