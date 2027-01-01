package com.sdmusic.app.data.model

import androidx.compose.runtime.Immutable

enum class MusicSearchSource(val apiValue: String, val displayName: String) {
    YTMUSIC("ytmusic", "YouTube Music"),
    YOUTUBE("youtube", "YouTube");

    companion object {
        fun fromValue(raw: String?): MusicSearchSource =
            if (raw.equals("youtube", ignoreCase = true)) YOUTUBE else YTMUSIC
    }
}

enum class AppThemeMode(val value: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromValue(raw: String?): AppThemeMode =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

enum class NowPlayingStyle(val value: String, val label: String) {
    APPLE_MUSIC("apple_music", "Apple Music"),
    CLASSIC("classic", "Classic"),
    MATERIAL_3("material_3", "Material 3"),
    EXPRESSIVE("expressive", "Expressive"),
    SOUNDCLOUD("soundcloud", "Soundcloud");

    companion object {
        fun fromValue(raw: String?): NowPlayingStyle =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: APPLE_MUSIC
    }
}

enum class AppIconStyle(val value: String, val label: String) {
    LIQUID_GLASS("liquid_glass", "Liquid Glass"),
    CLASSIC_DARK("classic_dark", "Classic Dark"),
    INDIGO_GLOW("indigo_glow", "Indigo Glow");

    companion object {
        fun fromValue(raw: String?): AppIconStyle =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: LIQUID_GLASS
    }
}

enum class LyricsStyle(val value: String, val label: String) {
    APPLE_MUSIC("apple_music", "Apple Music"),
    CENTERED("centered", "Centered Focus"),
    COMPACT("compact", "Compact");

    companion object {
        fun fromValue(raw: String?): LyricsStyle =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: APPLE_MUSIC
    }
}

enum class LyricsProviderPreference(val value: String, val label: String) {
    AUTO("auto", "Auto (Best Match)"),
    LRCLIB("lrclib", "LRCLIB (Synced)"),
    YTMUSIC("ytmusic", "YouTube Music"),
    WORKER("worker", "SD Music Cloud");

    companion object {
        fun fromValue(raw: String?): LyricsProviderPreference =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

enum class AutoSaveSongsMode(val value: String, val label: String, val subtitle: String) {
    WHEN_FULLY_CACHED(
        value = "fully_cached",
        label = "When fully cached",
        subtitle = "Save to Downloads as soon as the song finishes caching"
    ),
    AFTER_30_SECONDS(
        value = "after_30s",
        label = "After 30s listened",
        subtitle = "Save only after listening for at least 30 seconds"
    );

    companion object {
        fun fromValue(raw: String?): AutoSaveSongsMode =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: WHEN_FULLY_CACHED
    }
}

enum class TrackUrlVerificationResult {
    VALID,
    INVALID,
    NETWORK_ERROR
}

@Immutable
data class UserPlaylist(
    val id: String,
    val name: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val tracks: List<QueueTrack> = emptyList()
)

@Immutable
data class OfflineTrack(
    val track: QueueTrack,
    val localPath: String,
    val sizeBytes: Long,
    val downloadedAtMs: Long = System.currentTimeMillis()
)

@Immutable
data class HistoryEntry(
    val track: QueueTrack,
    val playedAtMs: Long = System.currentTimeMillis(),
    val playCount: Int = 1,
    val totalPlayedMs: Long = 0L
)

@Immutable
data class MusicLanguageOption(
    val id: String,
    val label: String
)

val MUSIC_LANGUAGE_OPTIONS: List<MusicLanguageOption> = listOf(
    MusicLanguageOption("bengali", "Bengali"),
    MusicLanguageOption("hindi", "Hindi"),
    MusicLanguageOption("english", "English"),
    MusicLanguageOption("punjabi", "Punjabi"),
    MusicLanguageOption("tamil", "Tamil"),
    MusicLanguageOption("telugu", "Telugu"),
    MusicLanguageOption("marathi", "Marathi"),
    MusicLanguageOption("bhojpuri", "Bhojpuri"),
    MusicLanguageOption("urdu", "Urdu"),
    MusicLanguageOption("arabic", "Arabic"),
    MusicLanguageOption("spanish", "Spanish"),
    MusicLanguageOption("korean", "Korean"),
    MusicLanguageOption("japanese", "Japanese")
)

@Immutable
data class MoodChipOption(
    val id: String,
    val label: String
)

val HOME_MOOD_CHIPS: List<MoodChipOption> = listOf(
    MoodChipOption("all", "All"),
    MoodChipOption("relax", "Relax"),
    MoodChipOption("sleep", "Sleep"),
    MoodChipOption("energize", "Energize"),
    MoodChipOption("feel-good", "Feel good"),
    MoodChipOption("work-out", "Work out"),
    MoodChipOption("focus", "Focus"),
    MoodChipOption("party", "Party"),
    MoodChipOption("commute", "Commute"),
    MoodChipOption("romance", "Romance"),
    MoodChipOption("podcasts", "Podcasts")
)

@Immutable
data class SearchFilterOption(
    val id: String,
    val label: String
)

val YTMUSIC_FILTERS: List<SearchFilterOption> = listOf(
    SearchFilterOption("", "All"),
    SearchFilterOption("songs", "Songs"),
    SearchFilterOption("videos", "Videos"),
    SearchFilterOption("albums", "Albums"),
    SearchFilterOption("artists", "Artists"),
    SearchFilterOption("playlists", "Playlists")
)

val YOUTUBE_FILTERS: List<SearchFilterOption> = listOf(
    SearchFilterOption("", "All"),
    SearchFilterOption("videos", "Videos"),
    SearchFilterOption("channels", "Channels"),
    SearchFilterOption("playlists", "Playlists")
)

val AUDIO_QUALITY_OPTIONS: List<Pair<Int, String>> = listOf(
    64 to "64 kbps (Saver / Default)",
    96 to "96 kbps (Economy)",
    160 to "160 kbps (Standard)",
    256 to "256 kbps (High)",
    320 to "320 kbps (Ultra)"
)

enum class MusicItemType(val label: String) {
    SONG("Song"),
    VIDEO("Video"),
    ALBUM("Album"),
    ARTIST("Artist"),
    PLAYLIST("Playlist")
}

@Immutable
data class MusicArtistRef(
    val name: String,
    val browseId: String? = null
)

@Immutable
data class MusicAlbumRef(
    val name: String,
    val browseId: String? = null
)

@Immutable
data class MusicSearchItem(
    val type: MusicItemType,
    val videoId: String? = null,
    val browseId: String? = null,
    val playlistId: String? = null,
    val title: String,
    val subtitle: String,
    val artists: List<MusicArtistRef> = emptyList(),
    val album: MusicAlbumRef? = null,
    val duration: String? = null,
    val durationSeconds: Int? = null,
    val thumbnail: String = "",
    val year: String? = null,
    val trackCount: String? = null,
    val views: String? = null,
    val isExplicit: Boolean = false
)

@Immutable
data class MusicSearchResponse(
    val query: String,
    val filter: String,
    val source: MusicSearchSource,
    val results: List<MusicSearchItem>,
    val continuationToken: String? = null,
    val hasMore: Boolean = false
)

@Immutable
data class MusicSongDetails(
    val videoId: String,
    val title: String,
    val subtitle: String,
    val artists: List<MusicArtistRef> = emptyList(),
    val album: MusicAlbumRef? = null,
    val duration: String? = null,
    val durationSeconds: Int? = null,
    val thumbnail: String = "",
    val lyricsBrowseId: String? = null,
    val related: List<MusicSearchItem> = emptyList()
)

@Immutable
data class MusicAlbumTrack(
    val videoId: String,
    val title: String,
    val artists: List<MusicArtistRef> = emptyList(),
    val duration: String? = null,
    val durationSeconds: Int? = null,
    val trackNumber: Int? = null,
    val thumbnail: String = "",
    val isExplicit: Boolean = false
)

@Immutable
data class MusicAlbumDetails(
    val browseId: String,
    val audioPlaylistId: String? = null,
    val title: String,
    val subtitle: String = "",
    val artists: List<MusicArtistRef> = emptyList(),
    val year: String? = null,
    val trackCount: String? = null,
    val duration: String? = null,
    val description: String? = null,
    val thumbnail: String = "",
    val tracks: List<MusicAlbumTrack> = emptyList()
)

@Immutable
data class MusicArtistDetails(
    val browseId: String,
    val name: String,
    val description: String? = null,
    val subscribers: String? = null,
    val thumbnail: String = "",
    val topSongs: List<MusicSearchItem> = emptyList(),
    val albums: List<MusicSearchItem> = emptyList(),
    val singles: List<MusicSearchItem> = emptyList(),
    val videos: List<MusicSearchItem> = emptyList(),
    val playlists: List<MusicSearchItem> = emptyList(),
    val relatedArtists: List<MusicSearchItem> = emptyList()
)

@Immutable
data class MusicPlaylistDetails(
    val playlistId: String,
    val browseId: String,
    val title: String,
    val author: String? = null,
    val description: String? = null,
    val trackCount: String? = null,
    val duration: String? = null,
    val thumbnail: String = "",
    val tracks: List<MusicAlbumTrack> = emptyList()
)

@Immutable
data class MusicChainResponse(
    val videoId: String,
    val song: MusicSongDetails,
    val artist: MusicArtistDetails? = null,
    val albums: List<MusicSearchItem> = emptyList(),
    val singles: List<MusicSearchItem> = emptyList(),
    val topSongs: List<MusicSearchItem> = emptyList(),
    val currentAlbum: MusicAlbumDetails? = null
)

enum class StreamSourceType { YOUTUBE, SAAVN, GAANA, NONE }

@Immutable
data class MusicAudioStreamOption(
    val url: String,
    val mimeType: String,
    val bitrate: Int,
    val audioQuality: String,
    val source: StreamSourceType,
    val isFullTrack: Boolean = true,
    val itag: Int? = null,
    val contentLength: Long? = null
)

@Immutable
data class MusicStreamResponse(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int? = null,
    val thumbnail: String = "",
    val bestAudioUrl: String = "",
    val source: StreamSourceType = StreamSourceType.NONE,
    val isFullTrack: Boolean = true,
    val streams: List<MusicAudioStreamOption> = emptyList()
)

@Immutable
data class SyncedLyricLine(
    val timeMs: Long,
    val timeSec: Double,
    val text: String
)

enum class LyricsSource { LRCLIB, YTMUSIC, NONE }

@Immutable
data class MusicLyricsResponse(
    val title: String,
    val artist: String,
    val synced: Boolean,
    val source: LyricsSource,
    val lines: List<SyncedLyricLine> = emptyList(),
    val plainLyrics: String = ""
)

enum class MusicHomeShelfId(val id: String) {
    SPEED_DIAL("speed-dial"),
    LISTEN_TOGETHER("listen-together"),
    COVERS_REMIXES("covers-remixes"),
    FROM_COMMUNITY("from-community")
}

@Immutable
data class MusicHomeShelf(
    val id: MusicHomeShelfId,
    val title: String,
    val items: List<MusicSearchItem>
)

@Immutable
data class MusicDiscoverSpotlight(
    val eyebrow: String,
    val headline: String,
    val description: String,
    val track: MusicSearchItem,
    val moodLabel: String
)

@Immutable
data class MusicRecommendationsResponse(
    val source: MusicSearchSource,
    val page: Int,
    val hasMore: Boolean,
    val nextPage: Int?,
    val categoryLabel: String,
    val mood: String = "All",
    val languages: List<String> = emptyList(),
    val songMixes: List<MusicSearchItem> = emptyList(),
    val homeSections: List<MusicHomeShelf> = emptyList(),
    val trending: List<MusicSearchItem> = emptyList(),
    val recommendations: List<MusicSearchItem> = emptyList()
)

@Immutable
data class MusicDiscoverResponse(
    val source: MusicSearchSource,
    val page: Int,
    val hasMore: Boolean,
    val nextPage: Int?,
    val categoryLabel: String,
    val mood: String = "All",
    val languages: List<String> = emptyList(),
    val songMixes: List<MusicSearchItem> = emptyList(),
    val homeSections: List<MusicHomeShelf> = emptyList(),
    val trending: List<MusicSearchItem> = emptyList(),
    val recommendations: List<MusicSearchItem> = emptyList(),
    val generatedAt: Long = System.currentTimeMillis(),
    val spotlight: MusicDiscoverSpotlight? = null,
    val quickPicks: List<MusicSearchItem> = emptyList(),
    val featuredArtists: List<MusicSearchItem> = emptyList()
)

sealed interface MusicDiscoverSectionChunk {
    data class CachedFull(val response: MusicDiscoverResponse) : MusicDiscoverSectionChunk
    data class SongMixesReady(
        val songMixes: List<MusicSearchItem>,
        val nextPage: Int?,
        val hasMore: Boolean,
        val nextLoadingLabel: String?
    ) : MusicDiscoverSectionChunk
    data class FeaturedArtistsReady(
        val featuredArtists: List<MusicSearchItem>,
        val nextLoadingLabel: String?
    ) : MusicDiscoverSectionChunk
    data class HomeShelfReady(
        val shelf: MusicHomeShelf,
        val nextLoadingLabel: String?
    ) : MusicDiscoverSectionChunk
    data class SpotlightReady(
        val spotlight: MusicDiscoverSpotlight?,
        val completedResponse: MusicDiscoverResponse
    ) : MusicDiscoverSectionChunk
}

@Immutable
data class MusicTrackMetadataCard(
    val videoId: String,
    val title: String,
    val subtitle: String,
    val artists: List<MusicArtistRef> = emptyList(),
    val album: MusicAlbumRef? = null,
    val duration: String? = null,
    val durationSeconds: Int? = null,
    val thumbnail: String = "",
    val releaseYear: String? = null,
    val views: String? = null,
    val lyricsAvailable: Boolean = false,
    val lyricsBrowseId: String? = null
)

@Immutable
data class MusicArtistMetadataCard(
    val browseId: String,
    val name: String,
    val thumbnail: String = "",
    val subscribers: String? = null,
    val description: String? = null,
    val topSongs: List<MusicSearchItem> = emptyList(),
    val albums: List<MusicSearchItem> = emptyList(),
    val singles: List<MusicSearchItem> = emptyList(),
    val relatedArtists: List<MusicSearchItem> = emptyList()
)

@Immutable
data class MusicTrackMetadataResponse(
    val videoId: String,
    val fetchedAt: Long = System.currentTimeMillis(),
    val track: MusicTrackMetadataCard,
    val artist: MusicArtistMetadataCard? = null,
    val album: MusicAlbumDetails? = null,
    val relatedTracks: List<MusicSearchItem> = emptyList()
)

@Immutable
data class QueueTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val artists: List<MusicArtistRef> = emptyList(),
    val album: MusicAlbumRef? = null,
    val thumbnail: String = "",
    val duration: String? = null,
    val durationSeconds: Int? = null
)

enum class RepeatMode { OFF, ALL, ONE }

enum class PlaybackOrderMode {
    NONE,
    REPEAT_ONE,
    REPEAT_ALL,
    SHUFFLE;

    fun toRepeatAndShuffle(): Pair<RepeatMode, Boolean> = when (this) {
        REPEAT_ONE -> RepeatMode.ONE to false
        REPEAT_ALL -> RepeatMode.ALL to false
        SHUFFLE -> RepeatMode.OFF to true
        NONE -> RepeatMode.OFF to false
    }

    fun next(): PlaybackOrderMode = when (this) {
        NONE -> REPEAT_ONE
        REPEAT_ONE -> REPEAT_ALL
        REPEAT_ALL -> SHUFFLE
        SHUFFLE -> NONE
    }

    fun label(): String = when (this) {
        REPEAT_ONE -> "Repeat: One"
        REPEAT_ALL -> "Repeat: All"
        SHUFFLE -> "Shuffle"
        NONE -> "Repeat & Shuffle: Off"
    }

    companion object {
        fun resolve(repeatMode: RepeatMode, shuffleEnabled: Boolean): PlaybackOrderMode = when {
            repeatMode == RepeatMode.ONE -> REPEAT_ONE
            repeatMode == RepeatMode.ALL -> REPEAT_ALL
            shuffleEnabled -> SHUFFLE
            else -> NONE
        }
    }
}

object ActiveSourceKeys {
    const val LIKED = "lib:liked"
    const val DOWNLOADS = "lib:downloads"
    const val HISTORY = "lib:history"
    const val YOUTUBE_LIKED = "yt:liked"
    const val SONG_MIXES = "home:song_mixes"

    fun playlist(id: String): String = "pl:${id.trim().removePrefix("VL")}"
    fun youtubePlaylist(id: String): String = "yt:${id.trim().removePrefix("VL")}"
    fun userPlaylist(id: String): String = "upl:${id.trim()}"
    fun album(browseId: String): String = "alb:${browseId.trim()}"
    fun artist(browseId: String): String = "art:${browseId.trim()}"
    fun mix(moodId: String): String = "mix:${moodId.trim().lowercase()}"

    fun forSearchItem(item: MusicSearchItem): String? = when (item.type) {
        MusicItemType.PLAYLIST -> (item.playlistId ?: item.browseId?.removePrefix("VL"))
            ?.takeIf(String::isNotBlank)
            ?.let(::playlist)
        MusicItemType.ALBUM -> item.browseId?.takeIf(String::isNotBlank)?.let(::album)
        MusicItemType.ARTIST -> item.browseId?.takeIf(String::isNotBlank)?.let(::artist)
        MusicItemType.SONG, MusicItemType.VIDEO -> null
    }
}

enum class PlaybackErrorCode {
    NETWORK,
    MEDIA_DECODE,
    UNAVAILABLE,
    TIMEOUT,
    INVALID_TRACK,
    UNKNOWN
}

@Immutable
data class PlaybackError(
    val code: PlaybackErrorCode,
    val message: String,
    val recoverable: Boolean = true
)

@Immutable
data class RecommendationBatch(
    val page: Int,
    val label: String,
    val items: List<MusicSearchItem>
)

fun List<MusicArtistRef>.displayNames(fallback: String = "Unknown Artist"): String {
    val joined = mapNotNull { it.name.trim().takeIf(String::isNotEmpty) }.joinToString(", ")
    return joined.ifEmpty { fallback }
}

fun MusicSearchItem.toQueueTrack(): QueueTrack? {
    val vid = videoId ?: return null
    return QueueTrack(
        videoId = vid,
        title = title,
        artist = artists.displayNames(subtitle.ifBlank { "Unknown Artist" }),
        artists = artists,
        album = album,
        thumbnail = thumbnail,
        duration = duration,
        durationSeconds = durationSeconds
    )
}

fun MusicAlbumTrack.toQueueTrack(
    fallbackThumbnail: String,
    albumRef: MusicAlbumRef? = null,
    fallbackArtists: List<MusicArtistRef> = emptyList()
): QueueTrack {
    val resolvedArtists = if (artists.isNotEmpty()) artists else fallbackArtists
    return QueueTrack(
        videoId = videoId,
        title = title,
        artist = resolvedArtists.displayNames("Unknown Artist"),
        artists = resolvedArtists,
        album = albumRef,
        thumbnail = thumbnail.ifBlank { fallbackThumbnail },
        duration = duration,
        durationSeconds = durationSeconds
    )
}

fun formatDurationSeconds(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0.0) return "0:00"
    val total = seconds.toLong()
    val hrs = total / 3600L
    val mins = (total % 3600L) / 60L
    val secs = total % 60L
    return if (hrs > 0L) {
        "%d:%02d:%02d".format(hrs, mins, secs)
    } else {
        "%d:%02d".format(mins, secs)
    }
}

fun formatBitrateLabel(bps: Int): String {
    if (bps <= 0) return "Standard"
    return "${(bps / 1000.0).toInt()} kbps"
}

fun formatAudioFileSize(bytes: Long, isEstimate: Boolean = false): String {
    if (bytes <= 0L) return ""
    val prefix = if (isEstimate) "~" else ""
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        "${prefix}${String.format(java.util.Locale.US, "%.1f MB", mb)}"
    } else {
        val kb = kotlin.math.round(bytes / 1024.0).toLong().coerceAtLeast(1L)
        "${prefix}$kb KB"
    }
}

