package com.sdmusic.app.data.firestore

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.sdmusic.app.data.model.AppIconStyle
import com.sdmusic.app.data.model.AppMode
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.LyricsProviderPreference
import com.sdmusic.app.data.model.LyricsStyle
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicSearchSource
import com.sdmusic.app.data.model.NowPlayingStyle
import com.sdmusic.app.data.model.PlaybackError
import com.sdmusic.app.data.model.PlaybackErrorCode
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.data.model.normalizeAudioQuality
import com.sdmusic.app.data.model.DEFAULT_MUSIC_LANGUAGES
import com.sdmusic.app.data.model.normalizeMusicLanguages
import com.sdmusic.app.data.prefs.MusicUserPreferences

internal object FirestoreTrackMapHelper {
    private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")

    fun isValidDocId(id: String): Boolean =
        id.length in 1..128 && VALID_ID_REGEX.matches(id)

    fun toQueueTrack(
        resolvedId: String,
        title: String,
        artist: String,
        thumbnail: String,
        duration: String?,
        durationSeconds: Long?,
        albumName: String?,
        albumBrowseId: String?,
        artistBrowseId: String?
    ): QueueTrack? {
        val cleanId = resolvedId.trim()
        if (cleanId.isEmpty()) return null
        val resolvedArtist = artist.trim().ifBlank { "Unknown Artist" }
        val resolvedArtistId = artistBrowseId?.trim()?.takeIf { it.isNotBlank() }
        val resolvedAlbum = albumName?.trim()?.takeIf { it.isNotBlank() }
        val resolvedAlbumId = albumBrowseId?.trim()?.takeIf { it.isNotBlank() }
        return QueueTrack(
            videoId = cleanId,
            title = title.trim().ifBlank { "Untitled" },
            artist = resolvedArtist,
            artists = listOf(MusicArtistRef(name = resolvedArtist, browseId = resolvedArtistId)),
            album = if (resolvedAlbum != null) MusicAlbumRef(resolvedAlbum, resolvedAlbumId) else null,
            thumbnail = thumbnail.trim(),
            duration = duration?.trim()?.takeIf { it.isNotBlank() },
            durationSeconds = durationSeconds?.takeIf { it > 0L }?.toInt()
        )
    }

    fun sanitizeHttpsUrl(raw: String?, maxLen: Int = 1000): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val upgraded = if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://${trimmed.substring(7)}"
        } else {
            trimmed
        }
        return if (upgraded.startsWith("https://", ignoreCase = true)) {
            upgraded.take(maxLen)
        } else {
            ""
        }
    }

    fun baseTrackFields(track: QueueTrack): MutableMap<String, Any?> {
        val cleanTitle = track.title.trim().ifBlank { "Untitled" }.take(300)
        val cleanArtist = track.artist.trim().ifBlank { "Unknown Artist" }.take(300)
        val cleanThumbnail = sanitizeHttpsUrl(track.thumbnail, 1000)
        val cleanDuration = track.duration?.trim()?.takeIf { it.isNotBlank() }?.take(32)
        val cleanDurationSec = track.durationSeconds?.takeIf { it in 0..86400 }?.toLong()
        val cleanAlbumName = track.album?.name?.trim()?.takeIf { it.isNotBlank() }?.take(200)
        val cleanAlbumBrowseId = track.album?.browseId?.trim()?.takeIf { it.isNotBlank() }?.take(128)
        val cleanArtistBrowseId = track.artists.firstOrNull()?.browseId?.trim()?.takeIf { it.isNotBlank() }?.take(128)

        return mutableMapOf(
            "title" to cleanTitle,
            "artist" to cleanArtist,
            "thumbnail" to cleanThumbnail,
            "duration" to cleanDuration,
            "durationSeconds" to cleanDurationSec,
            "albumName" to cleanAlbumName,
            "albumBrowseId" to cleanAlbumBrowseId,
            "artistBrowseId" to cleanArtistBrowseId
        )
    }
}