fun estimateAudioSizeBytes(
    durationSeconds: Int?,
    bitrateBps: Int = 160_000,
    contentLengthBytes: Long? = null
): Long? {
    if (contentLengthBytes != null && contentLengthBytes > 0L) return contentLengthBytes
    val dur = durationSeconds ?: return null
    if (dur <= 0) return null
    val safeBitrate = bitrateBps.coerceIn(32_000, 320_000)
    return (dur.toLong() * safeBitrate.toLong()) / 8L
}

fun resolveDisplayAudioSizeText(
    videoId: String?,
    durationSeconds: Int?,
    offlineSizesById: Map<String, Long> = emptyMap(),
    knownStreamSizesById: Map<String, Long> = emptyMap(),
    preferredBitrateKbps: Int = 160
): String {
    val id = videoId?.trim().orEmpty()
    val offlineBytes = id.takeIf { it.isNotEmpty() }?.let { offlineSizesById[it] }
    if (offlineBytes != null && offlineBytes > 0L) {
        return formatAudioFileSize(offlineBytes, isEstimate = false)
    }
    val knownBytes = id.takeIf { it.isNotEmpty() }?.let { knownStreamSizesById[it] }
    if (knownBytes != null && knownBytes > 0L) {
        return formatAudioFileSize(knownBytes, isEstimate = false)
    }
    val estBytes = estimateAudioSizeBytes(
        durationSeconds = durationSeconds,
        bitrateBps = preferredBitrateKbps.coerceIn(32, 320) * 1000
    ) ?: return ""
    return formatAudioFileSize(estBytes, isEstimate = true)
}

fun MusicStreamResponse.resolveBestContentLengthBytes(preferredBitrateKbps: Int = 160): Long? {
    val targetBps = preferredBitrateKbps.coerceIn(32, 320) * 1000
    val withLength = streams.filter { (it.contentLength ?: 0L) > 0L }
    if (withLength.isEmpty()) return null
    return withLength
        .minByOrNull { kotlin.math.abs(it.bitrate - targetBps) }
        ?.contentLength
        ?.takeIf { it > 0L }
}