@Keep
@IgnoreExtraProperties
data class DislikedTrackDoc(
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
    val dislikedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toQueueTrack(): QueueTrack? = FirestoreTrackMapHelper.toQueueTrack(
        resolvedId = videoId.ifBlank { id },
        title = title,
        artist = artist,
        thumbnail = thumbnail,
        duration = duration,
        durationSeconds = durationSeconds,
        albumName = albumName,
        albumBrowseId = albumBrowseId,
        artistBrowseId = artistBrowseId
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun toCreateMap(userId: String, track: QueueTrack, dislikedAtMs: Long): Map<String, Any> =
            FirestoreTrackMapHelper.baseTrackFields(track).apply {
                put("userId", userId)
                put("videoId", track.videoId)
                put("dislikedAtMs", dislikedAtMs.coerceAtLeast(0L))
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }.filterValues { it != null } as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        fun toUpdateMap(track: QueueTrack, dislikedAtMs: Long): Map<String, Any> =
            FirestoreTrackMapHelper.baseTrackFields(track).apply {
                put("dislikedAtMs", dislikedAtMs.coerceAtLeast(0L))
                put("updatedAt", FieldValue.serverTimestamp())
            }.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class UserPlaylistDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val playlistId: String = "",
    val name: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toUserPlaylist(tracks: List<QueueTrack>): UserPlaylist? {
        val resolvedId = playlistId.ifBlank { id }.trim()
        if (resolvedId.isEmpty()) return null
        val now = System.currentTimeMillis()
        return UserPlaylist(
            id = resolvedId,
            name = name.trim().ifBlank { "My Playlist" },
            createdAtMs = if (createdAtMs > 0L) createdAtMs else now,
            updatedAtMs = if (updatedAtMs > 0L) updatedAtMs else now,
            tracks = tracks
        )
    }

    companion object {
        fun toCreateMap(
            userId: String,
            playlistId: String,
            name: String,
            createdAtMs: Long,
            updatedAtMs: Long
        ): Map<String, Any> = mapOf(
            "userId" to userId,
            "playlistId" to playlistId,
            "name" to name.trim().ifBlank { "My Playlist" }.take(80),
            "createdAtMs" to createdAtMs.coerceAtLeast(0L),
            "updatedAtMs" to updatedAtMs.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun toUpdateMap(name: String? = null, updatedAtMs: Long): Map<String, Any> {
            val map = mutableMapOf<String, Any>(
                "updatedAtMs" to updatedAtMs.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!name.isNullOrBlank()) {
                map["name"] = name.trim().take(80)
            }
            return map
        }
    }
}

@Keep
@IgnoreExtraProperties
data class PlaylistTrackDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val playlistId: String = "",
    val videoId: String = "",
    val title: String = "",
    val artist: String = "",
    val thumbnail: String = "",
    val duration: String? = null,
    val durationSeconds: Long? = null,
    val albumName: String? = null,
    val albumBrowseId: String? = null,
    val artistBrowseId: String? = null,
    val position: Long = 0L,
    val addedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toQueueTrack(): QueueTrack? = FirestoreTrackMapHelper.toQueueTrack(
        resolvedId = videoId.ifBlank { id },
        title = title,
        artist = artist,
        thumbnail = thumbnail,
        duration = duration,
        durationSeconds = durationSeconds,
        albumName = albumName,
        albumBrowseId = albumBrowseId,
        artistBrowseId = artistBrowseId
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun toCreateMap(
            userId: String,
            playlistId: String,
            track: QueueTrack,
            position: Int,
            addedAtMs: Long
        ): Map<String, Any> =
            FirestoreTrackMapHelper.baseTrackFields(track).apply {
                put("userId", userId)
                put("playlistId", playlistId)
                put("videoId", track.videoId)
                put("position", position.coerceIn(0, 10000).toLong())
                put("addedAtMs", addedAtMs.coerceAtLeast(0L))
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }.filterValues { it != null } as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        fun toUpdateMap(
            track: QueueTrack,
            position: Int,
            addedAtMs: Long
        ): Map<String, Any> =
            FirestoreTrackMapHelper.baseTrackFields(track).apply {
                put("position", position.coerceIn(0, 10000).toLong())
                put("addedAtMs", addedAtMs.coerceAtLeast(0L))
                put("updatedAt", FieldValue.serverTimestamp())
            }.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class HistoryTrackDoc(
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
    val playedAtMs: Long = 0L,
    val playCount: Long = 1L,
    val totalPlayedMs: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toHistoryEntry(): HistoryEntry? {
        val track = FirestoreTrackMapHelper.toQueueTrack(
            resolvedId = videoId.ifBlank { id },
            title = title,
            artist = artist,
            thumbnail = thumbnail,
            duration = duration,
            durationSeconds = durationSeconds,
            albumName = albumName,
            albumBrowseId = albumBrowseId,
            artistBrowseId = artistBrowseId
        ) ?: return null
        return HistoryEntry(
            track = track,
            playedAtMs = if (playedAtMs > 0L) playedAtMs else (updatedAt?.toDate()?.time ?: System.currentTimeMillis()),
            playCount = playCount.coerceAtLeast(1L).toInt(),
            totalPlayedMs = (totalPlayedMs ?: 0L).coerceAtLeast(0L)
        )
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun toCreateMap(
            userId: String,
            track: QueueTrack,
            playedAtMs: Long,
            playCount: Int,
            totalPlayedMs: Long = 0L
        ): Map<String, Any> =
            FirestoreTrackMapHelper.baseTrackFields(track).apply {
                put("userId", userId)
                put("videoId", track.videoId)
                put("playedAtMs", playedAtMs.coerceAtLeast(0L))
                put("playCount", playCount.coerceIn(1, 1_000_000).toLong())
                if (totalPlayedMs > 0L) {
                    put("totalPlayedMs", totalPlayedMs.coerceIn(0L, 86_400_000_000L))
                }
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }.filterValues { it != null } as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        fun toUpdateMap(
            track: QueueTrack,
            playedAtMs: Long,
            playCount: Int,
            totalPlayedMs: Long = 0L
        ): Map<String, Any> =
            FirestoreTrackMapHelper.baseTrackFields(track).apply {
                put("playedAtMs", playedAtMs.coerceAtLeast(0L))
                put("playCount", playCount.coerceIn(1, 1_000_000).toLong())
                if (totalPlayedMs > 0L) {
                    put("totalPlayedMs", totalPlayedMs.coerceIn(0L, 86_400_000_000L))
                }
                put("updatedAt", FieldValue.serverTimestamp())
            }.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class DeletedLyricsDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val videoId: String = "",
    val deletedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedVideoId(): String = videoId.ifBlank { id }.trim()

    companion object {
        fun toCreateMap(userId: String, videoId: String, deletedAtMs: Long): Map<String, Any> = mapOf(
            "userId" to userId,
            "videoId" to videoId,
            "deletedAtMs" to deletedAtMs.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun toUpdateMap(deletedAtMs: Long): Map<String, Any> = mapOf(
            "deletedAtMs" to deletedAtMs.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class UserPreferencesDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val searchSource: String = MusicSearchSource.YTMUSIC.apiValue,
    val selectedLanguages: List<String> = DEFAULT_MUSIC_LANGUAGES,
    val preferredAudioQuality: Long = 64L,
    val themeMode: String = AppThemeMode.DARK.value,
    val appMode: String = AppMode.MUSIC.value,
    val nowPlayingStyle: String = NowPlayingStyle.APPLE_MUSIC.value,
    val appIconStyle: String = AppIconStyle.LIQUID_GLASS.value,
    val lyricsStyle: String = LyricsStyle.APPLE_MUSIC.value,
    val animatedLyricsBackground: Boolean = true,
    val pulseToTheBeat: Boolean = false,
    val endlessQueue: Boolean = true,
    val strictPlaylistMatch: Boolean = true,
    val keepPlaybackWhenAppClosed: Boolean = false,
    val mainLyricsProvider: String = LyricsProviderPreference.AUTO.value,
    val skipSilenceEnabled: Boolean = false,
    val displayName: String? = null,
    val preferencesUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toMusicUserPreferences(): MusicUserPreferences = MusicUserPreferences(
        searchSource = MusicSearchSource.fromValue(searchSource),
        selectedLanguages = normalizeMusicLanguages(selectedLanguages),
        preferredAudioQuality = normalizeAudioQuality(preferredAudioQuality.toInt()),
        themeMode = AppThemeMode.fromValue(themeMode),
        appMode = AppMode.fromValue(appMode),
        favoriteTrackIds = emptySet(),
        nowPlayingStyle = NowPlayingStyle.fromValue(nowPlayingStyle),
        appIconStyle = AppIconStyle.fromValue(appIconStyle),
        lyricsStyle = LyricsStyle.fromValue(lyricsStyle),
        animatedLyricsBackground = animatedLyricsBackground,
        pulseToTheBeat = pulseToTheBeat,
        endlessQueue = endlessQueue,
        strictPlaylistMatch = strictPlaylistMatch,
        keepPlaybackWhenAppClosed = keepPlaybackWhenAppClosed,
        mainLyricsProvider = LyricsProviderPreference.fromValue(mainLyricsProvider),
        skipSilenceEnabled = skipSilenceEnabled
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun toCreateMap(
            userId: String,
            prefs: MusicUserPreferences,
            displayName: String?,
            updatedAtMs: Long
        ): Map<String, Any> = toCommonMap(prefs, displayName, updatedAtMs).apply {
            put("userId", userId)
            put("createdAt", FieldValue.serverTimestamp())
            put("updatedAt", FieldValue.serverTimestamp())
        }.filterValues { it != null } as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        fun toUpdateMap(
            prefs: MusicUserPreferences,
            displayName: String?,
            updatedAtMs: Long
        ): Map<String, Any> = toCommonMap(prefs, displayName, updatedAtMs).apply {
            put("updatedAt", FieldValue.serverTimestamp())
        }.filterValues { it != null } as Map<String, Any>

        private fun toCommonMap(
            prefs: MusicUserPreferences,
            displayName: String?,
            updatedAtMs: Long
        ): MutableMap<String, Any?> {
            val cleanLanguages = normalizeMusicLanguages(prefs.selectedLanguages)
            val cleanName = displayName?.trim()?.takeIf { it.isNotBlank() }?.take(60)
            return mutableMapOf(
                "searchSource" to prefs.searchSource.apiValue,
                "selectedLanguages" to cleanLanguages,
                "preferredAudioQuality" to normalizeAudioQuality(prefs.preferredAudioQuality).toLong(),
                "themeMode" to prefs.themeMode.value,
                "appMode" to prefs.appMode.value,
                "nowPlayingStyle" to prefs.nowPlayingStyle.value,
                "appIconStyle" to prefs.appIconStyle.value,
                "lyricsStyle" to prefs.lyricsStyle.value,
                "animatedLyricsBackground" to prefs.animatedLyricsBackground,
                "pulseToTheBeat" to prefs.pulseToTheBeat,
                "endlessQueue" to prefs.endlessQueue,
                "strictPlaylistMatch" to prefs.strictPlaylistMatch,
                "keepPlaybackWhenAppClosed" to prefs.keepPlaybackWhenAppClosed,
                "mainLyricsProvider" to prefs.mainLyricsProvider.value,
                "skipSilenceEnabled" to prefs.skipSilenceEnabled,
                "displayName" to cleanName,
                "preferencesUpdatedAtMs" to updatedAtMs.coerceAtLeast(0L)
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class TrackAudioStatusDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val videoId: String = "",
    val status: String = STATUS_PLAYABLE,
    val audioUrl: String? = null,
    val reason: String? = null,
    val errorCode: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val checkedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedVideoId(): String = videoId.ifBlank { id }.trim()

    fun normalizedStatus(): String =
        if (status.equals(STATUS_UNPLAYABLE, ignoreCase = true)) STATUS_UNPLAYABLE else STATUS_PLAYABLE

    fun isRecoverableFalsePositiveUnplayable(): Boolean {
        if (normalizedStatus() != STATUS_UNPLAYABLE) return false
        val code = errorCode.orEmpty().trim().uppercase()
        if (code == "TIMEOUT" || code == "NETWORK" || code == "MEDIA_DECODE") return true
        val msg = reason.orEmpty().lowercase()
        return msg.contains("403") ||
            msg.contains("410") ||
            msg.contains("429") ||
            msg.contains("http 5") ||
            msg.contains("500") ||
            msg.contains("login_required") ||
            msg.contains("background stream check") ||
            msg.contains("expired") ||
            msg.contains("restricted") ||
            msg.contains("timed out") ||
            msg.contains("timeout") ||
            msg.contains("decoding") ||
            msg.contains("decode")
    }

    fun normalizedEffectiveStatus(): String =
        if (normalizedStatus() == STATUS_UNPLAYABLE && !isRecoverableFalsePositiveUnplayable()) {
            STATUS_UNPLAYABLE
        } else {
            STATUS_PLAYABLE
        }

    companion object {
        const val STATUS_UNPLAYABLE = "unplayable"
        const val STATUS_PLAYABLE = "playable"

        fun normalizeStatus(raw: String): String =
            if (raw.equals(STATUS_UNPLAYABLE, ignoreCase = true)) STATUS_UNPLAYABLE else STATUS_PLAYABLE

        @Suppress("UNCHECKED_CAST")
        fun toCreateMap(
            userId: String,
            videoId: String,
            status: String,
            audioUrl: String?,
            reason: String?,
            errorCode: String?,
            title: String?,
            artist: String?,
            checkedAtMs: Long
        ): Map<String, Any> = toCommonMap(
            status = status,
            audioUrl = audioUrl,
            reason = reason,
            errorCode = errorCode,
            title = title,
            artist = artist,
            checkedAtMs = checkedAtMs
        ).apply {
            put("userId", userId)
            put("videoId", videoId)
            put("createdAt", FieldValue.serverTimestamp())
            put("updatedAt", FieldValue.serverTimestamp())
        }.filterValues { it != null } as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        fun toUpdateMap(
            status: String,
            audioUrl: String?,
            reason: String?,
            errorCode: String?,
            title: String?,
            artist: String?,
            checkedAtMs: Long
        ): Map<String, Any> = toCommonMap(
            status = status,
            audioUrl = audioUrl,
            reason = reason,
            errorCode = errorCode,
            title = title,
            artist = artist,
            checkedAtMs = checkedAtMs
        ).apply {
            put("updatedAt", FieldValue.serverTimestamp())
        }.filterValues { it != null } as Map<String, Any>

        private fun toCommonMap(
            status: String,
            audioUrl: String?,
            reason: String?,
            errorCode: String?,
            title: String?,
            artist: String?,
            checkedAtMs: Long
        ): MutableMap<String, Any?> = mutableMapOf(
            "status" to normalizeStatus(status),
            "audioUrl" to audioUrl?.trim()?.takeIf { it.isNotBlank() }?.take(2000),
            "reason" to reason?.trim()?.takeIf { it.isNotBlank() }?.take(300),
            "errorCode" to errorCode?.trim()?.takeIf { it.isNotBlank() }?.take(64),
            "title" to title?.trim()?.takeIf { it.isNotBlank() }?.take(300),
            "artist" to artist?.trim()?.takeIf { it.isNotBlank() }?.take(300),
            "checkedAtMs" to checkedAtMs.coerceAtLeast(0L)
        )
    }
}

data class CloudUserSettings(
    val prefs: MusicUserPreferences,
    val displayName: String? = null,
    val updatedAtMs: Long = 0L,
    val hasStrictPlaylistMatch: Boolean = true,
    val hasKeepPlaybackWhenAppClosed: Boolean = true,
    val hasSkipSilenceEnabled: Boolean = true,
    val presentFields: Set<String>? = null
)

data class CloudAccountSnapshot(
    val likedTracks: List<QueueTrack>,
    val dislikedTracks: List<QueueTrack>,
    val playlists: List<UserPlaylist>,
    val history: List<HistoryEntry>,
    val deletedLyricsVideoIds: Set<String>,
    val settings: CloudUserSettings?,
    val unplayableVideoIds: Set<String> = emptySet()
)

@Keep
@IgnoreExtraProperties
data class GlobalTrackHealthDoc(
    @DocumentId val id: String = "",
    val videoId: String = "",
    val reporterUids: List<String> = emptyList(),
    val failureVoteCount: Int = 0,
    val globallyBlocked: Boolean = false,
    val blockedAtMs: Long = 0L,
    val title: String? = null,
    val artist: String? = null,
    val lastErrorCode: String = ERROR_UNAVAILABLE,
    val lastReason: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedVideoId(): String = videoId.ifBlank { id }.trim()

    fun isActivelyBlocked(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!globallyBlocked || failureVoteCount < BLOCK_THRESHOLD) return false
        if (blockedAtMs <= 0L) return true
        return (nowMs - blockedAtMs) <= BLOCK_EXPIRY_MS
    }

    companion object {
        const val COLLECTION = "global_track_health"
        const val VOTES_SUBCOLLECTION = "votes"
        const val BLOCK_THRESHOLD = 3
        const val MAX_REPORTER_UIDS = 50
        const val BLOCK_EXPIRY_MS = 7L * 24L * 60L * 60L * 1000L
        const val ERROR_UNAVAILABLE = "UNAVAILABLE"
        const val ERROR_INVALID_TRACK = "INVALID_TRACK"

        private val ALLOWED_ERROR_CODES = setOf(ERROR_UNAVAILABLE, ERROR_INVALID_TRACK)
        private val TRANSIENT_REASON_TERMS = listOf(
            "no internet",
            "offline",
            "network",
            "connection",
            "timed out",
            "timeout",
            "slow",
            "429",
            "500",
            "502",
            "503",
            "504",
            "http 5",
            "login_required",
            "sign in",
            "rate limit",
            "decoding",
            "decode",
            "background stream check",
            "temporarily"
        )

        fun isGenuineGlobalUnplayableFailure(
            error: PlaybackError?,
            isOnline: Boolean
        ): Boolean {
            if (!isOnline || error == null) return false
            if (error.code != PlaybackErrorCode.UNAVAILABLE && error.code != PlaybackErrorCode.INVALID_TRACK) {
                return false
            }
            val msg = error.message.lowercase()
            return TRANSIENT_REASON_TERMS.none { term -> msg.contains(term) }
        }

        fun normalizeErrorCode(raw: String?): String? {
            val clean = raw?.trim()?.uppercase().orEmpty()
            return clean.takeIf { it in ALLOWED_ERROR_CODES }
        }

        @Suppress("UNCHECKED_CAST")
        fun toCreateMap(
            reporterUid: String,
            videoId: String,
            title: String?,
            artist: String?,
            errorCode: String,
            reason: String?
        ): Map<String, Any> = mutableMapOf<String, Any?>(
            "videoId" to videoId,
            "reporterUids" to listOf(reporterUid),
            "failureVoteCount" to 1,
            "globallyBlocked" to false,
            "blockedAtMs" to 0L,
            "title" to title?.trim()?.takeIf { it.isNotBlank() }?.take(300),
            "artist" to artist?.trim()?.takeIf { it.isNotBlank() }?.take(300),
            "lastErrorCode" to errorCode,
            "lastReason" to reason?.trim()?.takeIf { it.isNotBlank() }?.take(300),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null } as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        fun toUpdateMap(
            reporterUids: List<String>,
            blockedAtMs: Long,
            title: String?,
            artist: String?,
            errorCode: String,
            reason: String?
        ): Map<String, Any> {
            val uniqueCount = reporterUids.size
            val blocked = uniqueCount >= BLOCK_THRESHOLD
            return mutableMapOf<String, Any?>(
                "reporterUids" to reporterUids,
                "failureVoteCount" to uniqueCount,
                "globallyBlocked" to blocked,
                "blockedAtMs" to if (blocked) blockedAtMs.coerceAtLeast(1L) else 0L,
                "title" to title?.trim()?.takeIf { it.isNotBlank() }?.take(300),
                "artist" to artist?.trim()?.takeIf { it.isNotBlank() }?.take(300),
                "lastErrorCode" to errorCode,
                "lastReason" to reason?.trim()?.takeIf { it.isNotBlank() }?.take(300),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>
        }

        @Suppress("UNCHECKED_CAST")
        fun toRetractUpdateMap(
            remainingUids: List<String>,
            existingBlockedAtMs: Long
        ): Map<String, Any> {
            val uniqueCount = remainingUids.size
            val stillBlocked = uniqueCount >= BLOCK_THRESHOLD
            return mapOf(
                "reporterUids" to remainingUids,
                "failureVoteCount" to uniqueCount,
                "globallyBlocked" to stillBlocked,
                "blockedAtMs" to if (stillBlocked) existingBlockedAtMs.coerceAtLeast(1L) else 0L,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class GlobalTrackHealthVoteDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val videoId: String = "",
    val errorCode: String = GlobalTrackHealthDoc.ERROR_UNAVAILABLE,
    val reason: String = "",
    val votedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        fun toCreateMap(
            userId: String,
            videoId: String,
            errorCode: String,
            reason: String,
            votedAtMs: Long
        ): Map<String, Any> = mapOf(
            "userId" to userId,
            "videoId" to videoId,
            "errorCode" to errorCode,
            "reason" to reason.trim().ifBlank { "All audio sources failed." }.take(300),
            "votedAtMs" to votedAtMs.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

