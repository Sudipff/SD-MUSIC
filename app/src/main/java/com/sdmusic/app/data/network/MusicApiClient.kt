package com.sdmusic.app.data.network

import android.util.Log
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.core.error.AppException
import com.sdmusic.app.core.error.ErrorMapper
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.deeplink.ExternalMusicLink
import com.sdmusic.app.data.deeplink.ExternalMusicLinkParser
import com.sdmusic.app.data.deeplink.ResolvedExternalMusicMetadata
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.personalization.UserTasteAnalyzer
import com.sdmusic.app.data.personalization.UserTasteProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Standalone Kotlin port of the complete YouTube Music / YouTube Innertube,
 * JioSaavn full-track fallback, LRCLIB synced lyrics, and Discovery Feed engine.
 * Runs directly on-device with zero external backend server required.
 */
class MusicApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(API_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(API_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(API_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .build(),
    private val apiBaseUrl: String = BuildConfig.MUSIC_API_BASE_URL.trimEnd('/'),
    private val gaanaApiBaseUrl: String = GAANA_API_BASE_URL,
    val diskCacheStore: DiscoveryDiskCacheStore? = null,
    private val streamLogSink: (level: Int, tag: String, message: String) -> Unit = { level, tag, message ->
        Log.println(level, tag, message)
    }
) {
    companion object {
        private const val YTM_BASE = "https://music.youtube.com/youtubei/v1"
        private const val YT_BASE = "https://www.youtube.com/youtubei/v1"
        internal const val GAANA_API_BASE_URL = "https://gaana-api.sudipdebnathgff1.workers.dev/api"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val LRCLIB_USER_AGENT = "SDMusicAndroid/1.0"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private const val MAX_RECOMMENDATION_PAGES = 40

        private val VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{8,16}$")
        private val SAAVN_TRACK_ID_REGEX = Regex("^sv_[a-zA-Z0-9_-]{4,24}$")
        private val BROWSE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{4,80}$")
        private val PLAYLIST_ID_REGEX = Regex("^[a-zA-Z0-9_-]{4,100}$")
        private val DURATION_REGEX = Regex("^\\d{1,3}(:\\d{2}){1,2}$")
        private val YEAR_REGEX = Regex("^(19|20)\\d{2}$")
        private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val VIEWS_REGEX = Regex("views?|plays?|listeners?|subscribers?", RegexOption.IGNORE_CASE)
        private val TRACK_COUNT_REGEX = Regex("\\d+\\s*(songs?|tracks?|videos?)", RegexOption.IGNORE_CASE)
        private val LRC_TAG_REGEX = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?]")
        const val MAX_HOME_AUDIO_DURATION_SECONDS = 420

        private val COMPILATION_REGEX = Regex(
            "\\b(nonstop|non-stop|jukebox|mashup|1 hour|2 hour|3 hour|bass boosted|car music|full album|audio jukebox|back to back)\\b",
            RegexOption.IGNORE_CASE
        )
        private val LONG_DURATION_TITLE_REGEX = Regex(
            "\\b(?:[8-9]|\\d{2,})\\s*(?:min|mins|minutes?)\\b|\\b\\d+\\s*(?:hr|hrs|hours?)\\b",
            RegexOption.IGNORE_CASE
        )
        private val NON_MUSIC_SPAM_REGEX = Regex(
            "\\b(reaction|trailer|teaser|full movie|episode|status video|#shorts|ringtone|vlog|interview clip)\\b",
            RegexOption.IGNORE_CASE
        )
        private val KIDS_CONTENT_REGEX = Regex(
            "(?:\\b(?:nursery\\s+rhymes?|kids?\\s+(?:songs?|rhymes?|tv|music|stories|poems?|dance)|rhymes?\\s+for\\s+(?:kids|children|babies|toddlers)|children'?s?\\s+songs?|for\\s+(?:kids|toddlers|babies|preschoolers?)|baby\\s+songs?|abc\\s+songs?|phonics\\s+songs?|alphabet\\s+songs?|lullaby\\s+for\\s+(?:babies|kids)|bedtime\\s+stories|cartoon\\s+(?:songs?|rhymes?)|cocomelon|chuchu\\s*tv|pinkfong|baby\\s*shark|super\\s*simple\\s*songs?|little\\s*baby\\s*bum|looloo\\s*kids|babybus|infobells|jingle\\s*toons|cvs\\s*3d\\s*rhymes?|shemaroo\\s*kids|bal\\s*geet|bacchon\\s*ke\\s*(?:gaane|geet|songs?)|chhota\\s*bheem|motu\\s*patlu|peppa\\s*pig|wheels\\s*on\\s*the\\s*bus|twinkle\\s*twinkle|johny\\s*johny|humpty\\s*dumpty|old\\s*macdonald|baa\\s*baa\\s*black\\s*sheep|lakdi\\s*ki\\s*kathi|nani\\s*teri\\s*morni|aalu\\s*kachalu|chanda\\s*mama\\s*door\\s*ke|machli\\s*jal\\s*ki\\s*rani|ek\\s*mota\\s*hathi|poem\\s+for\\s+kids|bangla\\s+chora|bengali\\s+rhymes?|hindi\\s+rhymes?)\\b|ছোটদের\\s*ছড়া|বাচ্চাদের\\s*গান|শিশুদের\\s*গান|শিশুতোষ|আতা\\s*গাছে\\s*তোতা\\s*পাখি|আয়\\s*আয়\\s*চাঁদ\\s*মামা|চাঁদ\\s*মামা|হাঁটি\\s*হাঁটি\\s*পা\\s*পা|গোপাল\\s*ভাঁড়|ঠাকুরমার\\s*ঝুলি|সিসিমপুর|মীনা\\s*কার্টুন|ছড়ার\\s*গান|बाल\\s*गीत|बच्चों\\s*के\\s*गाने|बच्चों\\s*की\\s*कविता)",
            RegexOption.IGNORE_CASE
        )

        fun isKidsContent(item: MusicSearchItem): Boolean {
            if (KIDS_CONTENT_REGEX.containsMatchIn(item.title)) return true
            if (KIDS_CONTENT_REGEX.containsMatchIn(item.subtitle)) return true
            if (item.artists.any { KIDS_CONTENT_REGEX.containsMatchIn(it.name) }) return true
            return false
        }

        /**
         * Global filter for the main Home screen:
         * - Removes kids/nursery-rhyme audio and cards.
         * - Caps playable audio at 7 minutes (420s) and blocks long compilation/mix titles.
         * Non-kids playlists/albums/artists pass through.
         */
        fun isAllowedOnHomeFeed(item: MusicSearchItem): Boolean {
            if (isKidsContent(item)) return false
            if (item.type != MusicItemType.SONG && item.type != MusicItemType.VIDEO && item.videoId == null) {
                return true
            }
            val secs = item.durationSeconds?.takeIf { it > 0 } ?: parseDurationToSeconds(item.duration) ?: 0
            if (secs > MAX_HOME_AUDIO_DURATION_SECONDS) return false
            if (COMPILATION_REGEX.containsMatchIn(item.title) || LONG_DURATION_TITLE_REGEX.containsMatchIn(item.title)) {
                return false
            }
            return true
        }

        internal const val API_CONNECT_TIMEOUT_SECONDS = 30L
        internal const val API_READ_TIMEOUT_SECONDS = 30L
        internal const val API_WRITE_TIMEOUT_SECONDS = 30L
        internal const val STREAM_LOG_TAG = "SdMusicStream"

        internal fun classifyAudioStreamApiKind(request: Request): String? {
            val url = request.url
            val host = url.host.lowercase(Locale.US)
            val path = url.encodedPath.lowercase(Locale.US)
            return when {
                path.endsWith("/youtubei/v1/player") -> "innertube-player"
                path.endsWith("/api/stream") -> "worker-stream"
                path.endsWith("/api/proxy") -> "worker-proxy-probe"
                host.contains("jiosaavn.com") -> when (url.queryParameter("__call")) {
                    "song.generateAuthToken" -> "saavn-auth-token"
                    "search.getResults" -> "saavn-search"
                    else -> null
                }
                host.contains("audius.co") && path.contains("/tracks/search") -> "audius-search"
                host.contains("audius.co") && path.endsWith("/stream") -> "audius-stream"
                host.contains("gaana-api.sudipdebnathgff1.workers.dev") ||
                    host.contains("gaana-api-plum.vercel.app") -> when {
                    path.contains("/api/search") -> "gaana-search"
                    path.contains("/api/songs/") -> "gaana-song-detail"
                    path.contains("/api/stream") -> "gaana-stream"
                    else -> null
                }
                request.header("Range")?.startsWith("bytes=0-") == true -> "stream-probe"
                else -> null
            }
        }

        private val ALLOWED_MEDIA_HOST_SUFFIXES = listOf(
            ".googlevideo.com",
            "googlevideo.com",
            ".piped.kavin.rocks",
            ".pipedproxy.kavin.rocks",
            "pipedproxy.kavin.rocks",
            ".piped.adminforge.de",
            ".pipedproxy.adminforge.de",
            "pipedproxy.adminforge.de",
            ".piped.leptons.xyz",
            ".pipedproxy.leptons.xyz",
            "pipedproxy.leptons.xyz",
            ".saavncdn.com",
            "saavncdn.com",
            ".cdnsrv.jio.com",
            "cdnsrv.jio.com",
            ".jiosaavn.com",
            "jiosaavn.com",
            ".akamaized.net",
            "akamaized.net",
            ".gaana.com",
            "gaana.com",
            ".gaanacdn.com",
            "gaanacdn.com",
            ".audius.co",
            "audius.co",
            ".workers.dev"
        )

        private val YTM_FILTER_PARAMS = mapOf(
            "songs" to "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D",
            "videos" to "EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D",
            "albums" to "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D",
            "artists" to "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D",
            "playlists" to "EgWKAQIoAWoKEAkQChAFEAMQBA%3D%3D",
            "community_playlists" to "EgeKAQQoAEABagoQAxAEEAoQCRAF",
            "featured_playlists" to "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ%3D"
        )

        private val YT_FILTER_PARAMS = mapOf(
            "videos" to "EgIQAQ%3D%3D",
            "videos_most_viewed" to "CAMSAhAB",
            "channels" to "EgIQAg%3D%3D",
            "playlists" to "EgIQAw%3D%3D",
            "movies" to "EgIQBA%3D%3D",
            "live" to "EgJAAQ%3D%3D"
        )

        private data class DiscoveryFeedConfig(
            val label: String,
            val ytmQuery: String,
            val ytQuery: String
        )

        private val RECOMMENDATION_DISCOVERY_FEEDS = listOf(
            DiscoveryFeedConfig("Popular Right Now", "top global hits songs", "top hits official audio"),
            DiscoveryFeedConfig("Chill & Lo-Fi Vibes", "chill lofi beats study music", "chill lofi music mix"),
            DiscoveryFeedConfig("Bollywood & South Asian Hits", "top bollywood hindi songs", "latest bollywood hit songs"),
            DiscoveryFeedConfig("Indie & Alternative Gems", "indie alternative pop songs", "indie alternative music audio"),
            DiscoveryFeedConfig("Electronic & Synthwave", "electronic synthwave dance tracks", "synthwave electronic music"),
            DiscoveryFeedConfig("Hip-Hop & R&B Rotation", "trending hip hop rnb songs", "hip hop r&b official audio"),
            DiscoveryFeedConfig("Acoustic & Unplugged", "acoustic unplugged cover songs", "acoustic guitar vocal sessions"),
            DiscoveryFeedConfig("Late Night Drives", "midnight drive chill synth pop", "late night drive music playlist"),
            DiscoveryFeedConfig("Workout & High Energy", "workout gym motivation hits", "high energy workout music"),
            DiscoveryFeedConfig("Classic Rock & Anthems", "classic rock greatest hits", "classic rock anthems remastered"),
            DiscoveryFeedConfig("Cinematic & Focus Scores", "hans zimmer epic cinematic soundtrack", "cinematic instrumental soundtrack"),
            DiscoveryFeedConfig("K-Pop & Global Dance", "kpop hit songs dance", "kpop hits official audio"),
            DiscoveryFeedConfig("Latin & Afrobeats Grooves", "afrobeats latin pop hits", "afrobeats latin hits music"),
            DiscoveryFeedConfig("Soul, Jazz & Warm Vocals", "modern soul jazz vocals", "neo soul jazz chill music")
        )

        private val RECOMMENDATION_CYCLE_MODIFIERS = listOf("", "latest", "viral hits", "live session")

        private data class HomeMoodConfig(
            val label: String,
            val mixesQuery: String,
            val speedDialQuery: String,
            val listenTogetherQuery: String,
            val coversQuery: String,
            val communityQuery: String
        )

        private val HOME_MOOD_CONFIGS = mapOf(
            "all" to HomeMoodConfig(
                label = "All",
                mixesQuery = "top trending songs mix 2026",
                speedDialQuery = "popular global hit songs audio",
                listenTogetherQuery = "best duet hits collaborative songs",
                coversQuery = "acoustic cover remix hit songs",
                communityQuery = "top music hits playlist"
            ),
            "podcasts" to HomeMoodConfig(
                label = "Podcasts",
                mixesQuery = "popular music podcast episode audio",
                speedDialQuery = "trending podcast interview episode",
                listenTogetherQuery = "storytelling conversation podcast audio",
                coversQuery = "live studio session acoustic podcast",
                communityQuery = "best podcasts playlist"
            ),
            "feel-good" to HomeMoodConfig(
                label = "Feel good",
                mixesQuery = "feel good upbeat happy pop songs",
                speedDialQuery = "happy sunny pop hit songs",
                listenTogetherQuery = "feel good sing along party hits",
                coversQuery = "upbeat acoustic feel good cover",
                communityQuery = "feel good vibes playlist"
            ),
            "work-out" to HomeMoodConfig(
                label = "Work out",
                mixesQuery = "high energy workout gym music hits",
                speedDialQuery = "workout motivation pump up songs",
                listenTogetherQuery = "running cardio dance fitness hits",
                coversQuery = "workout gym edm remix hits",
                communityQuery = "workout gym motivation playlist"
            ),
            "relax" to HomeMoodConfig(
                label = "Relax",
                mixesQuery = "chill acoustic relax evening songs",
                speedDialQuery = "calm indie chill soft music",
                listenTogetherQuery = "warm acoustic evening chill songs",
                coversQuery = "chill lofi acoustic cover songs",
                communityQuery = "chill relax unwind playlist"
            ),
            "focus" to HomeMoodConfig(
                label = "Focus",
                mixesQuery = "lofi focus instrumental study beats",
                speedDialQuery = "ambient instrumental concentration music",
                listenTogetherQuery = "chillhop instrumental study beats",
                coversQuery = "piano instrumental cover hits",
                communityQuery = "deep focus study beats playlist"
            ),
            "party" to HomeMoodConfig(
                label = "Party",
                mixesQuery = "dance party club hits songs",
                speedDialQuery = "weekend dance pop party hits",
                listenTogetherQuery = "throwback party dance anthems",
                coversQuery = "dj dance remix hit songs",
                communityQuery = "dance party anthems playlist"
            ),
            "commute" to HomeMoodConfig(
                label = "Commute",
                mixesQuery = "road trip driving songs mix",
                speedDialQuery = "indie pop driving hit songs",
                listenTogetherQuery = "late night drive synth pop",
                coversQuery = "chill road trip remix songs",
                communityQuery = "road trip driving vibes playlist"
            ),
            "sleep" to HomeMoodConfig(
                label = "Sleep",
                mixesQuery = "deep sleep peaceful ambient lullaby music",
                speedDialQuery = "calm night sleep piano instrumental",
                listenTogetherQuery = "soft bedtime acoustic sleep songs",
                coversQuery = "slow dreamy lullaby ambient cover",
                communityQuery = "peaceful sleep music playlist"
            ),
            "energize" to HomeMoodConfig(
                label = "Energize",
                mixesQuery = "energetic upbeat pop dance hits",
                speedDialQuery = "high energy feel good boost songs",
                listenTogetherQuery = "energize morning pump up hits",
                coversQuery = "upbeat energetic edm pop remix",
                communityQuery = "energize boost hits playlist"
            ),
            "romance" to HomeMoodConfig(
                label = "Romance",
                mixesQuery = "romantic love songs acoustic",
                speedDialQuery = "slow romantic pop love ballads",
                listenTogetherQuery = "romantic duet love songs",
                coversQuery = "romantic acoustic guitar cover",
                communityQuery = "romantic love songs playlist"
            )
        )

        private val HOME_REFRESH_TRACK_MODIFIERS = listOf(
            "",
            "trending now",
            "new releases",
            "viral hits",
            "fresh picks",
            "late night vibes",
            "chart toppers",
            "live acoustic"
        )

        private val HOME_REFRESH_ARTIST_MODIFIERS = listOf(
            "popular",
            "trending",
            "rising",
            "top live",
            "featured",
            "indie",
            "charting",
            "new"
        )

        private val HOME_REFRESH_COMMUNITY_MODIFIERS = listOf(
            "",
            "2026",
            "official",
            "hits",
            "top",
            "curated",
            "best",
            "essential"
        )

        private val SPOTLIGHT_DESCRIPTIONS = mapOf(
            "all" to "Curated rotation blending trending tracks, fresh singles, and instant-play mixes.",
            "podcasts" to "Standout conversations, artist interviews, and studio sessions ready to queue.",
            "feel-good" to "Bright hooks, sunny choruses, and upbeat rhythms built to lift the room.",
            "work-out" to "High-tempo anthems and driving beats paced for peak energy.",
            "relax" to "Warm acoustic cuts and unhurried melodies for winding down.",
            "sleep" to "Gentle night-time textures, soft acoustics, and tranquil instrumentals for rest.",
            "energize" to "Vibrant beats and uplifting choruses designed to recharge your mood.",
            "focus" to "Steady instrumental textures and low-distraction beats for deep work.",
            "party" to "Crowd-ready hooks, club remixes, and nonstop dancefloor momentum.",
            "commute" to "Smooth driving tracks and indie staples tailored for the road.",
            "romance" to "Intimate vocals, timeless duets, and late-night ballads."
        )

        private val LANGUAGE_SCRIPT_TESTS: Map<String, Regex> = mapOf(
            "bengali" to Regex("[\\u0980-\\u09FF]|\\bbengali\\b|\\bbangla\\b|\\btollywood\\b|\\brakib\\b|\\brabindra\\b", RegexOption.IGNORE_CASE),
            "hindi" to Regex("[\\u0900-\\u097F]|\\bhindi\\b|\\bbollywood\\b|\\bdes[iy]\\b", RegexOption.IGNORE_CASE),
            "punjabi" to Regex("[\\u0A00-\\u0A7F]|\\bpunjabi\\b|\\bpollywood\\b|\\bbhangra\\b", RegexOption.IGNORE_CASE),
            "tamil" to Regex("[\\u0B80-\\u0BFF]|\\btamil\\b|\\bkollywood\\b", RegexOption.IGNORE_CASE),
            "telugu" to Regex("[\\u0C00-\\u0C7F]|\\btelugu\\b|\\btollywood\\b", RegexOption.IGNORE_CASE),
            "marathi" to Regex("[\\u0900-\\u097F]|\\bmarathi\\b", RegexOption.IGNORE_CASE),
            "bhojpuri" to Regex("[\\u0900-\\u097F]|\\bbhojpuri\\b", RegexOption.IGNORE_CASE),
            "urdu" to Regex("[\\u0600-\\u06FF]|\\burdu\\b|\\bghazal\\b|\\bqawwali\\b", RegexOption.IGNORE_CASE),
            "arabic" to Regex("[\\u0600-\\u06FF]|\\barabic\\b|\\bhabibi\\b|\\bkhaleeji\\b", RegexOption.IGNORE_CASE),
            "spanish" to Regex("\\bspanish\\b|\\bespa[nñ]ol\\b|\\blatino\\b|\\breggaeton\\b", RegexOption.IGNORE_CASE),
            "korean" to Regex("[\\uAC00-\\uD7AF\\u1100-\\u11FF]|\\bkorean\\b|\\bk-pop\\b|\\bkpop\\b", RegexOption.IGNORE_CASE),
            "japanese" to Regex("[\\u3040-\\u30FF\\u4E00-\\u9FAF]|\\bjapanese\\b|\\bj-pop\\b|\\banime\\b", RegexOption.IGNORE_CASE),
            "english" to Regex("\\benglish\\b", RegexOption.IGNORE_CASE)
        )

        private val LANGUAGE_MAP = MUSIC_LANGUAGE_OPTIONS.associateBy { it.id }

        fun isValidVideoId(id: String?): Boolean =
            !id.isNullOrBlank() && (VIDEO_ID_REGEX.matches(id) || SAAVN_TRACK_ID_REGEX.matches(id))
        fun isValidBrowseId(id: String?): Boolean = !id.isNullOrBlank() && BROWSE_ID_REGEX.matches(id)
        fun isValidPlaylistId(id: String?): Boolean = !id.isNullOrBlank() && PLAYLIST_ID_REGEX.matches(id)

        fun isSafeMediaUrl(rawUrl: String?): Boolean {
            if (rawUrl.isNullOrBlank() || rawUrl.length > 4000) return false
            return try {
                val uri = URI(rawUrl)
                if (!uri.scheme.equals("https", ignoreCase = true)) return false
                if (!uri.userInfo.isNullOrEmpty()) return false
                val host = uri.host?.lowercase() ?: return false
                if (host == "localhost" || host.endsWith(".local")) return false
                val cleanHost = host.trim('[', ']')
                if (IPV4_REGEX.matches(cleanHost) || cleanHost.contains(":")) return false
                ALLOWED_MEDIA_HOST_SUFFIXES.any { suffix ->
                    if (suffix.startsWith(".")) host.endsWith(suffix) else host == suffix
                }
            } catch (_: Exception) {
                false
            }
        }

        fun isSafeWorkerMediaUrl(rawUrl: String?): Boolean {
            if (rawUrl.isNullOrBlank() || rawUrl.length > 4000) return false
            return try {
                val uri = URI(rawUrl)
                if (!uri.scheme.equals("https", ignoreCase = true)) return false
                if (!uri.userInfo.isNullOrEmpty()) return false
                val host = uri.host?.lowercase() ?: return false
                if (host == "localhost" || host.endsWith(".local") || !host.contains('.')) return false
                val cleanHost = host.trim('[', ']')
                if (IPV4_REGEX.matches(cleanHost) || cleanHost.contains(":")) return false
                true
            } catch (_: Exception) {
                false
            }
        }

        fun parseDurationToSeconds(duration: String?): Int? {
            val cleaned = duration?.trim() ?: return null
            if (!DURATION_REGEX.matches(cleaned)) return null
            val parts = cleaned.split(":").mapNotNull { it.toIntOrNull() }
            return when (parts.size) {
                2 -> parts[0] * 60 + parts[1]
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                else -> null
            }
        }

        fun parseLrcLyrics(lrc: String): List<SyncedLyricLine> {
            val lines = mutableListOf<SyncedLyricLine>()
            for (raw in lrc.split(Regex("\\r?\\n"))) {
                val timestamps = mutableListOf<Long>()
                for (match in LRC_TAG_REGEX.findAll(raw)) {
                    val mins = match.groupValues[1].toLongOrNull() ?: continue
                    val secs = match.groupValues[2].toLongOrNull() ?: continue
                    val fracRaw = match.groupValues[3]
                    val ms = when {
                        fracRaw.isEmpty() -> 0L
                        fracRaw.length == 1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                        fracRaw.length == 2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                        else -> fracRaw.take(3).toLongOrNull() ?: 0L
                    }
                    timestamps.add((mins * 60L + secs) * 1000L + ms)
                }
                if (timestamps.isEmpty()) continue
                val text = raw.replace(LRC_TAG_REGEX, "").trim().ifEmpty { "♪" }
                for (timeMs in timestamps) {
                    lines.add(SyncedLyricLine(timeMs = timeMs, timeSec = timeMs / 1000.0, text = text))
                }
            }
            lines.sortBy { it.timeMs }
            return lines
        }

        internal fun normalizeImageUrl(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            return when {
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("http://", ignoreCase = true) -> "https://${trimmed.substring(7)}"
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                else -> ""
            }
        }

        internal fun extractBestThumbnailUrl(thumbContainer: Any?, fallbackVideoId: String? = null): String {
            var bestUrl = ""
            var bestScore = -1L

            fun considerCandidate(rawUrl: String, width: Int, height: Int) {
                val normalized = normalizeImageUrl(rawUrl)
                if (normalized.isEmpty()) return
                val score = when {
                    width > 0 && height > 0 -> width.toLong() * height.toLong()
                    width > 0 -> width.toLong()
                    else -> 0L
                }
                if (score >= bestScore) {
                    bestScore = score
                    bestUrl = normalized
                }
            }

            fun inspect(node: Any?, depth: Int) {
                if (node == null || depth > 5) return
                when (node) {
                    is JSONArray -> {
                        for (i in 0 until node.length()) {
                            when (val elem = node.opt(i)) {
                                is String -> considerCandidate(elem, 0, 0)
                                is JSONObject -> {
                                    if (elem.has("url")) {
                                        considerCandidate(
                                            elem.optString("url", ""),
                                            elem.optInt("width", 0),
                                            elem.optInt("height", 0)
                                        )
                                    } else {
                                        inspect(elem, depth + 1)
                                    }
                                }
                            }
                        }
                    }
                    is JSONObject -> {
                        if (node.has("url")) {
                            considerCandidate(
                                node.optString("url", ""),
                                node.optInt("width", 0),
                                node.optInt("height", 0)
                            )
                        }
                        val subArrays = listOf(
                            node.optJSONArray("thumbnails")
                        )
                        for (arr in subArrays) {
                            if (arr != null) inspect(arr, depth + 1)
                        }
                        val nestedKeys = listOf(
                            "musicThumbnailRenderer",
                            "croppedSquareThumbnailRenderer",
                            "playlistCustomThumbnailRenderer",
                            "collageThumbnailRenderer",
                            "musicCollageThumbnailRenderer",
                            "thumbnailRenderer",
                            "foregroundThumbnail",
                            "thumbnail",
                            "backgroundThumbnail"
                        )
                        for (key in nestedKeys) {
                            node.optJSONObject(key)?.let { nested ->
                                inspect(nested, depth + 1)
                            }
                        }
                    }
                }
            }

            inspect(thumbContainer, 0)
            if (bestUrl.isNotEmpty()) {
                return bestUrl
            }
            if (isValidVideoId(fallbackVideoId)) {
                return "https://i.ytimg.com/vi/$fallbackVideoId/hqdefault.jpg"
            }
            return ""
        }
    }

    private val ytmSearchCache = TtlLruCache<String, MusicSearchResponse>(150, 3 * 60_000L)
    private val ytSearchCache = TtlLruCache<String, MusicSearchResponse>(150, 3 * 60_000L)
    private val suggestionCache = TtlLruCache<String, List<String>>(250, 5 * 60_000L)
    private val recommendationCache = TtlLruCache<String, MusicRecommendationsResponse>(120, 5 * 60_000L)
    private val discoverCache = TtlLruCache<String, MusicDiscoverResponse>(120, 5 * 60_000L)
    private val metadataCache = TtlLruCache<String, MusicTrackMetadataResponse>(160, 10 * 60_000L)
    internal val streamCacheTtlMs: Long = 4 * 60_000L
    private val streamCache = TtlLruCache<String, MusicStreamResponse>(64, streamCacheTtlMs)
    private val workerCooldownUntilMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val blockedSaavnHostUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun evictStreamCache(videoId: String) {
        if (videoId.isNotBlank()) {
            streamCache.remove(videoId)
        }
    }

    fun cacheResolvedStream(videoId: String, response: MusicStreamResponse) {
        if (videoId.isNotBlank() && response.streams.isNotEmpty()) {
            streamCache.put(videoId, response)
        }
    }

    fun clearInMemoryCaches() {
        ytmSearchCache.clear()
        ytSearchCache.clear()
        suggestionCache.clear()
        recommendationCache.clear()
        discoverCache.clear()
        workerCooldownUntilMs.set(0L)
        blockedSaavnHostUntilMs.clear()
        metadataCache.clear()
        streamCache.clear()
    }

    fun clearHttpCache() {
        runCatching { httpClient.cache?.evictAll() }
    }

    internal class AudioStreamTimingInterceptor(
        private val logSink: (level: Int, tag: String, message: String) -> Unit
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val streamKind = classifyAudioStreamApiKind(request)
                ?: return chain.proceed(request)

            val startNs = System.nanoTime()
            val method = request.method
            val host = request.url.host.lowercase(Locale.US)
            val path = request.url.encodedPath
            return try {
                val response = chain.proceed(request)
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                val formattedMs = String.format(Locale.US, "%.1f", elapsedMs)
                val level = if (response.isSuccessful) Log.INFO else Log.WARN
                logSink(
                    level,
                    STREAM_LOG_TAG,
                    "[AudioStreamTiming] kind=$streamKind method=$method host=$host path=$path status=${response.code} responseTimeMs=$formattedMs"
                )
                response
            } catch (err: Throwable) {
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                val formattedMs = String.format(Locale.US, "%.1f", elapsedMs)
                logSink(
                    Log.WARN,
                    STREAM_LOG_TAG,
                    "[AudioStreamTiming] kind=$streamKind method=$method host=$host path=$path status=ERROR error=${err::class.java.simpleName} responseTimeMs=$formattedMs"
                )
                throw err
            }
        }
    }

    private val streamTimingInterceptor = AudioStreamTimingInterceptor(streamLogSink)

    private val meteredHttpClient: OkHttpClient = httpClient.newBuilder().apply {
        val existing = interceptors().toList()
        if (existing.none { it is AudioStreamTimingInterceptor }) {
            interceptors().clear()
            addInterceptor(streamTimingInterceptor)
            existing.forEach { addInterceptor(it) }
        }
    }.build()

    internal val configuredConnectTimeoutMillis: Int
        get() = meteredHttpClient.connectTimeoutMillis

    internal val configuredReadTimeoutMillis: Int
        get() = meteredHttpClient.readTimeoutMillis

    internal val configuredWriteTimeoutMillis: Int
        get() = meteredHttpClient.writeTimeoutMillis

    internal val circuitBreaker: HostCircuitBreaker = HostCircuitBreaker()

    private val probeHttpClient: OkHttpClient by lazy {
        meteredHttpClient.newBuilder()
            .cache(null)
            .connectTimeout(6_000L, TimeUnit.MILLISECONDS)
            .readTimeout(8_000L, TimeUnit.MILLISECONDS)
            .writeTimeout(6_000L, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val next = if (req.header("Accept-Encoding") == null) {
                    req.newBuilder().header("Accept-Encoding", "identity").build()
                } else {
                    req
                }
                chain.proceed(next)
            }
            .build()
    }

    @Volatile
    private var cachedVisitorData: Pair<String, Long>? = null

    private enum class StreamProbeResult {
        REACHABLE,
        BLOCKED,
        NOT_FOUND,
        FAILED
    }

    private fun safeLogHost(rawUrl: String): String =
        runCatching { URI(rawUrl).host?.lowercase().orEmpty() }.getOrDefault("invalid-url")

    private fun resolveStreamHeaders(rawUrl: String): Map<String, String> {
        val headers = linkedMapOf(
            "User-Agent" to USER_AGENT,
            "Accept" to "*/*"
        )
        val parsed = runCatching { URI(rawUrl) }.getOrNull() ?: return headers
        val host = parsed.host?.lowercase().orEmpty()
        if (!host.endsWith("googlevideo.com")) return headers
        val query = parsed.rawQuery.orEmpty()
        val path = parsed.rawPath.orEmpty()
        val cParam = (
            Regex("(?:^|&)c=([^&]+)", RegexOption.IGNORE_CASE).find(query)?.groupValues?.getOrNull(1)
                ?: Regex("(?:^|/)c/([^/]+)(?:/|$)", RegexOption.IGNORE_CASE).find(path)?.groupValues?.getOrNull(1)
            )?.uppercase()
        when (cParam) {
            "IOS" -> {
                headers["User-Agent"] =
                    "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
            }
            "ANDROID" -> {
                headers["User-Agent"] =
                    "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
            }
            "ANDROID_VR" -> {
                headers["User-Agent"] =
                    "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            }
            "ANDROID_MUSIC" -> {
                headers["User-Agent"] =
                    "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 11) gzip"
            }
            "MWEB" -> {
                headers["User-Agent"] =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                headers["Origin"] = "https://www.youtube.com"
                headers["Referer"] = "https://www.youtube.com/"
            }
            "WEB_REMIX" -> {
                headers["Origin"] = "https://music.youtube.com"
                headers["Referer"] = "https://music.youtube.com/"
            }
            "WEB", "WEB_EMBEDDED_PLAYER" -> {
                headers["Origin"] = "https://www.youtube.com"
                headers["Referer"] = "https://www.youtube.com/"
            }
            "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> {
                headers["User-Agent"] = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
                headers["Origin"] = "https://www.youtube.com"
                headers["Referer"] = "https://www.youtube.com/"
            }
        }
        return headers
    }

    private suspend inline fun <T> Call.awaitResponse(
        crossinline parser: (Response) -> T
    ): T = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isActive) return
                if (call.isCanceled()) {
                    cont.resumeWithException(CancellationException("HTTP call cancelled", e))
                } else {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use { parser(it) }
                    if (cont.isActive) {
                        cont.resume(result)
                    }
                } catch (e: CancellationException) {
                    if (cont.isActive) cont.resumeWithException(e)
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWithException(t)
                }
            }
        })
    }

    private suspend fun probeStreamStatus(
        rawUrl: String,
        allowWorkerHost: Boolean = false,
        sendRange: Boolean = true
    ): StreamProbeResult {
        val isSafe = if (allowWorkerHost) isSafeWorkerMediaUrl(rawUrl) else isSafeMediaUrl(rawUrl)
        if (!isSafe) return StreamProbeResult.BLOCKED
        val reqBuilder = Request.Builder()
            .url(rawUrl)
            .apply {
                if (sendRange) header("Range", "bytes=0-1023")
            }
            .get()
        for ((k, v) in resolveStreamHeaders(rawUrl)) {
            reqBuilder.header(k, v)
        }
        return try {
            probeHttpClient.newCall(reqBuilder.build()).awaitResponse { response ->
                when {
                    response.code == 404 -> {
                        Log.w(
                            STREAM_LOG_TAG,
                            "Stream probe rejected HTTP 404 host=${safeLogHost(rawUrl)}"
                        )
                        StreamProbeResult.NOT_FOUND
                    }
                    response.code == 403 || response.code == 410 -> {
                        Log.w(
                            STREAM_LOG_TAG,
                            "Stream probe rejected HTTP ${response.code} host=${safeLogHost(rawUrl)}"
                        )
                        StreamProbeResult.BLOCKED
                    }
                    !response.isSuccessful -> {
                        Log.w(
                            STREAM_LOG_TAG,
                            "Stream probe failed HTTP ${response.code} host=${safeLogHost(rawUrl)}"
                        )
                        StreamProbeResult.FAILED
                    }
                    else -> {
                        val body = response.body ?: return@awaitResponse StreamProbeResult.FAILED
                        val firstByte = body.byteStream().read()
                        if (firstByte >= 0) StreamProbeResult.REACHABLE else StreamProbeResult.FAILED
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            StreamProbeResult.FAILED
        }
    }

    private suspend fun probeStreamReachable(rawUrl: String): Boolean =
        probeStreamStatus(rawUrl) == StreamProbeResult.REACHABLE

    private fun encodeUrl(value: String): String = URLEncoder.encode(value, "UTF-8")

    private suspend fun executeGetText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        bypassHttpCache: Boolean = false
    ): String {
        if (!circuitBreaker.allowRequest(url)) {
            throw AppException.HttpStatusException(
                statusCode = 503,
                endpoint = url,
                message = "Service temporarily paused after repeated failures. Retrying shortly."
            )
        }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", headers["User-Agent"] ?: USER_AGENT)
        if (bypassHttpCache) {
            builder.cacheControl(CacheControl.FORCE_NETWORK)
        }
        for ((k, v) in headers) {
            if (!k.equals("User-Agent", ignoreCase = true)) {
                builder.header(k, v)
            }
        }
        try {
            return meteredHttpClient.newCall(builder.build()).awaitResponse { response ->
                if (!response.isSuccessful) {
                    if (HostCircuitBreaker.isTransientHttpStatus(response.code)) {
                        circuitBreaker.recordFailure(url)
                    } else {
                        circuitBreaker.recordSuccess(url)
                    }
                    throw AppException.HttpStatusException(
                        statusCode = response.code,
                        endpoint = url
                    )
                }
                circuitBreaker.recordSuccess(url)
                response.body?.string() ?: ""
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppException) {
            throw e
        } catch (e: SocketTimeoutException) {
            circuitBreaker.recordFailure(url)
            throw AppException.TimeoutException(cause = e)
        } catch (e: InterruptedIOException) {
            circuitBreaker.recordFailure(url)
            throw AppException.TimeoutException(cause = e)
        } catch (e: IOException) {
            circuitBreaker.recordFailure(url)
            throw AppException.NetworkException(cause = e)
        }
    }

    private suspend fun executeGetJson(
        url: String,
        headers: Map<String, String> = emptyMap(),
        bypassHttpCache: Boolean = false
    ): JSONObject {
        val text = executeGetText(url, headers, bypassHttpCache)
        return try {
            JSONObject(text.ifBlank { "{}" })
        } catch (e: JSONException) {
            throw AppException.ContentParseException(cause = e)
        }
    }

    private suspend fun executePostJson(
        url: String,
        payload: JSONObject,
        headers: Map<String, String>
    ): JSONObject {
        if (!circuitBreaker.allowRequest(url)) {
            throw AppException.HttpStatusException(
                statusCode = 503,
                endpoint = url,
                message = "Service temporarily paused after repeated failures. Retrying shortly."
            )
        }
        val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
        val builder = Request.Builder()
            .url(url)
            .post(body)
            .header("Content-Type", "application/json")
        for ((k, v) in headers) {
            builder.header(k, v)
        }
        try {
            return meteredHttpClient.newCall(builder.build()).awaitResponse { response ->
                if (!response.isSuccessful) {
                    if (HostCircuitBreaker.isTransientHttpStatus(response.code)) {
                        circuitBreaker.recordFailure(url)
                    } else {
                        circuitBreaker.recordSuccess(url)
                    }
                    throw AppException.HttpStatusException(
                        statusCode = response.code,
                        endpoint = url
                    )
                }
                circuitBreaker.recordSuccess(url)
                val raw = response.body?.string() ?: "{}"
                try {
                    JSONObject(raw.ifBlank { "{}" })
                } catch (e: JSONException) {
                    throw AppException.ContentParseException(cause = e)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppException) {
            throw e
        } catch (e: SocketTimeoutException) {
            circuitBreaker.recordFailure(url)
            throw AppException.TimeoutException(cause = e)
        } catch (e: InterruptedIOException) {
            circuitBreaker.recordFailure(url)
            throw AppException.TimeoutException(cause = e)
        } catch (e: IOException) {
            circuitBreaker.recordFailure(url)
            throw AppException.NetworkException(cause = e)
        }
    }

    private suspend fun fetchWorkerJson(
        pathAndQuery: String,
        bypassHttpCache: Boolean = false
    ): JSONObject? {
        if (apiBaseUrl.isBlank()) return null
        return try {
            executeGetJson(
                url = "$apiBaseUrl$pathAndQuery",
                headers = mapOf("User-Agent" to LRCLIB_USER_AGENT),
                bypassHttpCache = bypassHttpCache
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppException.HttpStatusException) {
            if (e.statusCode == 403 || e.statusCode == 404 || e.statusCode == 410) {
                workerCooldownUntilMs.set(System.currentTimeMillis() + 5 * 60_000L)
            }
            Log.w(
                STREAM_LOG_TAG,
                "Worker API HTTP ${e.statusCode} path=${pathAndQuery.substringBefore('?')}"
            )
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseWorkerTrackItems(
        array: JSONArray?,
        defaultType: MusicItemType
    ): List<MusicSearchItem> {
        val out = mutableListOf<MusicSearchItem>()
        for (obj in jsonArrayToObjectList(array)) {
            if (!obj.optBoolean("playable", true) || obj.optBoolean("unavailable", false)) continue
            val vid = obj.optString("videoId", "").trim().takeIf(::isValidVideoId) ?: continue
            val title = obj.optString("title", "").trim().ifEmpty { "Unknown" }
            val artist = obj.optString("artist", "").trim().ifEmpty { "Unknown Artist" }
            val duration = obj.optString("duration", "").trim().takeIf { it.isNotEmpty() }
            val views = obj.optString("views", "").trim().takeIf { it.isNotEmpty() }
            val thumbnail = normalizeImageUrl(obj.optString("thumbnail", ""))
                .ifEmpty { "https://i.ytimg.com/vi/$vid/hqdefault.jpg" }
            out.add(
                MusicSearchItem(
                    type = defaultType,
                    videoId = vid,
                    title = title,
                    subtitle = artist,
                    artists = listOf(MusicArtistRef(name = artist)),
                    duration = duration,
                    durationSeconds = parseDurationToSeconds(duration),
                    thumbnail = thumbnail,
                    views = views
                )
            )
        }
        return out
    }

    private suspend fun postYtmInnertube(endpoint: String, body: JSONObject): JSONObject {
        val client = JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", "1.20241120.01.00")
            put("hl", "en")
            put("gl", "US")
        }
        val payload = JSONObject(body.toString()).apply {
            put("context", JSONObject().put("client", client))
        }
        return executePostJson(
            url = "$YTM_BASE/$endpoint?prettyPrint=false",
            payload = payload,
            headers = mapOf(
                "User-Agent" to USER_AGENT,
                "Origin" to "https://music.youtube.com",
                "Referer" to "https://music.youtube.com/",
                "Accept-Language" to "en-US,en;q=0.9"
            )
        )
    }

    private suspend fun postYtInnertube(
        endpoint: String,
        body: JSONObject,
        clientOverride: JSONObject? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        sendBrowserHeaders: Boolean = true,
        baseUrl: String = YT_BASE,
        thirdPartyEmbedUrl: String? = null
    ): JSONObject {
        val client = clientOverride ?: JSONObject().apply {
            put("clientName", "WEB")
            put("clientVersion", "2.20241120.01.00")
            put("hl", "en")
            put("gl", "US")
        }
        val contextObj = JSONObject().put("client", client).apply {
            if (!thirdPartyEmbedUrl.isNullOrBlank()) {
                put("thirdParty", JSONObject().put("embedUrl", thirdPartyEmbedUrl))
            }
        }
        val payload = JSONObject(body.toString()).apply {
            put("context", contextObj)
        }
        val headers = mutableMapOf(
            "User-Agent" to (extraHeaders["User-Agent"] ?: USER_AGENT),
            "Accept-Language" to "en-US,en;q=0.9"
        )
        if (sendBrowserHeaders) {
            val origin = if (baseUrl == YTM_BASE) "https://music.youtube.com" else "https://www.youtube.com"
            headers["Origin"] = origin
            headers["Referer"] = "$origin/"
        }
        headers.putAll(extraHeaders)
        return executePostJson(
            url = "$baseUrl/$endpoint?prettyPrint=false",
            payload = payload,
            headers = headers
        )
    }

    // -------------------------------------------------------------------------
    // Innertube JSON Parsing Helpers
    // -------------------------------------------------------------------------

    private fun getRunsText(node: Any?): String {
        if (node == null) return ""
        if (node is String) return node
        if (node !is JSONObject) return ""
        val simple = node.optString("simpleText", "")
        if (simple.isNotEmpty()) return simple
        val runs = node.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            val text = runs.optJSONObject(i)?.optString("text", "") ?: ""
            sb.append(text)
        }
        return sb.toString()
    }

    private fun getBestThumbnail(thumbContainer: Any?, fallbackVideoId: String? = null): String =
        extractBestThumbnailUrl(thumbContainer, fallbackVideoId)

    private fun extractBrowseId(nav: JSONObject?): String? {
        val id = nav?.optJSONObject("browseEndpoint")?.optString("browseId", "")?.trim()
        return if (!id.isNullOrEmpty()) id else null
    }

    private fun extractPageType(nav: JSONObject?): String {
        return nav?.optJSONObject("browseEndpoint")
            ?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType", "")
            ?: ""
    }

    private fun extractVideoId(node: JSONObject?): String? {
        if (node == null) return null
        val candidates = listOf(
            node.optJSONObject("playlistItemData")?.optString("videoId", ""),
            node.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId", ""),
            node.optJSONObject("navigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId", ""),
            node.optJSONObject("watchEndpoint")?.optString("videoId", "")
        )
        return candidates.firstOrNull { isValidVideoId(it) }
    }

    private fun extractPlaylistId(node: JSONObject?): String? {
        if (node == null) return null
        val candidates = listOf(
            node.optJSONObject("navigationEndpoint")
                ?.optJSONObject("watchPlaylistEndpoint")
                ?.optString("playlistId", ""),
            node.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchPlaylistEndpoint")
                ?.optString("playlistId", ""),
            node.optJSONObject("navigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("playlistId", "")
        )
        for (c in candidates) {
            val trimmed = c?.trim().orEmpty()
            if (trimmed.isNotEmpty()) return trimmed
        }
        val browseId = extractBrowseId(node.optJSONObject("navigationEndpoint"))
        if (browseId != null && browseId.startsWith("VL")) {
            return browseId.removePrefix("VL")
        }
        return null
    }

    private fun hasExplicitBadge(badges: JSONArray?): Boolean {
        if (badges == null) return false
        for (i in 0 until badges.length()) {
            val b = badges.optJSONObject(i)?.optJSONObject("musicInlineBadgeRenderer") ?: continue
            val iconType = b.optJSONObject("icon")?.optString("iconType", "")
            val accLabel = b.optJSONObject("accessibilityData")
                ?.optJSONObject("accessibilityData")
                ?.optString("label", "")
            if (iconType == "MUSIC_EXPLICIT_BADGE" || accLabel == "Explicit") return true
        }
        return false
    }

    private fun isIgnoredSeparator(text: String): Boolean {
        val t = text.trim()
        return t.isEmpty() || t == "•" || t == "·" || t == "," || t == "&" || t == "-"
    }

    private data class ParsedMeta(
        val artists: List<MusicArtistRef>,
        val album: MusicAlbumRef?,
        val duration: String?,
        val year: String?,
        val views: String?,
        val trackCount: String?,
        val typeHint: MusicItemType?
    )

    private fun parseMetaRuns(runs: List<JSONObject>): ParsedMeta {
        val artists = mutableListOf<MusicArtistRef>()
        var album: MusicAlbumRef? = null
        var duration: String? = null
        var year: String? = null
        var views: String? = null
        var trackCount: String? = null
        var typeHint: MusicItemType? = null

        for (run in runs) {
            val text = run.optString("text", "").trim()
            if (isIgnoredSeparator(text)) continue

            val lower = text.lowercase()
            val nav = run.optJSONObject("navigationEndpoint")
            val browseId = extractBrowseId(nav)
            val pageType = extractPageType(nav)

            when (lower) {
                "song" -> { typeHint = MusicItemType.SONG; continue }
                "video" -> { typeHint = MusicItemType.VIDEO; continue }
                "album", "ep", "single" -> { typeHint = MusicItemType.ALBUM; continue }
                "artist" -> { typeHint = MusicItemType.ARTIST; continue }
                "playlist", "community playlist" -> { typeHint = MusicItemType.PLAYLIST; continue }
            }

            if (DURATION_REGEX.matches(text)) { duration = text; continue }
            if (YEAR_REGEX.matches(text)) { year = text; continue }
            if (VIEWS_REGEX.containsMatchIn(text)) { views = text; continue }
            if (TRACK_COUNT_REGEX.containsMatchIn(text)) { trackCount = text; continue }

            if (pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId?.startsWith("MPREb_") == true) {
                album = MusicAlbumRef(name = text, browseId = browseId)
                continue
            }

            if (
                pageType == "MUSIC_PAGE_TYPE_ARTIST" ||
                pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL" ||
                browseId?.startsWith("UC") == true
            ) {
                if (artists.none { it.name == text }) {
                    artists.add(MusicArtistRef(name = text, browseId = browseId))
                }
                continue
            }

            if (browseId == null && artists.isEmpty() && text.firstOrNull()?.isDigit() == false) {
                artists.add(MusicArtistRef(name = text))
            }
        }

        return ParsedMeta(artists, album, duration, year, views, trackCount, typeHint)
    }

    private fun jsonArrayToObjectList(arr: JSONArray?): List<JSONObject> {
        if (arr == null) return emptyList()
        val out = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let(out::add)
        }
        return out
    }

    private fun parseYtmResponsiveListItem(
        renderer: JSONObject?,
        shelfTitle: String = ""
    ): MusicSearchItem? {
        if (renderer == null) return null
        val displayPolicy = renderer.optString("itemRendererDisplayPolicy", "")
            .ifEmpty { renderer.optString("musicItemRendererDisplayPolicy", "") }
        if (displayPolicy == "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT") return null
        val flexColumns = jsonArrayToObjectList(renderer.optJSONArray("flexColumns"))
        val fixedColumns = jsonArrayToObjectList(renderer.optJSONArray("fixedColumns"))

        val titleCol = flexColumns.firstOrNull()
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
        val title = getRunsText(titleCol).trim()
        if (title.isEmpty()) return null

        val titleRunNav = titleCol?.optJSONArray("runs")?.optJSONObject(0)?.optJSONObject("navigationEndpoint")
        val videoId = extractVideoId(renderer)
            ?: titleRunNav?.optJSONObject("watchEndpoint")?.optString("videoId", "")?.takeIf(::isValidVideoId)
        val browseId = extractBrowseId(renderer.optJSONObject("navigationEndpoint"))
            ?: extractBrowseId(titleRunNav)
        val pageType = extractPageType(renderer.optJSONObject("navigationEndpoint"))
            .ifEmpty { extractPageType(titleRunNav) }
        val playlistId = extractPlaylistId(renderer)

        val metaRuns = mutableListOf<JSONObject>()
        for (i in 1 until flexColumns.size) {
            val r = flexColumns[i]
                .optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")
            metaRuns.addAll(jsonArrayToObjectList(r))
        }
        val parsedMeta = parseMetaRuns(metaRuns)

        var duration = parsedMeta.duration
        if (duration == null) {
            for (fc in fixedColumns) {
                val t = getRunsText(
                    fc.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text")
                ).trim()
                if (DURATION_REGEX.matches(t)) {
                    duration = t
                    break
                }
            }
        }

        val shelfLower = shelfTitle.lowercase()
        val type: MusicItemType = when {
            pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId?.startsWith("MPREb_") == true -> MusicItemType.ALBUM
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || (browseId?.startsWith("UC") == true && videoId == null) -> MusicItemType.ARTIST
            pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || browseId?.startsWith("VL") == true || (playlistId != null && videoId == null) -> MusicItemType.PLAYLIST
            shelfLower.contains("video") -> MusicItemType.VIDEO
            shelfLower.contains("album") || shelfLower.contains("single") -> MusicItemType.ALBUM
            shelfLower.contains("artist") -> MusicItemType.ARTIST
            shelfLower.contains("playlist") -> MusicItemType.PLAYLIST
            videoId != null -> if (parsedMeta.typeHint == MusicItemType.VIDEO) MusicItemType.VIDEO else MusicItemType.SONG
            else -> parsedMeta.typeHint ?: MusicItemType.SONG
        }
        if ((type == MusicItemType.SONG || type == MusicItemType.VIDEO) && videoId == null) {
            return null
        }

        val subtitle = flexColumns.drop(1)
            .map {
                getRunsText(
                    it.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
                ).trim()
            }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
            .ifEmpty { parsedMeta.artists.joinToString(", ") { it.name } }

        return MusicSearchItem(
            type = type,
            videoId = videoId,
            browseId = browseId,
            playlistId = playlistId,
            title = title,
            subtitle = subtitle,
            artists = parsedMeta.artists,
            album = parsedMeta.album,
            duration = duration,
            durationSeconds = parseDurationToSeconds(duration),
            thumbnail = getBestThumbnail(
                renderer.optJSONObject("thumbnail") ?: renderer.optJSONObject("thumbnailRenderer"),
                videoId
            ),
            year = parsedMeta.year,
            trackCount = parsedMeta.trackCount,
            views = parsedMeta.views,
            isExplicit = hasExplicitBadge(renderer.optJSONArray("badges"))
        )
    }

    private fun parseYtmTwoRowItem(renderer: JSONObject?, shelfTitle: String = ""): MusicSearchItem? {
        if (renderer == null) return null
        val displayPolicy = renderer.optString("itemRendererDisplayPolicy", "")
            .ifEmpty { renderer.optString("musicItemRendererDisplayPolicy", "") }
        if (displayPolicy == "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT") return null
        val title = getRunsText(renderer.optJSONObject("title")).trim()
        if (title.isEmpty()) return null

        val nav = renderer.optJSONObject("navigationEndpoint")
        val browseId = extractBrowseId(nav)
        val pageType = extractPageType(nav)
        val videoId = extractVideoId(renderer)
        val playlistId = extractPlaylistId(renderer)
        val subtitleRuns = jsonArrayToObjectList(renderer.optJSONObject("subtitle")?.optJSONArray("runs"))
        val parsedMeta = parseMetaRuns(subtitleRuns)
        val shelfLower = shelfTitle.lowercase()

        val type: MusicItemType = when {
            pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId?.startsWith("MPREb_") == true -> MusicItemType.ALBUM
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId?.startsWith("UC") == true -> MusicItemType.ARTIST
            pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || browseId?.startsWith("VL") == true || (playlistId != null && videoId == null) -> MusicItemType.PLAYLIST
            videoId != null -> if (shelfLower.contains("video")) MusicItemType.VIDEO else MusicItemType.SONG
            else -> parsedMeta.typeHint ?: MusicItemType.ALBUM
        }
        if ((type == MusicItemType.SONG || type == MusicItemType.VIDEO) && videoId == null) {
            return null
        }

        return MusicSearchItem(
            type = type,
            videoId = videoId,
            browseId = browseId,
            playlistId = playlistId,
            title = title,
            subtitle = getRunsText(renderer.optJSONObject("subtitle")).trim(),
            artists = parsedMeta.artists,
            album = parsedMeta.album,
            duration = parsedMeta.duration,
            durationSeconds = parseDurationToSeconds(parsedMeta.duration),
            thumbnail = getBestThumbnail(
                renderer.optJSONObject("thumbnailRenderer") ?: renderer.optJSONObject("thumbnail"),
                videoId
            ),
            year = parsedMeta.year,
            trackCount = parsedMeta.trackCount,
            views = parsedMeta.views,
            isExplicit = hasExplicitBadge(renderer.optJSONArray("subtitleBadges"))
        )
    }

    private fun extractYtmContinuationToken(node: JSONObject?): String? {
        if (node == null) return null
        val fromContinuations = node.optJSONArray("continuations")
            ?.optJSONObject(0)
            ?.optJSONObject("nextContinuationData")
            ?.optString("continuation", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (fromContinuations != null) return fromContinuations
        return node.optJSONObject("continuationItemRenderer")
            ?.optJSONObject("continuationEndpoint")
            ?.optJSONObject("continuationCommand")
            ?.optString("token", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun extractYtContinuationToken(node: JSONObject?): String? {
        if (node == null) return null
        return node.optJSONObject("continuationItemRenderer")
            ?.optJSONObject("continuationEndpoint")
            ?.optJSONObject("continuationCommand")
            ?.optString("token", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun parseYtItemSectionEntries(
        items: List<JSONObject>,
        seen: HashSet<String>,
        results: MutableList<MusicSearchItem>
    ): String? {
        var nextToken: String? = null
        for (entry in items) {
            if (nextToken == null) {
                nextToken = extractYtContinuationToken(entry)
            }

            entry.optJSONObject("videoRenderer")?.let { v ->
                val videoId = v.optString("videoId", "")
                if (isValidVideoId(videoId) && seen.add("v:$videoId")) {
                    val title = getRunsText(v.optJSONObject("title")).trim()
                    val owner = v.optJSONObject("ownerText") ?: v.optJSONObject("longBylineText")
                    val channelName = getRunsText(owner).trim()
                    val channelBrowseId = owner?.optJSONArray("runs")?.optJSONObject(0)
                        ?.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId", "")
                        ?.takeIf { it.isNotEmpty() }
                    val duration = getRunsText(v.optJSONObject("lengthText")).trim().ifEmpty { null }
                    val views = getRunsText(
                        v.optJSONObject("shortViewCountText") ?: v.optJSONObject("viewCountText")
                    ).trim().ifEmpty { null }
                    val published = getRunsText(v.optJSONObject("publishedTimeText")).trim().ifEmpty { null }

                    results.add(
                        MusicSearchItem(
                            type = MusicItemType.VIDEO,
                            videoId = videoId,
                            title = title,
                            subtitle = listOfNotNull(
                                channelName.ifEmpty { null },
                                views,
                                published
                            ).joinToString(" · "),
                            artists = if (channelName.isNotEmpty()) {
                                listOf(MusicArtistRef(channelName, channelBrowseId))
                            } else emptyList(),
                            duration = duration,
                            durationSeconds = parseDurationToSeconds(duration),
                            thumbnail = getBestThumbnail(v.optJSONObject("thumbnail"), videoId),
                            views = views
                        )
                    )
                }
            }

            entry.optJSONObject("channelRenderer")?.let { c ->
                val browseId = c.optString("channelId", "")
                if (browseId.isNotEmpty() && seen.add("c:$browseId")) {
                    val title = getRunsText(c.optJSONObject("title")).trim()
                    val subs = getRunsText(
                        c.optJSONObject("videoCountText") ?: c.optJSONObject("subscriberCountText")
                    ).trim().ifEmpty { null }
                    results.add(
                        MusicSearchItem(
                            type = MusicItemType.ARTIST,
                            browseId = browseId,
                            title = title,
                            subtitle = subs ?: "Channel",
                            artists = listOf(MusicArtistRef(title, browseId)),
                            thumbnail = getBestThumbnail(c.optJSONObject("thumbnail")),
                            views = subs
                        )
                    )
                }
            }

            entry.optJSONObject("playlistRenderer")?.let { p ->
                val playlistId = p.optString("playlistId", "")
                if (playlistId.isNotEmpty() && seen.add("p:$playlistId")) {
                    val title = getRunsText(p.optJSONObject("title")).trim()
                    val author = getRunsText(
                        p.optJSONObject("shortBylineText") ?: p.optJSONObject("longBylineText")
                    ).trim()
                    val countStr = p.optString("videoCount", "").takeIf { it.isNotEmpty() }?.let { "$it videos" }
                    val thumbNode: Any? = p.optJSONArray("thumbnails")
                        ?: p.optJSONObject("thumbnail")
                        ?: p.optJSONObject("thumbnailRenderer")
                    results.add(
                        MusicSearchItem(
                            type = MusicItemType.PLAYLIST,
                            playlistId = playlistId,
                            browseId = "VL$playlistId",
                            title = title,
                            subtitle = listOfNotNull(author.ifEmpty { null }, countStr).joinToString(" · "),
                            artists = if (author.isNotEmpty()) listOf(MusicArtistRef(author)) else emptyList(),
                            thumbnail = getBestThumbnail(thumbNode),
                            trackCount = countStr
                        )
                    )
                }
            }
        }
        return nextToken
    }

    // -------------------------------------------------------------------------
    // 1. Search YouTube Music
    // -------------------------------------------------------------------------
    suspend fun searchYouTubeMusic(
        query: String,
        filter: String = "",
        bypassCache: Boolean = false,
        allowWorker: Boolean = true
    ): MusicSearchResponse {
        val cleanQuery = query.trim()
        val cleanFilter = filter.trim().lowercase()
        val cacheKey = "${cleanQuery.lowercase()}|$cleanFilter|$allowWorker"

        if (!bypassCache) {
            ytmSearchCache.get(cacheKey)?.let { return it.copy(query = cleanQuery) }
        }

        var partialWorkerItems: List<MusicSearchItem> = emptyList()
        if (allowWorker && (cleanFilter.isEmpty() || cleanFilter == "songs" || cleanFilter == "videos")) {
            val filterQuery = if (cleanFilter.isNotEmpty()) "&filter=${encodeUrl(cleanFilter)}" else ""
            val workerJson = fetchWorkerJson("/api/search?q=${encodeUrl(cleanQuery)}$filterQuery")
            val workerItems = parseWorkerTrackItems(
                workerJson?.optJSONArray("results"),
                if (cleanFilter == "videos") MusicItemType.VIDEO else MusicItemType.SONG
            )
            if (workerItems.size >= 15) {
                val workerResponse = MusicSearchResponse(
                    query = cleanQuery,
                    filter = cleanFilter.ifEmpty { "all" },
                    source = MusicSearchSource.YTMUSIC,
                    results = workerItems,
                    continuationToken = null,
                    hasMore = true
                )
                ytmSearchCache.put(cacheKey, workerResponse)
                return workerResponse
            }
            partialWorkerItems = workerItems
        }

        val payload = JSONObject().apply {
            put("query", cleanQuery)
            YTM_FILTER_PARAMS[cleanFilter]?.let { put("params", it) }
        }

        val data = try {
            postYtmInnertube("search", payload)
        } catch (e: Exception) {
            if (partialWorkerItems.isNotEmpty()) {
                val workerFallback = MusicSearchResponse(
                    query = cleanQuery,
                    filter = cleanFilter.ifEmpty { "all" },
                    source = MusicSearchSource.YTMUSIC,
                    results = partialWorkerItems,
                    continuationToken = null,
                    hasMore = true
                )
                ytmSearchCache.put(cacheKey, workerFallback)
                return workerFallback
            }
            throw e
        }
        val results = mutableListOf<MusicSearchItem>()
        val seen = HashSet<String>()
        var continuationToken: String? = null

        fun pushUnique(item: MusicSearchItem?) {
            if (item == null) return
            val key = "${item.type}:${item.videoId ?: item.browseId ?: item.playlistId ?: item.title}"
            if (seen.add(key)) {
                results.add(item)
            }
        }
        partialWorkerItems.forEach(::pushUnique)

        val tabs = jsonArrayToObjectList(
            data.optJSONObject("contents")
                ?.optJSONObject("tabbedSearchResultsRenderer")
                ?.optJSONArray("tabs")
        )

        for (tab in tabs) {
            val sectionList = tab.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
            if (continuationToken == null) {
                continuationToken = extractYtmContinuationToken(sectionList)
            }
            val sections = jsonArrayToObjectList(sectionList?.optJSONArray("contents"))
            for (section in sections) {
                if (continuationToken == null) {
                    continuationToken = extractYtmContinuationToken(section)
                }
                val cardShelf = section.optJSONObject("musicCardShelfRenderer")
                if (cardShelf != null) {
                    val cardTitle = getRunsText(cardShelf.optJSONObject("title")).trim()
                    val nav = cardShelf.optJSONObject("title")
                        ?.optJSONArray("runs")?.optJSONObject(0)
                        ?.optJSONObject("navigationEndpoint")
                    val onTap = cardShelf.optJSONObject("onTap")
                    val btnWatch = cardShelf.optJSONArray("buttons")?.optJSONObject(0)
                        ?.optJSONObject("buttonRenderer")
                        ?.optJSONObject("command")
                        ?.optJSONObject("watchEndpoint")
                    val vid = nav?.optJSONObject("watchEndpoint")?.optString("videoId", "")?.takeIf(::isValidVideoId)
                        ?: onTap?.optJSONObject("watchEndpoint")?.optString("videoId", "")?.takeIf(::isValidVideoId)
                        ?: btnWatch?.optString("videoId", "")?.takeIf(::isValidVideoId)
                    val bid = extractBrowseId(nav) ?: extractBrowseId(onTap)
                    val pageType = extractPageType(nav).ifEmpty { extractPageType(onTap) }
                    val subRuns = jsonArrayToObjectList(cardShelf.optJSONObject("subtitle")?.optJSONArray("runs"))
                    val meta = parseMetaRuns(subRuns)

                    if (cardTitle.isNotEmpty() && (vid != null || bid != null)) {
                        val type = when {
                            pageType == "MUSIC_PAGE_TYPE_ALBUM" || bid?.startsWith("MPREb_") == true -> MusicItemType.ALBUM
                            pageType == "MUSIC_PAGE_TYPE_ARTIST" || (bid?.startsWith("UC") == true && vid == null) -> MusicItemType.ARTIST
                            pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || bid?.startsWith("VL") == true -> MusicItemType.PLAYLIST
                            else -> meta.typeHint ?: MusicItemType.SONG
                        }
                        pushUnique(
                            MusicSearchItem(
                                type = type,
                                videoId = vid,
                                browseId = bid,
                                playlistId = bid?.takeIf { it.startsWith("VL") }?.removePrefix("VL"),
                                title = cardTitle,
                                subtitle = getRunsText(cardShelf.optJSONObject("subtitle")).trim(),
                                artists = meta.artists,
                                album = meta.album,
                                duration = meta.duration,
                                durationSeconds = parseDurationToSeconds(meta.duration),
                                thumbnail = getBestThumbnail(
                                    cardShelf.optJSONObject("thumbnail") ?: cardShelf.optJSONObject("thumbnailRenderer"),
                                    vid
                                ),
                                year = meta.year
                            )
                        )
                    }

                    for (item in jsonArrayToObjectList(cardShelf.optJSONArray("contents"))) {
                        item.optJSONObject("musicResponsiveListItemRenderer")?.let {
                            pushUnique(parseYtmResponsiveListItem(it, "Top result"))
                        }
                    }
                }

                val shelf = section.optJSONObject("musicShelfRenderer")
                if (shelf != null) {
                    if (continuationToken == null) {
                        continuationToken = extractYtmContinuationToken(shelf)
                    }
                    val shelfTitle = getRunsText(shelf.optJSONObject("title"))
                    for (entry in jsonArrayToObjectList(shelf.optJSONArray("contents"))) {
                        if (continuationToken == null) {
                            continuationToken = extractYtmContinuationToken(entry)
                        }
                        entry.optJSONObject("musicResponsiveListItemRenderer")?.let {
                            pushUnique(parseYtmResponsiveListItem(it, shelfTitle))
                        }
                    }
                }
            }
        }

        val response = MusicSearchResponse(
            query = cleanQuery,
            filter = cleanFilter.ifEmpty { "all" },
            source = MusicSearchSource.YTMUSIC,
            results = results,
            continuationToken = continuationToken,
            hasMore = continuationToken != null || results.isNotEmpty()
        )
        ytmSearchCache.put(cacheKey, response)
        return response
    }

    suspend fun searchYouTubeMusicMore(
        query: String,
        filter: String = "",
        continuationToken: String? = null
    ): MusicSearchResponse {
        val cleanQuery = query.trim()
        val cleanFilter = filter.trim().lowercase()
        val token = continuationToken?.trim()?.takeIf { it.isNotEmpty() }
            ?: return searchYouTubeMusic(
                query = cleanQuery,
                filter = if (cleanFilter.isEmpty()) "songs" else cleanFilter,
                bypassCache = true,
                allowWorker = false
            )

        val encoded = encodeUrl(token)
        val data = postYtmInnertube(
            endpoint = "search?ctoken=$encoded&continuation=$encoded&type=next",
            body = JSONObject().put("continuation", token)
        )
        val results = mutableListOf<MusicSearchItem>()
        val seen = HashSet<String>()
        var nextToken: String? = null

        fun pushUnique(item: MusicSearchItem?) {
            if (item == null) return
            val key = "${item.type}:${item.videoId ?: item.browseId ?: item.playlistId ?: item.title}"
            if (seen.add(key)) {
                results.add(item)
            }
        }

        val contContents = data.optJSONObject("continuationContents")
        val shelfCont = contContents?.optJSONObject("musicShelfContinuation")
        if (shelfCont != null) {
            nextToken = extractYtmContinuationToken(shelfCont)
            val shelfTitle = getRunsText(shelfCont.optJSONObject("title"))
            for (entry in jsonArrayToObjectList(shelfCont.optJSONArray("contents"))) {
                if (nextToken == null) nextToken = extractYtmContinuationToken(entry)
                entry.optJSONObject("musicResponsiveListItemRenderer")?.let {
                    pushUnique(parseYtmResponsiveListItem(it, shelfTitle))
                }
            }
        }

        val sectionListCont = contContents?.optJSONObject("sectionListContinuation")
        if (sectionListCont != null) {
            if (nextToken == null) nextToken = extractYtmContinuationToken(sectionListCont)
            for (section in jsonArrayToObjectList(sectionListCont.optJSONArray("contents"))) {
                if (nextToken == null) nextToken = extractYtmContinuationToken(section)
                val shelf = section.optJSONObject("musicShelfRenderer") ?: continue
                if (nextToken == null) nextToken = extractYtmContinuationToken(shelf)
                val shelfTitle = getRunsText(shelf.optJSONObject("title"))
                for (entry in jsonArrayToObjectList(shelf.optJSONArray("contents"))) {
                    if (nextToken == null) nextToken = extractYtmContinuationToken(entry)
                    entry.optJSONObject("musicResponsiveListItemRenderer")?.let {
                        pushUnique(parseYtmResponsiveListItem(it, shelfTitle))
                    }
                }
            }
        }

        for (cmd in jsonArrayToObjectList(data.optJSONArray("onResponseReceivedCommands"))) {
            val contItems = jsonArrayToObjectList(
                cmd.optJSONObject("appendContinuationItemsAction")?.optJSONArray("continuationItems")
            )
            for (entry in contItems) {
                if (nextToken == null) nextToken = extractYtmContinuationToken(entry)
                entry.optJSONObject("musicResponsiveListItemRenderer")?.let {
                    pushUnique(parseYtmResponsiveListItem(it, cleanFilter))
                }
            }
        }

        return MusicSearchResponse(
            query = cleanQuery,
            filter = cleanFilter.ifEmpty { "all" },
            source = MusicSearchSource.YTMUSIC,
            results = results,
            continuationToken = nextToken,
            hasMore = nextToken != null
        )
    }

    // -------------------------------------------------------------------------
    // 2. Search YouTube
    // -------------------------------------------------------------------------
    suspend fun searchYouTube(
        query: String,
        filter: String = "",
        bypassCache: Boolean = false,
        allowWorker: Boolean = true
    ): MusicSearchResponse {
        val cleanQuery = query.trim()
        val cleanFilter = filter.trim().lowercase()
        val cacheKey = "${cleanQuery.lowercase()}|$cleanFilter|$allowWorker"

        if (!bypassCache) {
            ytSearchCache.get(cacheKey)?.let { return it.copy(query = cleanQuery) }
        }

        var partialWorkerItems: List<MusicSearchItem> = emptyList()
        if (allowWorker && (cleanFilter.isEmpty() || cleanFilter == "videos")) {
            val workerJson = fetchWorkerJson("/api/yt_search?q=${encodeUrl(cleanQuery)}")
            val workerItems = parseWorkerTrackItems(
                workerJson?.optJSONArray("results"),
                MusicItemType.VIDEO
            )
            if (workerItems.size >= 15) {
                val workerResponse = MusicSearchResponse(
                    query = cleanQuery,
                    filter = cleanFilter.ifEmpty { "all" },
                    source = MusicSearchSource.YOUTUBE,
                    results = workerItems,
                    continuationToken = null,
                    hasMore = true
                )
                ytSearchCache.put(cacheKey, workerResponse)
                return workerResponse
            }
            partialWorkerItems = workerItems
        }

        val payload = JSONObject().apply {
            put("query", cleanQuery)
            YT_FILTER_PARAMS[cleanFilter]?.let { put("params", it) }
        }

        val data = try {
            postYtInnertube("search", payload)
        } catch (e: Exception) {
            if (partialWorkerItems.isNotEmpty()) {
                val workerFallback = MusicSearchResponse(
                    query = cleanQuery,
                    filter = cleanFilter.ifEmpty { "all" },
                    source = MusicSearchSource.YOUTUBE,
                    results = partialWorkerItems,
                    continuationToken = null,
                    hasMore = true
                )
                ytSearchCache.put(cacheKey, workerFallback)
                return workerFallback
            }
            throw e
        }
        val results = mutableListOf<MusicSearchItem>()
        val seen = HashSet<String>()
        var continuationToken: String? = null
        partialWorkerItems.forEach { item ->
            val key = "${item.type}:${item.videoId ?: item.browseId ?: item.playlistId ?: item.title}"
            if (seen.add(key)) {
                results.add(item)
            }
        }

        val sections = jsonArrayToObjectList(
            data.optJSONObject("contents")
                ?.optJSONObject("twoColumnSearchResultsRenderer")
                ?.optJSONObject("primaryContents")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
        )

        for (section in sections) {
            if (continuationToken == null) {
                continuationToken = extractYtContinuationToken(section)
            }
            val items = jsonArrayToObjectList(
                section.optJSONObject("itemSectionRenderer")?.optJSONArray("contents")
            )
            val itemToken = parseYtItemSectionEntries(items, seen, results)
            if (continuationToken == null) {
                continuationToken = itemToken
            }
        }

        val response = MusicSearchResponse(
            query = cleanQuery,
            filter = cleanFilter.ifEmpty { "all" },
            source = MusicSearchSource.YOUTUBE,
            results = results,
            continuationToken = continuationToken,
            hasMore = continuationToken != null || results.isNotEmpty()
        )
        ytSearchCache.put(cacheKey, response)
        return response
    }

    suspend fun searchYouTubeMore(
        query: String,
        filter: String = "",
        continuationToken: String? = null
    ): MusicSearchResponse {
        val cleanQuery = query.trim()
        val cleanFilter = filter.trim().lowercase()
        val token = continuationToken?.trim()?.takeIf { it.isNotEmpty() }
            ?: return searchYouTube(
                query = cleanQuery,
                filter = if (cleanFilter.isEmpty()) "videos" else cleanFilter,
                bypassCache = true,
                allowWorker = false
            )

        val data = postYtInnertube("search", JSONObject().put("continuation", token))
        val results = mutableListOf<MusicSearchItem>()
        val seen = HashSet<String>()
        var nextToken: String? = null

        for (cmd in jsonArrayToObjectList(data.optJSONArray("onResponseReceivedCommands"))) {
            val contItems = jsonArrayToObjectList(
                cmd.optJSONObject("appendContinuationItemsAction")?.optJSONArray("continuationItems")
            )
            val directToken = parseYtItemSectionEntries(contItems, seen, results)
            if (nextToken == null) nextToken = directToken
            for (section in contItems) {
                if (nextToken == null) nextToken = extractYtContinuationToken(section)
                val nestedItems = jsonArrayToObjectList(
                    section.optJSONObject("itemSectionRenderer")?.optJSONArray("contents")
                )
                if (nestedItems.isNotEmpty()) {
                    val nestedToken = parseYtItemSectionEntries(nestedItems, seen, results)
                    if (nextToken == null) nextToken = nestedToken
                }
            }
        }

        val sectionListCont = data.optJSONObject("continuationContents")?.optJSONObject("sectionListContinuation")
        if (sectionListCont != null) {
            if (nextToken == null) nextToken = extractYtmContinuationToken(sectionListCont)
            for (section in jsonArrayToObjectList(sectionListCont.optJSONArray("contents"))) {
                if (nextToken == null) nextToken = extractYtContinuationToken(section)
                val nestedItems = jsonArrayToObjectList(
                    section.optJSONObject("itemSectionRenderer")?.optJSONArray("contents")
                )
                val nestedToken = parseYtItemSectionEntries(nestedItems, seen, results)
                if (nextToken == null) nextToken = nestedToken
            }
        }

        return MusicSearchResponse(
            query = cleanQuery,
            filter = cleanFilter.ifEmpty { "all" },
            source = MusicSearchSource.YOUTUBE,
            results = results,
            continuationToken = nextToken,
            hasMore = nextToken != null
        )
    }

    // -------------------------------------------------------------------------
    // 3. Search Suggestions / Autocomplete
    // -------------------------------------------------------------------------
    suspend fun getSearchSuggestions(query: String): List<String> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val cacheKey = cleanQuery.lowercase()
        suggestionCache.get(cacheKey)?.let { return it }

        try {
            val data = postYtmInnertube(
                "music/get_search_suggestions",
                JSONObject().put("input", cleanQuery)
            )
            val suggestions = mutableListOf<String>()
            val seen = HashSet<String>()
            for (section in jsonArrayToObjectList(data.optJSONArray("contents"))) {
                val items = jsonArrayToObjectList(
                    section.optJSONObject("searchSuggestionsSectionRenderer")?.optJSONArray("contents")
                )
                for (item in items) {
                    val sRenderer = item.optJSONObject("searchSuggestionRenderer")
                    val text = sRenderer?.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("searchEndpoint")
                        ?.optString("query", "")
                        ?.ifEmpty { getRunsText(sRenderer.optJSONObject("suggestion")) }
                        ?: getRunsText(item.optJSONObject("historySuggestionRenderer")?.optJSONObject("suggestion"))
                    val clean = text.trim()
                    if (clean.isNotEmpty() && seen.add(clean.lowercase())) {
                        suggestions.add(clean)
                    }
                }
            }
            if (suggestions.isNotEmpty()) {
                val trimmed = suggestions.take(10)
                suggestionCache.put(cacheKey, trimmed)
                return trimmed
            }
        } catch (_: Exception) {
            // Fallback to Google YouTube Suggest API
        }

        try {
            val url = "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&ds=yt&q=${encodeUrl(cleanQuery)}"
            val raw = executeGetText(url)
            val match = Regex("\\((\\[[\\s\\S]*])\\)").find(raw)
            if (match != null) {
                val parsed = JSONArray(match.groupValues[1])
                val list = parsed.optJSONArray(1)
                val out = mutableListOf<String>()
                if (list != null) {
                    for (i in 0 until list.length()) {
                        val text = list.optJSONArray(i)?.optString(0, "")?.trim().orEmpty()
                        if (text.isNotEmpty()) out.add(text)
                    }
                }
                val trimmed = out.take(10)
                if (trimmed.isNotEmpty()) {
                    suggestionCache.put(cacheKey, trimmed)
                }
                return trimmed
            }
        } catch (_: Exception) {
            // ignore
        }

        return emptyList()
    }

    // -------------------------------------------------------------------------
    // 4. Song Details + Related Queue
    // -------------------------------------------------------------------------
    suspend fun getSongDetails(videoId: String): MusicSongDetails {
        if (!isValidVideoId(videoId)) {
            throw AppException.UnavailableContentException("Invalid track identifier.")
        }
        var title = ""
        var artists = listOf<MusicArtistRef>()
        var album: MusicAlbumRef? = null
        var duration: String? = null
        var thumbnail = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        var lyricsBrowseId: String? = null
        val related = mutableListOf<MusicSearchItem>()

        try {
            val data = postYtmInnertube(
                "next",
                JSONObject().apply {
                    put("videoId", videoId)
                    put("playlistId", "RDAMVM$videoId")
                    put("isAudioOnly", true)
                }
            )
            val tabs = jsonArrayToObjectList(
                data.optJSONObject("contents")
                    ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                    ?.optJSONObject("tabbedRenderer")
                    ?.optJSONObject("watchNextTabbedResultsRenderer")
                    ?.optJSONArray("tabs")
            )
            for (tab in tabs) {
                val renderer = tab.optJSONObject("tabRenderer") ?: continue
                val tabTitle = renderer.optString("title", "").lowercase()
                if (tabTitle == "lyrics") {
                    val lid = renderer.optJSONObject("endpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId", "")
                        ?.trim()
                    if (!lid.isNullOrEmpty()) lyricsBrowseId = lid
                }
                val panelContents = jsonArrayToObjectList(
                    renderer.optJSONObject("content")
                        ?.optJSONObject("musicQueueRenderer")
                        ?.optJSONObject("content")
                        ?.optJSONObject("playlistPanelRenderer")
                        ?.optJSONArray("contents")
                )
                for (item in panelContents) {
                    val v = item.optJSONObject("playlistPanelVideoRenderer") ?: continue
                    val isUnplayablePanelItem = v.has("unplayableText") || !v.optBoolean("isPlayable", true)
                    val vid = v.optString("videoId", "")
                    val vTitle = getRunsText(v.optJSONObject("title")).trim()
                    val bylineRuns = jsonArrayToObjectList(
                        v.optJSONObject("longBylineText")?.optJSONArray("runs")
                            ?: v.optJSONObject("shortBylineText")?.optJSONArray("runs")
                    )
                    val meta = parseMetaRuns(bylineRuns)
                    val vDuration = getRunsText(v.optJSONObject("lengthText")).trim().ifEmpty { meta.duration }
                    val vThumb = getBestThumbnail(v.optJSONObject("thumbnail"), vid)

                    if (vid == videoId || (title.isEmpty() && v.optBoolean("selected", false))) {
                        if (vTitle.isNotEmpty()) title = vTitle
                        if (meta.artists.isNotEmpty()) artists = meta.artists
                        if (meta.album != null) album = meta.album
                        if (vDuration != null) duration = vDuration
                        if (vThumb.isNotEmpty()) thumbnail = vThumb
                    } else if (!isUnplayablePanelItem && isValidVideoId(vid) && vTitle.isNotEmpty()) {
                        related.add(
                            MusicSearchItem(
                                type = MusicItemType.SONG,
                                videoId = vid,
                                title = vTitle,
                                subtitle = meta.artists.joinToString(", ") { it.name },
                                artists = meta.artists,
                                album = meta.album,
                                duration = vDuration,
                                durationSeconds = parseDurationToSeconds(vDuration),
                                thumbnail = vThumb
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Fall back to oEmbed
        }

        if (title.isEmpty()) {
            try {
                val oembedUrl = "https://www.youtube.com/oembed?url=${encodeUrl("https://www.youtube.com/watch?v=$videoId")}&format=json"
                val oembed = executeGetJson(oembedUrl)
                title = oembed.optString("title", "")
                val authorName = oembed.optString("author_name", "")
                if (authorName.isNotEmpty() && artists.isEmpty()) {
                    artists = listOf(MusicArtistRef(authorName.replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")))
                }
                val oThumb = oembed.optString("thumbnail_url", "")
                if (oThumb.isNotEmpty()) thumbnail = oThumb
            } catch (_: Exception) {
                title = "Unknown Track"
            }
        }

        return MusicSongDetails(
            videoId = videoId,
            title = title.ifEmpty { "Unknown Track" },
            subtitle = listOfNotNull(
                artists.joinToString(", ") { it.name }.ifEmpty { null },
                album?.name
            ).joinToString(" · "),
            artists = artists,
            album = album,
            duration = duration,
            durationSeconds = parseDurationToSeconds(duration),
            thumbnail = thumbnail,
            lyricsBrowseId = lyricsBrowseId,
            related = related.take(20)
        )
    }

    // -------------------------------------------------------------------------
    // 5. Album Details
    // -------------------------------------------------------------------------
    suspend fun getAlbumDetails(browseId: String, bypassCache: Boolean = false): MusicAlbumDetails {
        if (!isValidBrowseId(browseId)) {
            throw AppException.UnavailableContentException("Invalid album identifier.")
        }
        if (!bypassCache) {
            diskCacheStore?.loadAlbum(browseId)?.let { return it }
        }
        val data = fetchWorkerJson("/api/albums/${encodeUrl(browseId)}")
            ?: postYtmInnertube("browse", JSONObject().put("browseId", browseId))

        val header = data.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
            ?: data.optJSONObject("contents")
                ?.optJSONObject("twoColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")?.optJSONObject(0)
                ?.optJSONObject("musicResponsiveHeaderRenderer")
            ?: data.optJSONObject("header")?.optJSONObject("musicResponsiveHeaderRenderer")

        val title = getRunsText(header?.optJSONObject("title")).trim().ifEmpty { "Album" }
        val subtitleRuns = jsonArrayToObjectList(header?.optJSONObject("subtitle")?.optJSONArray("runs")) +
            jsonArrayToObjectList(header?.optJSONObject("straplineTextOne")?.optJSONArray("runs"))
        val secondSubRuns = jsonArrayToObjectList(header?.optJSONObject("secondSubtitle")?.optJSONArray("runs"))
        val meta = parseMetaRuns(subtitleRuns + secondSubRuns)
        val thumbnail = getBestThumbnail(header?.optJSONObject("thumbnail"))
        val description = getRunsText(
            header?.optJSONObject("description")
                ?.optJSONObject("musicDescriptionShelfRenderer")
                ?.optJSONObject("description")
                ?: header?.optJSONObject("description")
        ).trim().ifEmpty { null }

        val tracks = mutableListOf<MusicAlbumTrack>()
        val shelfSections = jsonArrayToObjectList(
            data.optJSONObject("contents")
                ?.optJSONObject("twoColumnBrowseResultsRenderer")
                ?.optJSONObject("secondaryContents")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
                ?: data.optJSONObject("contents")
                    ?.optJSONObject("singleColumnBrowseResultsRenderer")
                    ?.optJSONArray("tabs")?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")
        )

        var audioPlaylistId: String? = null
        for (section in shelfSections) {
            val shelf = section.optJSONObject("musicShelfRenderer") ?: continue
            for (entry in jsonArrayToObjectList(shelf.optJSONArray("contents"))) {
                val r = entry.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                val item = parseYtmResponsiveListItem(r, "Songs") ?: continue
                val vid = item.videoId ?: continue
                if (audioPlaylistId == null && item.playlistId != null) {
                    audioPlaylistId = item.playlistId
                }
                tracks.add(
                    MusicAlbumTrack(
                        videoId = vid,
                        title = item.title,
                        artists = if (item.artists.isNotEmpty()) item.artists else meta.artists,
                        duration = item.duration,
                        durationSeconds = item.durationSeconds,
                        trackNumber = tracks.size + 1,
                        thumbnail = item.thumbnail.ifEmpty { thumbnail },
                        isExplicit = item.isExplicit
                    )
                )
            }
        }

        val details = MusicAlbumDetails(
            browseId = browseId,
            audioPlaylistId = audioPlaylistId,
            title = title,
            subtitle = getRunsText(header?.optJSONObject("subtitle")).trim(),
            artists = meta.artists,
            year = meta.year,
            trackCount = meta.trackCount ?: if (tracks.isNotEmpty()) "${tracks.size} songs" else null,
            duration = meta.duration,
            description = description,
            thumbnail = thumbnail,
            tracks = tracks
        )
        diskCacheStore?.saveAlbum(details)
        return details
    }

    // -------------------------------------------------------------------------
    // 6. Artist Profile + Discography
    // -------------------------------------------------------------------------
    suspend fun getArtistDetails(browseId: String, bypassCache: Boolean = false): MusicArtistDetails {
        if (!isValidBrowseId(browseId)) {
            throw AppException.UnavailableContentException("Invalid artist identifier.")
        }
        if (!bypassCache) {
            diskCacheStore?.loadArtist(browseId)?.let { return it }
        }
        val data = fetchWorkerJson("/api/artists/${encodeUrl(browseId)}")
            ?: postYtmInnertube("browse", JSONObject().put("browseId", browseId))

        val header = data.optJSONObject("header")?.optJSONObject("musicImmersiveHeaderRenderer")
            ?: data.optJSONObject("header")?.optJSONObject("musicVisualHeaderRenderer")
            ?: data.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")

        val name = getRunsText(header?.optJSONObject("title")).trim().ifEmpty { "Artist" }
        val description = getRunsText(header?.optJSONObject("description")).trim().ifEmpty { null }
        val subBtn = header?.optJSONObject("subscriptionButton")?.optJSONObject("subscribeButtonRenderer")
        val subscribers = getRunsText(
            subBtn?.optJSONObject("longSubscriberCountText") ?: subBtn?.optJSONObject("subscriberCountText")
        ).trim().ifEmpty { null }
        val thumbnail = getBestThumbnail(
            header?.optJSONObject("thumbnail") ?: header?.optJSONObject("foregroundThumbnail")
        )

        val topSongs = mutableListOf<MusicSearchItem>()
        val albums = mutableListOf<MusicSearchItem>()
        val singles = mutableListOf<MusicSearchItem>()
        val videos = mutableListOf<MusicSearchItem>()
        val playlists = mutableListOf<MusicSearchItem>()
        val relatedArtists = mutableListOf<MusicSearchItem>()

        val sections = jsonArrayToObjectList(
            data.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")
        )

        for (section in sections) {
            section.optJSONObject("musicShelfRenderer")?.let { shelf ->
                val shelfTitle = getRunsText(shelf.optJSONObject("title")).trim()
                val shelfLower = shelfTitle.lowercase()
                for (entry in jsonArrayToObjectList(shelf.optJSONArray("contents"))) {
                    val parsed = parseYtmResponsiveListItem(
                        entry.optJSONObject("musicResponsiveListItemRenderer"),
                        shelfTitle
                    ) ?: continue
                    if (shelfLower.contains("video")) videos.add(parsed) else topSongs.add(parsed)
                }
            }

            section.optJSONObject("musicCarouselShelfRenderer")?.let { carousel ->
                val carouselTitle = getRunsText(
                    carousel.optJSONObject("header")
                        ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                        ?.optJSONObject("title")
                ).trim()
                val lower = carouselTitle.lowercase()
                for (entry in jsonArrayToObjectList(carousel.optJSONArray("contents"))) {
                    val parsed = entry.optJSONObject("musicTwoRowItemRenderer")
                        ?.let { parseYtmTwoRowItem(it, carouselTitle) }
                        ?: entry.optJSONObject("musicResponsiveListItemRenderer")
                            ?.let { parseYtmResponsiveListItem(it, carouselTitle) }
                        ?: continue

                    when {
                        lower.contains("album") -> albums.add(parsed.copy(type = MusicItemType.ALBUM))
                        lower.contains("single") || lower.contains("ep") -> singles.add(parsed.copy(type = MusicItemType.ALBUM))
                        lower.contains("video") -> videos.add(parsed.copy(type = MusicItemType.VIDEO))
                        lower.contains("playlist") || lower.contains("featured") -> playlists.add(parsed.copy(type = MusicItemType.PLAYLIST))
                        lower.contains("fan") || lower.contains("similar") || lower.contains("artist") -> relatedArtists.add(parsed.copy(type = MusicItemType.ARTIST))
                        parsed.type == MusicItemType.ALBUM -> albums.add(parsed)
                    }
                }
            }
        }

        val details = MusicArtistDetails(
            browseId = browseId,
            name = name,
            description = description,
            subscribers = subscribers,
            thumbnail = thumbnail,
            topSongs = topSongs.take(15),
            albums = albums.take(20),
            singles = singles.take(20),
            videos = videos.take(15),
            playlists = playlists.take(15),
            relatedArtists = relatedArtists.take(15)
        )
        diskCacheStore?.saveArtist(details)
        return details
    }

    // -------------------------------------------------------------------------
    // 7. Playlist Details
    // -------------------------------------------------------------------------
    private fun parseDeclaredTrackCount(rawCount: String?): Int? {
        if (rawCount.isNullOrBlank()) return null
        val digits = rawCount.replace(",", "").let { Regex("(\\d+)").find(it)?.groupValues?.getOrNull(1) }
        return digits?.toIntOrNull()
    }

    private fun isLikelyTruncatedCachedPlaylist(details: MusicPlaylistDetails): Boolean {
        val declared = parseDeclaredTrackCount(details.trackCount) ?: return false
        return details.tracks.size <= 100 && declared > details.tracks.size
    }

    private fun extractPlaylistContinuationItems(data: JSONObject): Pair<List<JSONObject>, String?> {
        val entries = mutableListOf<JSONObject>()
        var nextToken: String? = null

        val contContents = data.optJSONObject("continuationContents")
        val playlistCont = contContents?.optJSONObject("musicPlaylistShelfContinuation")
            ?: contContents?.optJSONObject("musicShelfContinuation")
        if (playlistCont != null) {
            nextToken = extractYtmContinuationToken(playlistCont)
            for (entry in jsonArrayToObjectList(playlistCont.optJSONArray("contents"))) {
                val tok = extractYtmContinuationToken(entry)
                if (tok != null) {
                    nextToken = tok
                } else {
                    entries.add(entry)
                }
            }
        }

        val actionArrays = listOfNotNull(
            data.optJSONArray("onResponseReceivedActions"),
            data.optJSONArray("onResponseReceivedCommands")
        )
        for (arr in actionArrays) {
            for (cmd in jsonArrayToObjectList(arr)) {
                val contItems = jsonArrayToObjectList(
                    cmd.optJSONObject("appendContinuationItemsAction")?.optJSONArray("continuationItems")
                )
                for (entry in contItems) {
                    val tok = extractYtmContinuationToken(entry)
                    if (tok != null) {
                        nextToken = tok
                    } else {
                        entries.add(entry)
                    }
                }
            }
        }

        return entries to nextToken
    }

    suspend fun getPlaylistDetails(playlistId: String, bypassCache: Boolean = false): MusicPlaylistDetails {
        val cleanId = playlistId.removePrefix("VL").trim()
        if (!isValidPlaylistId(cleanId)) {
            throw AppException.UnavailableContentException("Invalid playlist identifier.")
        }
        if (!bypassCache) {
            diskCacheStore?.loadPlaylist(cleanId)?.let { cached ->
                if (!isLikelyTruncatedCachedPlaylist(cached)) {
                    return cached
                }
            }
        }
        val browseId = "VL$cleanId"
        val data = fetchWorkerJson("/api/browse/${encodeUrl(browseId)}")
            ?: postYtmInnertube("browse", JSONObject().put("browseId", browseId))

        val header = data.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
            ?: data.optJSONObject("header")
                ?.optJSONObject("musicEditablePlaylistDetailHeaderRenderer")
                ?.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
            ?: data.optJSONObject("contents")
                ?.optJSONObject("twoColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")?.optJSONObject(0)
                ?.optJSONObject("musicResponsiveHeaderRenderer")

        val title = getRunsText(header?.optJSONObject("title")).trim().ifEmpty { "Playlist" }
        val subtitleText = getRunsText(header?.optJSONObject("subtitle")).trim()
        val secondSubText = getRunsText(header?.optJSONObject("secondSubtitle")).trim()
        val author = getRunsText(header?.optJSONObject("straplineTextOne")).trim()
            .ifEmpty { subtitleText.split("•").getOrNull(1)?.trim().orEmpty() }
            .ifEmpty { null }
        val description = getRunsText(
            header?.optJSONObject("description")
                ?.optJSONObject("musicDescriptionShelfRenderer")
                ?.optJSONObject("description")
                ?: header?.optJSONObject("description")
        ).trim().ifEmpty { null }
        val thumbnail = getBestThumbnail(header?.optJSONObject("thumbnail"))

        val tracks = mutableListOf<MusicAlbumTrack>()
        val seenVideoIds = HashSet<String>()
        var continuationToken: String? = null

        fun appendPlaylistEntry(entry: JSONObject) {
            val item = parseYtmResponsiveListItem(
                entry.optJSONObject("musicResponsiveListItemRenderer"),
                "Playlist"
            ) ?: return
            val vid = item.videoId ?: return
            if (!seenVideoIds.add(vid)) return
            tracks.add(
                MusicAlbumTrack(
                    videoId = vid,
                    title = item.title,
                    artists = item.artists,
                    duration = item.duration,
                    durationSeconds = item.durationSeconds,
                    trackNumber = tracks.size + 1,
                    thumbnail = item.thumbnail.ifEmpty { thumbnail },
                    isExplicit = item.isExplicit
                )
            )
        }

        val secondarySectionList = data.optJSONObject("contents")
            ?.optJSONObject("twoColumnBrowseResultsRenderer")
            ?.optJSONObject("secondaryContents")
            ?.optJSONObject("sectionListRenderer")
            ?: data.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")

        continuationToken = extractYtmContinuationToken(secondarySectionList)
        val sections = jsonArrayToObjectList(secondarySectionList?.optJSONArray("contents"))

        for (section in sections) {
            if (continuationToken == null) {
                continuationToken = extractYtmContinuationToken(section)
            }
            val shelf = section.optJSONObject("musicPlaylistShelfRenderer")
                ?: section.optJSONObject("musicShelfRenderer")
                ?: continue
            if (continuationToken == null) {
                continuationToken = extractYtmContinuationToken(shelf)
            }
            for (entry in jsonArrayToObjectList(shelf.optJSONArray("contents"))) {
                val entryToken = extractYtmContinuationToken(entry)
                if (entryToken != null) {
                    continuationToken = entryToken
                    continue
                }
                appendPlaylistEntry(entry)
            }
        }

        val seenContinuationTokens = HashSet<String>()
        var pageCount = 0
        while (!continuationToken.isNullOrBlank() && pageCount < 50) {
            val token = continuationToken
            if (!seenContinuationTokens.add(token)) break
            pageCount++
            val encoded = encodeUrl(token)
            val pageJson = runCatching {
                postYtmInnertube(
                    endpoint = "browse?ctoken=$encoded&continuation=$encoded&type=next",
                    body = JSONObject().put("continuation", token)
                )
            }.getOrNull() ?: break
            val (contEntries, nextToken) = extractPlaylistContinuationItems(pageJson)
            if (contEntries.isEmpty()) break
            for (entry in contEntries) {
                appendPlaylistEntry(entry)
            }
            continuationToken = nextToken
        }

        val secondParts = secondSubText.split("•").map { it.trim() }
        val details = MusicPlaylistDetails(
            playlistId = cleanId,
            browseId = browseId,
            title = title,
            author = author,
            description = description,
            trackCount = secondParts.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: "${tracks.size} tracks",
            duration = secondParts.getOrNull(1)?.takeIf { it.isNotEmpty() },
            thumbnail = thumbnail,
            tracks = tracks
        )
        diskCacheStore?.savePlaylist(details)
        return details
    }

    // -------------------------------------------------------------------------
    // 8. Song -> Artist -> Albums Chain
    // -------------------------------------------------------------------------
    suspend fun getSongArtistAlbumChain(videoId: String): MusicChainResponse = coroutineScope {
        val song = getSongDetails(videoId)
        var primaryArtistBrowseId = song.artists.firstOrNull { !it.browseId.isNullOrEmpty() }?.browseId
        if (primaryArtistBrowseId == null && song.artists.isNotEmpty()) {
            try {
                val artistSearch = searchYouTubeMusic(song.artists[0].name, "artists")
                primaryArtistBrowseId = artistSearch.results.firstOrNull { !it.browseId.isNullOrEmpty() }?.browseId
            } catch (_: Exception) {
                // ignore
            }
        }

        val artistDeferred = async {
            primaryArtistBrowseId?.let { runCatching { getArtistDetails(it) }.getOrNull() }
        }
        val albumDeferred = async {
            song.album?.browseId?.let { runCatching { getAlbumDetails(it) }.getOrNull() }
        }

        val artist = artistDeferred.await()
        val currentAlbum = albumDeferred.await()

        MusicChainResponse(
            videoId = videoId,
            song = song,
            artist = artist,
            albums = artist?.albums.orEmpty(),
            singles = artist?.singles.orEmpty(),
            topSongs = artist?.topSongs.orEmpty(),
            currentAlbum = currentAlbum
        )
    }

    // -------------------------------------------------------------------------
    // 9. Full-Track Audio Stream Resolution Pipeline
    //    Tier 1: Direct YouTube Innertube Audio (ANDROID_VR, ANDROID, IOS, MWEB)
    //    Tier 2: Multi-Pass Full-Track JioSaavn Catalog Match (320k -> 64k)
    //    Tier 3: Alternate Playable YouTube Music Official Audio Track Lookup
    //    Tier 4: Audius Full-Track Match Fallback
    // -------------------------------------------------------------------------
    private suspend fun getYouTubeVisitorData(): String {
        val now = System.currentTimeMillis()
        cachedVisitorData?.let { (value, expiresAt) ->
            if (expiresAt > now) return value
        }
        val resolved = withTimeoutOrNull(2_500L) {
            val fromVisitorApi = runCatching {
                val client = JSONObject().apply {
                    put("clientName", "ANDROID_VR")
                    put("clientVersion", "1.61.48")
                    put("hl", "en")
                    put("gl", "US")
                }
                val guide = postYtInnertube(
                    endpoint = "visitor_id",
                    body = JSONObject(),
                    clientOverride = client,
                    sendBrowserHeaders = false
                )
                guide.optJSONObject("responseContext")?.optString("visitorData", "").orEmpty()
            }.getOrDefault("")

            fromVisitorApi.ifEmpty {
                runCatching {
                    val raw = executeGetText(
                        "https://www.youtube.com/sw.js_data",
                        mapOf("User-Agent" to USER_AGENT)
                    )
                    Regex("\"(Cg[a-zA-Z0-9_%-]{15,})\"").find(raw)?.groupValues?.getOrNull(1).orEmpty()
                }.getOrDefault("")
            }
        }.orEmpty()

        if (resolved.isNotEmpty()) {
            cachedVisitorData = resolved to (now + 15 * 60_000L)
        }
        return resolved
    }

    private data class DirectYtResult(
        val title: String? = null,
        val author: String? = null,
        val durationSeconds: Int? = null,
        val streams: List<MusicAudioStreamOption> = emptyList(),
        val verifiedUrls: Set<String> = emptySet(),
        val lastError: Throwable? = null
    )

    private data class InnertubeClientConfig(
        val clientObj: JSONObject,
        val headers: Map<String, String>,
        val sendBrowserHeaders: Boolean,
        val baseUrl: String = YT_BASE,
        val thirdPartyEmbedUrl: String? = null
    )

    private fun extractStreamsFromPlayerJson(data: JSONObject): List<MusicAudioStreamOption> {
        val streamingData = data.optJSONObject("streamingData") ?: return emptyList()
        val adaptive = jsonArrayToObjectList(streamingData.optJSONArray("adaptiveFormats"))
        // Strictly select audio-only adaptive streams (adaptive video/* tracks contain no audio).
        // Prefer standard/high-quality audio/mp4 (AAC) first for universal hardware decoding & fast seeking.
        val audioFormats = adaptive
            .filter { f ->
                val url = f.optString("url", "")
                val mime = f.optString("mimeType", "").lowercase()
                url.isNotEmpty() && mime.startsWith("audio/") && isSafeMediaUrl(url)
            }
            .sortedWith(
                compareByDescending<JSONObject> { it.optInt("bitrate", 0) >= 96_000 }
                    .thenByDescending { it.optString("mimeType", "").startsWith("audio/mp4", ignoreCase = true) }
                    .thenByDescending { it.optInt("bitrate", 0) }
            )

        val audioOptions = audioFormats.take(8).map { f ->
            val bps = f.optInt("bitrate", 128000).takeIf { it > 0 } ?: 128000
            val mime = f.optString("mimeType", "audio/mp4").substringBefore(";").ifEmpty { "audio/mp4" }
            MusicAudioStreamOption(
                url = f.optString("url"),
                mimeType = mime,
                bitrate = bps,
                audioQuality = when {
                    bps >= 250_000 -> "High (256k)"
                    bps >= 150_000 -> "Standard (160k)"
                    bps >= 90_000 -> "Economy (96k)"
                    else -> "Saver (64k)"
                },
                source = StreamSourceType.YOUTUBE,
                isFullTrack = true,
                itag = f.optInt("itag", -1).takeIf { it > 0 },
                contentLength = f.optString("contentLength", "").toLongOrNull()
                    ?: f.optString("url").toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull()
            )
        }

        val manifestFallbacks = mutableListOf<MusicAudioStreamOption>()
        val hlsUrl = streamingData.optString("hlsManifestUrl", "").trim()
        if (hlsUrl.isNotEmpty() && isSafeMediaUrl(hlsUrl)) {
            manifestFallbacks.add(
                MusicAudioStreamOption(
                    url = hlsUrl,
                    mimeType = "application/x-mpegURL",
                    bitrate = 128_000,
                    audioQuality = "Adaptive (HLS)",
                    source = StreamSourceType.YOUTUBE,
                    isFullTrack = true
                )
            )
        }
        val dashUrl = streamingData.optString("dashManifestUrl", "").trim()
        if (dashUrl.isNotEmpty() && isSafeMediaUrl(dashUrl)) {
            manifestFallbacks.add(
                MusicAudioStreamOption(
                    url = dashUrl,
                    mimeType = "application/dash+xml",
                    bitrate = 128_000,
                    audioQuality = "Adaptive (DASH)",
                    source = StreamSourceType.YOUTUBE,
                    isFullTrack = true
                )
            )
        }

        if (audioOptions.isNotEmpty()) {
            return (audioOptions + manifestFallbacks).distinctBy { it.url }
        }

        // Fallback to adaptive manifests and/or progressive muxed formats (e.g. itag 18 MP4)
        // when adaptive audio URLs are absent.
        val muxedOptions = jsonArrayToObjectList(streamingData.optJSONArray("formats"))
            .filter { f ->
                val url = f.optString("url", "")
                val mime = f.optString("mimeType", "")
                url.isNotEmpty() && (mime.startsWith("audio/") || mime.startsWith("video/mp4")) && isSafeMediaUrl(url)
            }
            .sortedByDescending { it.optInt("bitrate", 0) }
            .take(3)
            .map { f ->
                val bps = f.optInt("bitrate", 128000).takeIf { it > 0 } ?: 128000
                val mime = f.optString("mimeType", "video/mp4").substringBefore(";").ifEmpty { "video/mp4" }
                MusicAudioStreamOption(
                    url = f.optString("url"),
                    mimeType = mime,
                    bitrate = bps,
                    audioQuality = "Standard (AAC)",
                    source = StreamSourceType.YOUTUBE,
                    isFullTrack = true,
                    itag = f.optInt("itag", -1).takeIf { it > 0 },
                    contentLength = f.optString("contentLength", "").toLongOrNull()
                        ?: f.optString("url").toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull()
                )
            }

        return (manifestFallbacks + muxedOptions).distinctBy { it.url }
    }

    private suspend fun resolveDirectYouTubeStreams(
        videoId: String,
        preferAlternateOrder: Boolean = false
    ): DirectYtResult = coroutineScope {
        val now = System.currentTimeMillis()
        val initialVisitorData = cachedVisitorData
            ?.takeIf { it.second > now }
            ?.first
            .orEmpty()
        // Refresh visitorData in background only when cold so primary Innertube calls start at t=0ms
        val visitorRefreshDeferred = if (initialVisitorData.isEmpty()) {
            async { getYouTubeVisitorData() }
        } else {
            null
        }

        fun buildClientBatches(visitorData: String): Pair<List<InnertubeClientConfig>, List<InnertubeClientConfig>> {
            val vrClient = InnertubeClientConfig(
                clientObj = JSONObject().apply {
                    put("clientName", "ANDROID_VR")
                    put("clientVersion", "1.61.48")
                    put("deviceMake", "Oculus")
                    put("deviceModel", "Quest 3")
                    put("osName", "Android")
                    put("osVersion", "12L")
                    put("hl", "en")
                    put("gl", "US")
                    if (visitorData.isNotEmpty()) put("visitorData", visitorData)
                },
                headers = buildMap {
                    put(
                        "User-Agent",
                        "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                    )
                    put("X-YouTube-Client-Name", "28")
                    put("X-YouTube-Client-Version", "1.61.48")
                    if (visitorData.isNotEmpty()) put("X-Goog-Visitor-Id", visitorData)
                },
                sendBrowserHeaders = false
            )

            val androidClient = InnertubeClientConfig(
                clientObj = JSONObject().apply {
                    put("clientName", "ANDROID")
                    put("clientVersion", "20.10.38")
                    put("androidSdkVersion", 30)
                    put("osName", "Android")
                    put("osVersion", "11")
                    put("hl", "en")
                    put("gl", "US")
                    if (visitorData.isNotEmpty()) put("visitorData", visitorData)
                },
                headers = buildMap {
                    put("User-Agent", "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip")
                    put("X-YouTube-Client-Name", "3")
                    put("X-YouTube-Client-Version", "20.10.38")
                    if (visitorData.isNotEmpty()) put("X-Goog-Visitor-Id", visitorData)
                },
                sendBrowserHeaders = false
            )

            val iosClient = InnertubeClientConfig(
                clientObj = JSONObject().apply {
                    put("clientName", "IOS")
                    put("clientVersion", "20.10.4")
                    put("deviceMake", "Apple")
                    put("deviceModel", "iPhone16,2")
                    put("osName", "iPhone")
                    put("osVersion", "18.3.2.22D82")
                    put("hl", "en")
                    put("gl", "US")
                    if (visitorData.isNotEmpty()) put("visitorData", visitorData)
                },
                headers = buildMap {
                    put(
                        "User-Agent",
                        "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
                    )
                    put("X-YouTube-Client-Name", "5")
                    put("X-YouTube-Client-Version", "20.10.4")
                    if (visitorData.isNotEmpty()) put("X-Goog-Visitor-Id", visitorData)
                },
                sendBrowserHeaders = false
            )

            val cleanVrFallback = InnertubeClientConfig(
                clientObj = JSONObject().apply {
                    put("clientName", "ANDROID_VR")
                    put("clientVersion", "1.60.19")
                    put("deviceMake", "Oculus")
                    put("deviceModel", "Quest 3")
                    put("osName", "Android")
                    put("osVersion", "12L")
                    put("hl", "en")
                    put("gl", "US")
                },
                headers = mapOf(
                    "User-Agent" to "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                    "X-YouTube-Client-Name" to "28",
                    "X-YouTube-Client-Version" to "1.60.19"
                ),
                sendBrowserHeaders = false
            )

            val mwebClient = InnertubeClientConfig(
                clientObj = JSONObject().apply {
                    put("clientName", "MWEB")
                    put("clientVersion", "2.20250312.01.00")
                    put("hl", "en")
                    put("gl", "US")
                    if (visitorData.isNotEmpty()) put("visitorData", visitorData)
                },
                headers = buildMap {
                    put(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    )
                    put("X-YouTube-Client-Name", "2")
                    put("X-YouTube-Client-Version", "2.20250312.01.00")
                    if (visitorData.isNotEmpty()) put("X-Goog-Visitor-Id", visitorData)
                },
                sendBrowserHeaders = true
            )

            val androidMusicClient = InnertubeClientConfig(
                clientObj = JSONObject().apply {
                    put("clientName", "ANDROID_MUSIC")
                    put("clientVersion", "7.29.52")
                    put("androidSdkVersion", 30)
                    put("osName", "Android")
                    put("osVersion", "11")
                    put("hl", "en")
                    put("gl", "US")
                    if (visitorData.isNotEmpty()) put("visitorData", visitorData)
                },
                headers = buildMap {
                    put("User-Agent", "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 11) gzip")
                    put("X-YouTube-Client-Name", "21")
                    put("X-YouTube-Client-Version", "7.29.52")
                    if (visitorData.isNotEmpty()) put("X-Goog-Visitor-Id", visitorData)
                },
                sendBrowserHeaders = false,
                baseUrl = YTM_BASE
            )

            val tvEmbeddedClient = InnertubeClientConfig(
                clientObj = JSONObject().apply {
                    put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER")
                    put("clientVersion", "2.0")
                    put("hl", "en")
                    put("gl", "US")
                    if (visitorData.isNotEmpty()) put("visitorData", visitorData)
                },
                headers = buildMap {
                    put("User-Agent", "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version")
                    put("X-YouTube-Client-Name", "85")
                    put("X-YouTube-Client-Version", "2.0")
                    if (visitorData.isNotEmpty()) put("X-Goog-Visitor-Id", visitorData)
                },
                sendBrowserHeaders = true,
                thirdPartyEmbedUrl = "https://www.youtube.com/"
            )

            val primary = if (preferAlternateOrder) {
                listOf(androidClient, iosClient, vrClient)
            } else {
                listOf(vrClient, androidClient, iosClient)
            }
            val secondary = listOf(tvEmbeddedClient, androidMusicClient, cleanVrFallback, mwebClient)
            return primary to secondary
        }

        suspend fun queryClient(cfg: InnertubeClientConfig): DirectYtResult {
            return try {
                val data = postYtInnertube(
                    endpoint = "player",
                    body = JSONObject().apply {
                        put("videoId", videoId)
                        put("contentCheckOk", true)
                        put("racyCheckOk", true)
                    },
                    clientOverride = cfg.clientObj,
                    extraHeaders = cfg.headers,
                    sendBrowserHeaders = cfg.sendBrowserHeaders,
                    baseUrl = cfg.baseUrl,
                    thirdPartyEmbedUrl = cfg.thirdPartyEmbedUrl
                )
                val playability = data.optJSONObject("playabilityStatus")
                val status = playability?.optString("status").orEmpty()
                if (status != "OK" && status != "CONTENT_CHECK_REQUIRED") {
                    val reason = playability?.optString("reason").orEmpty()
                    return DirectYtResult(
                        lastError = when (status) {
                            "UNPLAYABLE", "ERROR" ->
                                AppException.UnavailableContentException(reason.ifBlank { "Track is unavailable ($status)." })
                            "LOGIN_REQUIRED" ->
                                AppException.HttpStatusException(
                                    statusCode = 403,
                                    endpoint = "youtubei/v1/player",
                                    message = reason.ifBlank { "Client verification required (LOGIN_REQUIRED)." }
                                )
                            else -> null
                        }
                    )
                }
                val streams = extractStreamsFromPlayerJson(data)
                if (streams.isEmpty()) return DirectYtResult()
                val details = data.optJSONObject("videoDetails")
                DirectYtResult(
                    title = details?.optString("title", "")?.ifEmpty { null },
                    author = details?.optString("author", "")?.ifEmpty { null },
                    durationSeconds = details?.optString("lengthSeconds", "")?.toIntOrNull(),
                    streams = streams
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DirectYtResult(lastError = e)
            }
        }

        val lastErrorRef = AtomicReference<Throwable?>(null)
        val fallbackMetaRef = AtomicReference<DirectYtResult?>(null)
        val transientFallbackRef = AtomicReference<DirectYtResult?>(null)

        suspend fun evaluateBatchFirstWins(configs: List<InnertubeClientConfig>): DirectYtResult? = coroutineScope {
            if (configs.isEmpty()) return@coroutineScope null
            val resultChannel = Channel<DirectYtResult?>(configs.size)
            val jobs = configs.map { cfg ->
                launch {
                    val res = queryClient(cfg)
                    if (res.lastError != null) {
                        lastErrorRef.compareAndSet(null, res.lastError)
                    }
                    if (res.title != null) {
                        fallbackMetaRef.compareAndSet(null, res)
                    }
                    if (res.streams.isNotEmpty()) {
                        // Verify top candidate URLs in parallel, discard HTTP 403/410/404 links,
                        // and if top candidates fail, probe distinct fallback codecs/manifests (HLS/DASH/WebM).
                        val head = res.streams.take(2)
                        val tail = res.streams.drop(2)
                        val probed = head
                            .map { opt ->
                                async {
                                    opt to probeStreamStatus(
                                        rawUrl = opt.url,
                                        sendRange = !isAdaptiveManifestOption(opt)
                                    )
                                }
                            }
                            .awaitAll()
                        val verified = probed
                            .filter { it.second == StreamProbeResult.REACHABLE }
                            .map { it.first }
                        if (verified.isNotEmpty()) {
                            val combined = (verified + tail).distinctBy { it.url }
                            resultChannel.trySend(
                                res.copy(
                                    streams = combined,
                                    verifiedUrls = verified.mapTo(HashSet()) { it.url }
                                )
                            )
                            return@launch
                        }
                        val headMimes = head.mapTo(HashSet()) { it.mimeType.substringBefore(';').lowercase() }
                        val diverseTailProbes = if (tail.isNotEmpty()) {
                            buildList {
                                tail.filter(::isAdaptiveManifestOption).forEach(::add)
                                val distinctCodec = tail.firstOrNull { opt ->
                                    !isAdaptiveManifestOption(opt) &&
                                        opt.mimeType.substringBefore(';').lowercase() !in headMimes
                                }
                                if (distinctCodec != null) add(distinctCodec)
                            }.distinctBy { it.url }.take(3)
                        } else {
                            emptyList()
                        }
                        val extraProbed = if (diverseTailProbes.isNotEmpty()) {
                            diverseTailProbes
                                .map { opt ->
                                    async {
                                        opt to probeStreamStatus(
                                            rawUrl = opt.url,
                                            sendRange = !isAdaptiveManifestOption(opt)
                                        )
                                    }
                                }
                                .awaitAll()
                        } else {
                            emptyList()
                        }
                        val extraVerified = extraProbed
                            .filter { it.second == StreamProbeResult.REACHABLE }
                            .map { it.first }
                        val extraBlockedUrls = extraProbed
                            .filter { it.second == StreamProbeResult.BLOCKED || it.second == StreamProbeResult.NOT_FOUND }
                            .mapTo(HashSet()) { it.first.url }
                        val remainingTail = tail.filterNot { it.url in extraBlockedUrls }
                        if (extraVerified.isNotEmpty()) {
                            val nonBlockedHead = probed
                                .filter { it.second != StreamProbeResult.BLOCKED && it.second != StreamProbeResult.NOT_FOUND }
                                .map { it.first }
                            val combined = (extraVerified + nonBlockedHead + remainingTail).distinctBy { it.url }
                            resultChannel.trySend(
                                res.copy(
                                    streams = combined,
                                    verifiedUrls = extraVerified.mapTo(HashSet()) { it.url }
                                )
                            )
                            return@launch
                        }
                        val nonBlocked = (probed + extraProbed)
                            .filter { it.second != StreamProbeResult.BLOCKED && it.second != StreamProbeResult.NOT_FOUND }
                            .map { it.first }
                        if (nonBlocked.isNotEmpty()) {
                            val combinedFallback = (nonBlocked + remainingTail).distinctBy { it.url }
                            transientFallbackRef.compareAndSet(null, res.copy(streams = combinedFallback))
                        } else {
                            val allProbeResults = (probed + extraProbed).map { it.second }
                            if (allProbeResults.isNotEmpty()) {
                                val probeStatus = if (allProbeResults.any { it == StreamProbeResult.BLOCKED }) 403 else 404
                                lastErrorRef.compareAndSet(
                                    null,
                                    AppException.HttpStatusException(
                                        statusCode = probeStatus,
                                        endpoint = "googlevideo.com",
                                        message = "Stream candidates returned HTTP $probeStatus."
                                    )
                                )
                            }
                        }
                    }
                    resultChannel.trySend(null)
                }
            }

            try {
                var remaining = configs.size
                while (remaining > 0) {
                    val winner = resultChannel.receive()
                    if (winner != null) {
                        jobs.forEach { it.cancel() }
                        return@coroutineScope winner
                    }
                    remaining--
                }
                null
            } finally {
                jobs.forEach { it.cancel() }
                resultChannel.close()
            }
        }

        val resolvedResult = try {
            val (primaryClients, _) = buildClientBatches(initialVisitorData)
            val primaryWin = withTimeoutOrNull(9_000L) {
                evaluateBatchFirstWins(primaryClients)
            }
            if (primaryWin != null) {
                primaryWin
            } else {
                val refreshedVisitor = if (initialVisitorData.isEmpty() && visitorRefreshDeferred != null) {
                    withTimeoutOrNull(800L) { visitorRefreshDeferred.await() }.orEmpty()
                } else {
                    initialVisitorData
                }
                val (_, secondaryClients) = buildClientBatches(refreshedVisitor)
                withTimeoutOrNull(8_500L) {
                    evaluateBatchFirstWins(secondaryClients)
                } ?: transientFallbackRef.get()
            }
        } finally {
            visitorRefreshDeferred?.cancel()
        }
        if (resolvedResult != null) return@coroutineScope resolvedResult

        val fallbackMeta = fallbackMetaRef.get()
        return@coroutineScope DirectYtResult(
            title = fallbackMeta?.title,
            author = fallbackMeta?.author,
            durationSeconds = fallbackMeta?.durationSeconds,
            lastError = lastErrorRef.get()
        )
    }

    private fun normalizeForMatch(s: String): String = s
        .lowercase()
        .replace(Regex("\\([^)]*\\)|\\[[^\\]]*]"), " ")
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun decodeHtmlEntities(s: String): String = s
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    private fun isGenericOrLabelArtist(raw: String): Boolean {
        val norm = normalizeForMatch(raw)
        if (norm.isEmpty()) return true
        val genericTokens = setOf(
            "unknown artist",
            "unknown",
            "various artists",
            "t series",
            "zee music",
            "zee music company",
            "sony music",
            "sony music india",
            "sony music south",
            "saregama",
            "saregama music",
            "yrf",
            "tips",
            "tips official",
            "speed records",
            "aditya music",
            "lahari music",
            "eros now",
            "ultra music",
            "spinnin records",
            "ncs",
            "nocopyrightsounds",
            "song",
            "video",
            "music"
        )
        return norm in genericTokens || DURATION_REGEX.matches(raw.trim()) || VIEWS_REGEX.containsMatchIn(raw)
    }

    private fun cleanRawArtistHint(rawArtist: String): String {
        val segments = rawArtist
            .split(Regex("\\s*[•·|]\\s*"))
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.equals("song", ignoreCase = true) &&
                    !it.equals("video", ignoreCase = true) &&
                    !DURATION_REGEX.matches(it) &&
                    !VIEWS_REGEX.containsMatchIn(it) &&
                    !YEAR_REGEX.matches(it)
            }
        val primary = segments.firstOrNull { !isGenericOrLabelArtist(it) } ?: segments.firstOrNull().orEmpty()
        val cleaned = primary
            .replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\bVEVO\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\bOfficial\\b", RegexOption.IGNORE_CASE), "")
            .trim()
        return if (isGenericOrLabelArtist(cleaned)) "" else cleaned
    }

    private fun extractCleanTitleAndArtist(
        rawTitle: String,
        rawArtist: String
    ): Triple<String, String, List<String>> {
        val strippedTitle = rawTitle
            .replace(
                Regex(
                    "\\([^)]*(?:official|video|audio|lyrics?|hd|4k|visualizer|remaster|full\\s*song|music\\s*video|lyric\\s*video|status|slowed|reverb|from\\s*[\"'][^)]*|feat\\.?[^)]*|ft\\.?[^)]*|with\\s+[^)]*|prod\\.?[^)]*)\\)",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            .replace(Regex("\\[[^\\]]*]"), "")
            .replace(Regex("\\s*\\|\\s*.*$"), "")
            .replace(Regex("\\s+(?:feat\\.?|ft\\.?)\\s+.*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        var cleanTitle = strippedTitle.ifEmpty { rawTitle.trim() }
        var cleanArtist = cleanRawArtistHint(rawArtist)
        var dashLeftCandidate = ""

        val dashSplit = cleanTitle.split(Regex("\\s+[-–—]\\s+"))
        if (dashSplit.size >= 2) {
            val left = dashSplit[0].trim()
            val right = dashSplit.drop(1).joinToString(" ").trim()
            if (right.length >= 2) {
                dashLeftCandidate = left
                if (cleanArtist.isEmpty()) {
                    cleanArtist = cleanRawArtistHint(left).ifEmpty { left }
                }
                cleanTitle = right
            }
        }

        val primaryArtist = cleanArtist
            .split(Regex(",|&|\\bfeat\\.?\\b|\\bft\\.?\\b", RegexOption.IGNORE_CASE))
            .firstOrNull()
            ?.trim()
            .orEmpty()

        val queries = mutableListOf<String>()
        fun addQuery(q: String) {
            val trimmed = q.trim()
            if (trimmed.length >= 2 && trimmed !in queries) queries.add(trimmed)
        }
        if (primaryArtist.isNotEmpty()) {
            addQuery("$cleanTitle $primaryArtist")
        }
        if (cleanArtist.isNotEmpty() && cleanArtist != primaryArtist) {
            addQuery("$cleanTitle $cleanArtist")
        }
        addQuery(cleanTitle)
        if (dashLeftCandidate.length >= 2 && !dashLeftCandidate.equals(cleanArtist, ignoreCase = true)) {
            if (primaryArtist.isNotEmpty()) {
                addQuery("$dashLeftCandidate $primaryArtist")
            }
            addQuery(dashLeftCandidate)
        }
        if (strippedTitle.isNotEmpty() && strippedTitle != cleanTitle) {
            addQuery(strippedTitle)
        }
        return Triple(cleanTitle, cleanArtist, queries)
    }

    private suspend fun resolveSaavnFullStreams(
        title: String,
        artist: String,
        targetDurationSec: Int?,
        requireArtistMatchWhenProvided: Boolean = false
    ): List<MusicAudioStreamOption> = coroutineScope {
        val (cleanTitle, cleanArtist, queries) = extractCleanTitleAndArtist(title, artist)
        if (queries.isEmpty()) return@coroutineScope emptyList()

        val normTitle = normalizeForMatch(cleanTitle)
        val rawDashParts = title
            .replace(Regex("\\[[^\\]]*]"), "")
            .replace(Regex("\\s*\\|\\s*.*$"), "")
            .split(Regex("\\s+[-–—]\\s+"))
        val altNormTitle = if (rawDashParts.size >= 2) {
            normalizeForMatch(rawDashParts[0]).takeIf { it.length >= 2 && it != normTitle }.orEmpty()
        } else {
            ""
        }
        val normArtist = normalizeForMatch(cleanArtist)
        if (normTitle.isEmpty() && altNormTitle.isEmpty()) return@coroutineScope emptyList()

        try {
            var bestArtistMatchedItem: JSONObject? = null
            var bestArtistMatchedScore = -1
            var bestTitleOnlyItem: JSONObject? = null
            var bestTitleOnlyScore = -1

            val suspiciousVariants = listOf("nightcore", "karaoke", "instrumental", "8d audio", "sped up", "slowed", "ringtone")
            val lowerReqTitle = title.lowercase()

            for (q in queries.take(4)) {
                val searchUrl =
                    "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=10&p=1&q=${encodeUrl(q)}"
                val json = runCatching { executeGetJson(searchUrl, bypassHttpCache = true) }.getOrNull() ?: continue
                val results = jsonArrayToObjectList(json.optJSONArray("results"))

                for (item in results) {
                    val moreInfo = item.optJSONObject("more_info") ?: continue
                    val encUrl = moreInfo.optString("encrypted_media_url", "")
                    if (encUrl.isEmpty()) continue

                    val itemDur = moreInfo.optString("duration", "0").toIntOrNull() ?: 0
                    if (targetDurationSec != null && targetDurationSec > 60 && itemDur in 1..44) continue
                    val maxDurDiff = if (targetDurationSec != null && targetDurationSec >= 900) {
                        max(180, (targetDurationSec * 0.12).toInt())
                    } else {
                        95
                    }
                    if (targetDurationSec != null && itemDur > 0 && abs(targetDurationSec - itemDur) > maxDurDiff) continue

                    val rawItemTitle = decodeHtmlEntities(item.optString("title", ""))
                    val itemTitle = normalizeForMatch(rawItemTitle)
                    if (itemTitle.isEmpty()) continue

                    val artistMap = moreInfo.optJSONObject("artistMap")
                    val primaryNames = jsonArrayToObjectList(
                        artistMap?.optJSONArray("primary_artists") ?: artistMap?.optJSONArray("artists")
                    ).joinToString(" ") { it.optString("name", "") }
                    val itemArtists = normalizeForMatch(
                        decodeHtmlEntities(primaryNames.ifEmpty { item.optString("subtitle", "") })
                    )

                    val lowerRawItem = rawItemTitle.lowercase()
                    if (suspiciousVariants.any { v -> lowerRawItem.contains(v) && !lowerReqTitle.contains(v) }) {
                        continue
                    }

                    val artistWords = if (normArtist.isNotEmpty()) {
                        normArtist.split(" ").filter { it.length > 1 }
                    } else {
                        emptyList()
                    }
                    val artistHits = if (artistWords.isNotEmpty() && itemArtists.isNotEmpty()) {
                        artistWords.count { itemArtists.contains(it) }
                    } else {
                        0
                    }

                    fun scoreTitleCandidate(candidate: String): Int {
                        if (candidate.isEmpty()) return 0
                        return when {
                            itemTitle == candidate -> 65
                            (itemTitle.contains(candidate) || candidate.contains(itemTitle)) &&
                                min(itemTitle.length, candidate.length) >= 3 -> 44
                            else -> {
                                val titleWords = candidate.split(" ").filter { it.length > 1 }
                                val hits = titleWords.count { itemTitle.contains(it) }
                                if (titleWords.isNotEmpty() && hits == titleWords.size) 38 else min(24, hits * 8)
                            }
                        }
                    }

                    val primaryTitleScore = scoreTitleCandidate(normTitle)
                    val altTitleScore = if (altNormTitle.isNotEmpty() &&
                        altNormTitle != normArtist
                    ) {
                        scoreTitleCandidate(altNormTitle)
                    } else {
                        0
                    }
                    val titleScore = max(primaryTitleScore, altTitleScore)

                    var score = titleScore
                    if (artistHits > 0) score += min(35, artistHits * 16)
                    if (targetDurationSec != null && itemDur > 0) {
                        val diff = abs(targetDurationSec - itemDur)
                        score += when {
                            diff <= 5 -> 24
                            diff <= 15 -> 14
                            diff <= 45 -> 6
                            else -> 0
                        }
                    }

                    val matchesArtistOrNone = artistWords.isEmpty() || artistHits > 0
                    if (matchesArtistOrNone) {
                        if (score > bestArtistMatchedScore) {
                            bestArtistMatchedScore = score
                            bestArtistMatchedItem = item
                        }
                    } else if (titleScore >= 44) {
                        // Allow exact/near-exact title fallback if channel/artist naming differed on YouTube
                        if (score > bestTitleOnlyScore) {
                            bestTitleOnlyScore = score
                            bestTitleOnlyItem = item
                        }
                    }
                }
                if (bestArtistMatchedScore >= 75) break
            }

            val matched = when {
                bestArtistMatchedItem != null && bestArtistMatchedScore >= 45 -> bestArtistMatchedItem
                !requireArtistMatchWhenProvided && bestTitleOnlyItem != null && bestTitleOnlyScore >= 52 -> bestTitleOnlyItem
                else -> return@coroutineScope emptyList()
            }

            val encryptedUrl = matched.optJSONObject("more_info")?.optString("encrypted_media_url", "").orEmpty()
            if (encryptedUrl.isEmpty()) return@coroutineScope emptyList()

            resolveSaavnOptionsFromEncryptedUrl(encryptedUrl)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun resolveSaavnOptionsFromEncryptedUrl(
        encryptedUrl: String
    ): List<MusicAudioStreamOption> = coroutineScope {
        if (encryptedUrl.isBlank()) return@coroutineScope emptyList()

        data class SaavnCandidate(
            val option: MusicAudioStreamOption,
            val isPrimaryAuth: Boolean,
            val host: String
        )

        val bitrates = listOf(320, 160, 96)
        val resolvedCandidates = bitrates.map { kbps ->
            async {
                try {
                    val authUrl =
                        "https://www.jiosaavn.com/api.php?__call=song.generateAuthToken&url=${encodeUrl(encryptedUrl)}&bitrate=$kbps&api_version=4&_format=json&ctx=web6dot0&_marker=0"
                    val tokenJson = executeGetJson(authUrl, bypassHttpCache = true)
                    val rawAuthUrl = tokenJson.optString("auth_url", "")
                    if (rawAuthUrl.isEmpty()) return@async emptyList()
                    val parsedUri = URI(rawAuthUrl)
                    val directAacUrl = "https://aac.saavncdn.com${parsedUri.rawPath}"
                    val qualityLabel = when {
                        kbps >= 320 -> "High (320k)"
                        kbps >= 250 -> "High (256k)"
                        kbps >= 150 -> "Standard (160k)"
                        kbps >= 90 -> "Economy (96k)"
                        else -> "Saver (64k)"
                    }
                    buildList {
                        if (isSafeMediaUrl(rawAuthUrl)) {
                            add(
                                SaavnCandidate(
                                    option = MusicAudioStreamOption(
                                        url = rawAuthUrl,
                                        mimeType = "audio/mp4",
                                        bitrate = kbps * 1000,
                                        audioQuality = qualityLabel,
                                        source = StreamSourceType.SAAVN,
                                        isFullTrack = true
                                    ),
                                    isPrimaryAuth = true,
                                    host = parsedUri.host?.lowercase().orEmpty()
                                )
                            )
                        }
                        if (directAacUrl != rawAuthUrl && isSafeMediaUrl(directAacUrl)) {
                            add(
                                SaavnCandidate(
                                    option = MusicAudioStreamOption(
                                        url = directAacUrl,
                                        mimeType = "audio/mp4",
                                        bitrate = kbps * 1000,
                                        audioQuality = qualityLabel,
                                        source = StreamSourceType.SAAVN,
                                        isFullTrack = true
                                    ),
                                    isPrimaryAuth = false,
                                    host = "aac.saavncdn.com"
                                )
                            )
                        }
                    }
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }.awaitAll().flatten().distinctBy { it.option.url }

        if (resolvedCandidates.isEmpty()) return@coroutineScope emptyList()

        val nowMs = System.currentTimeMillis()
        val knownBlockedHosts = blockedSaavnHostUntilMs.entries
            .filter { it.value > nowMs }
            .mapTo(HashSet()) { it.key }
        val activeCandidates = resolvedCandidates
            .filterNot { it.host in knownBlockedHosts }
            .ifEmpty { resolvedCandidates }

        // Probe up to 1 candidate per distinct non-blocked CDN host (e.g. web.saavncdn.com vs aac.saavncdn.com)
        // so HTTP 403/404 CDN hosts are remembered and skipped immediately on subsequent songs.
        val hostRepresentatives = activeCandidates
            .sortedWith(
                compareByDescending<SaavnCandidate> { it.option.bitrate }
                    .thenByDescending { it.isPrimaryAuth }
            )
            .filter { it.host.isNotEmpty() }
            .distinctBy { it.host }
            .take(2)

        val hostProbeResults = hostRepresentatives.map { rep ->
            async {
                rep.host to probeStreamStatus(rep.option.url, sendRange = true)
            }
        }.awaitAll().toMap()

        hostProbeResults.forEach { (host, status) ->
            when (status) {
                StreamProbeResult.BLOCKED, StreamProbeResult.NOT_FOUND ->
                    blockedSaavnHostUntilMs[host] = nowMs + 10 * 60_000L
                StreamProbeResult.REACHABLE ->
                    blockedSaavnHostUntilMs.remove(host)
                StreamProbeResult.FAILED -> Unit
            }
        }

        val blockedHosts = hostProbeResults
            .filterValues { it == StreamProbeResult.BLOCKED || it == StreamProbeResult.NOT_FOUND }
            .keys
        val verifiedHosts = hostProbeResults
            .filterValues { it == StreamProbeResult.REACHABLE }
            .keys

        activeCandidates
            .filterNot { it.host in blockedHosts }
            .sortedWith(
                compareByDescending<SaavnCandidate> { it.host in verifiedHosts }
                    .thenByDescending { it.option.bitrate }
                    .thenByDescending { it.isPrimaryAuth }
            )
            .map { it.option }
    }

    private suspend fun resolveSaavnStreamsById(
        saavnId: String,
        hintTitle: String,
        hintArtist: String,
        hintDurationSec: Int?
    ): MusicStreamResponse? {
        val cleanId = saavnId.trim()
        if (cleanId.isEmpty()) return null
        val details = runCatching {
            val url =
                "https://www.jiosaavn.com/api.php?__call=song.getDetails&pids=${encodeUrl(cleanId)}&_format=json&_marker=0&api_version=4&ctx=web6dot0"
            val json = executeGetJson(url, bypassHttpCache = true)
            json.optJSONArray("songs")?.optJSONObject(0) ?: json.optJSONObject(cleanId)
        }.getOrNull()

        val moreInfo = details?.optJSONObject("more_info")
        val encryptedUrl = moreInfo?.optString("encrypted_media_url", "").orEmpty()
            .ifBlank { details?.optString("encrypted_media_url", "").orEmpty() }
        val resolvedTitle = decodeHtmlEntities(details?.optString("title", "").orEmpty())
            .trim()
            .ifBlank { hintTitle }
        val artistMap = moreInfo?.optJSONObject("artistMap")
        val resolvedArtist = jsonArrayToObjectList(
            artistMap?.optJSONArray("primary_artists") ?: artistMap?.optJSONArray("artists")
        ).mapNotNull { it.optString("name", "").trim().takeIf(String::isNotEmpty) }
            .distinct()
            .joinToString(", ")
            .let(::decodeHtmlEntities)
            .ifBlank { decodeHtmlEntities(details?.optString("subtitle", "").orEmpty()).trim() }
            .ifBlank { hintArtist }
        val resolvedDuration = moreInfo?.optString("duration", "")?.toIntOrNull()?.takeIf { it > 0 }
            ?: details?.optString("duration", "")?.toIntOrNull()?.takeIf { it > 0 }
            ?: hintDurationSec
        val resolvedThumb = details?.optString("image", "").orEmpty()
            .trim()
            .replace("150x150", "500x500")
            .replace("50x50", "500x500")
            .let(::normalizeImageUrl)

        val streams = if (encryptedUrl.isNotBlank()) {
            resolveSaavnOptionsFromEncryptedUrl(encryptedUrl)
        } else {
            emptyList()
        }.ifEmpty {
            if (resolvedTitle.isNotBlank()) {
                resolveSaavnFullStreams(
                    title = resolvedTitle,
                    artist = resolvedArtist,
                    targetDurationSec = resolvedDuration,
                    requireArtistMatchWhenProvided = false
                )
            } else {
                emptyList()
            }
        }
        if (streams.isEmpty()) return null
        return MusicStreamResponse(
            videoId = "sv_$cleanId",
            title = resolvedTitle.ifBlank { "Track $cleanId" },
            artist = resolvedArtist,
            durationSeconds = resolvedDuration,
            thumbnail = resolvedThumb,
            bestAudioUrl = streams.first().url,
            source = StreamSourceType.SAAVN,
            isFullTrack = true,
            streams = streams
        )
    }

    private suspend fun resolveAlternateYouTubeTrackStreams(
        originalVideoId: String,
        title: String,
        artist: String,
        targetDurationSec: Int?
    ): List<MusicAudioStreamOption> {
        val (cleanTitle, cleanArtist, queries) = extractCleanTitleAndArtist(title, artist)
        val query = queries.firstOrNull()?.takeIf { it.length >= 2 } ?: return emptyList()
        val normTitle = normalizeForMatch(cleanTitle)
        if (normTitle.isEmpty()) return emptyList()

        val isLongOrMixTarget = (targetDurationSec != null && targetDurationSec >= 900) ||
            COMPILATION_REGEX.containsMatchIn(title)

        val searchResults = if (isLongOrMixTarget) {
            runCatching { searchYouTube(cleanTitle, "videos").results }.getOrDefault(emptyList())
                .ifEmpty {
                    runCatching { searchYouTubeMusic("$query audio", "songs").results }.getOrDefault(emptyList())
                }
        } else {
            runCatching {
                searchYouTubeMusic("$query audio", "songs").results
            }.getOrDefault(emptyList())
                .ifEmpty {
                    runCatching { searchYouTube("$query official audio", "videos").results }.getOrDefault(emptyList())
                }
        }

        val maxDurDiff = if (isLongOrMixTarget && targetDurationSec != null) {
            max(120, (targetDurationSec * 0.15).toInt())
        } else {
            60
        }

        val candidates = searchResults
            .asSequence()
            .filter { item ->
                val vid = item.videoId
                vid != null &&
                    vid != originalVideoId &&
                    isValidVideoId(vid) &&
                    (item.type == MusicItemType.SONG || item.type == MusicItemType.VIDEO) &&
                    (isLongOrMixTarget || !COMPILATION_REGEX.containsMatchIn(item.title))
            }
            .mapNotNull { item ->
                val itemTitle = normalizeForMatch(item.title)
                val titleMatches = itemTitle == normTitle ||
                    ((itemTitle.contains(normTitle) || normTitle.contains(itemTitle)) && min(itemTitle.length, normTitle.length) >= 3)
                if (!titleMatches) return@mapNotNull null

                val durDiff = if (targetDurationSec != null && item.durationSeconds != null) {
                    abs(targetDurationSec - item.durationSeconds)
                } else 0
                if (targetDurationSec != null && item.durationSeconds != null && durDiff > maxDurDiff) {
                    return@mapNotNull null
                }

                val artistMatches = cleanArtist.isNotEmpty() &&
                    item.artists.displayNames(item.subtitle).lowercase().contains(cleanArtist.lowercase().substringBefore(","))
                val rank = (if (itemTitle == normTitle) 50 else 30) +
                    (if (artistMatches) 30 else 0) -
                    min(20, durDiff / 3)
                val vid = item.videoId ?: return@mapNotNull null
                rank to vid
            }
            .sortedByDescending { it.first }
            .map { it.second }
            .distinct()
            .take(2)
            .toList()

        return withTimeoutOrNull(6_500L) {
            coroutineScope {
                val results = candidates.map { altId ->
                    async { runCatching { resolveDirectYouTubeStreams(altId) }.getOrNull() }
                }.awaitAll()
                results.firstOrNull { it != null && it.streams.isNotEmpty() }?.streams.orEmpty()
            }
        }.orEmpty()
    }

    private suspend fun resolveAudiusFallbackStreams(
        title: String,
        artist: String,
        targetDurationSec: Int?
    ): List<MusicAudioStreamOption> {
        val (cleanTitle, cleanArtist, queries) = extractCleanTitleAndArtist(title, artist)
        val q = queries.firstOrNull()?.takeIf { it.length >= 2 } ?: return emptyList()
        val normTitle = normalizeForMatch(cleanTitle)
        val normArtist = normalizeForMatch(cleanArtist)
        if (normTitle.isEmpty()) return emptyList()

        return runCatching {
            withTimeoutOrNull(4_500L) {
                val url =
                    "https://discoveryprovider.audius.co/v1/tracks/search?query=${encodeUrl(q)}&app_name=SDMusic"
                val json = executeGetJson(url, mapOf("User-Agent" to LRCLIB_USER_AGENT), bypassHttpCache = true)
                val list = jsonArrayToObjectList(json.optJSONArray("data"))
                val artistWords = normArtist.split(" ").filter { it.length > 1 }

                val candidates = list.mapNotNull { t ->
                    if (!t.optBoolean("is_streamable", false)) return@mapNotNull null
                    val tid = t.optString("id", "").trim()
                    if (tid.isEmpty()) return@mapNotNull null
                    val rawTitleStr = t.optString("title", "")
                    val tTitle = normalizeForMatch(rawTitleStr)
                    val tArtist = normalizeForMatch(t.optJSONObject("user")?.optString("name", "").orEmpty())
                    val rawTitleLower = rawTitleStr.lowercase()
                    val dur = t.optInt("duration", 0)
                    val maxAudiusDiff = if (targetDurationSec != null && targetDurationSec >= 900) {
                        max(120, (targetDurationSec * 0.15).toInt())
                    } else {
                        65
                    }
                    if (targetDurationSec != null && dur > 0 && abs(targetDurationSec - dur) > maxAudiusDiff) return@mapNotNull null

                    val titleExact = tTitle == normTitle
                    val titleContains = !titleExact &&
                        (tTitle.contains(normTitle) || normTitle.contains(tTitle)) &&
                        min(tTitle.length, normTitle.length) >= 4
                    if (!titleExact && !titleContains) return@mapNotNull null

                    val artistMatched = artistWords.isEmpty() || artistWords.any { w ->
                        tArtist.contains(w) || rawTitleLower.contains(w)
                    }
                    if (!artistMatched) return@mapNotNull null

                    val isVariant = Regex("\\b(remix|cover|bootleg|edit|slowed|sped\\s*up)\\b", RegexOption.IGNORE_CASE)
                        .containsMatchIn(rawTitleStr)
                    val score = (if (titleExact) 60 else 35) +
                        (if (artistWords.any { tArtist.contains(it) }) 30 else 15) +
                        (if (!isVariant) 20 else 0)
                    score to tid
                }.sortedByDescending { it.first }

                val reachableUrl = coroutineScope {
                    candidates.take(3).map { (_, trackId) ->
                        async {
                            val streamUrl = "https://discoveryprovider.audius.co/v1/tracks/$trackId/stream?app_name=SDMusic"
                            if (isSafeMediaUrl(streamUrl) && probeStreamReachable(streamUrl)) streamUrl else null
                        }
                    }.awaitAll().firstOrNull { it != null }
                }
                if (reachableUrl != null) {
                    listOf(
                        MusicAudioStreamOption(
                            url = reachableUrl,
                            mimeType = "audio/mpeg",
                            bitrate = 192_000,
                            audioQuality = "Standard (MP3)",
                            source = StreamSourceType.SAAVN,
                            isFullTrack = true
                        )
                    )
                } else {
                    emptyList()
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    data class GaanaSongMatch(
        val trackId: String,
        val seokey: String,
        val title: String,
        val artists: String,
        val album: String = "",
        val artworkUrl: String = "",
        val durationSeconds: Int? = null,
        val songUrl: String = "",
        val language: String = ""
    )

    data class GaanaHealthStatus(
        val ok: Boolean,
        val message: String
    )

    data class GaanaSearchResult(
        val tracks: List<GaanaSongMatch>,
        val errorMessage: String? = null
    )

    data class GaanaStreamCheckResult(
        val trackId: String,
        val seokey: String,
        val options: List<MusicAudioStreamOption>,
        val errorMessage: String? = null
    )

    private suspend fun executeGaanaGetJson(url: String): Pair<Int, JSONObject> {
        if (!circuitBreaker.allowRequest(url)) {
            return 503 to JSONObject().put("error", "Gaana API temporarily paused after repeated failures")
        }
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", LRCLIB_USER_AGENT)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .build()
        return try {
            meteredHttpClient.newCall(request).awaitResponse { response ->
                if (HostCircuitBreaker.isTransientHttpStatus(response.code)) {
                    circuitBreaker.recordFailure(url)
                } else {
                    circuitBreaker.recordSuccess(url)
                }
                val raw = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw.ifBlank { "{}" }) }
                    .getOrElse {
                        JSONObject().put("error", raw.take(180).ifBlank { "HTTP ${response.code}" })
                    }
                response.code to json
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            circuitBreaker.recordFailure(url)
            throw e
        }
    }

    private fun gaanaRootBase(): String {
        val trimmed = gaanaApiBaseUrl.trimEnd('/')
        return if (trimmed.endsWith("/api", ignoreCase = true)) {
            trimmed.dropLast(4).trimEnd('/')
        } else {
            trimmed
        }
    }

    suspend fun checkGaanaHealth(): GaanaHealthStatus {
        val base = gaanaRootBase()
        if (base.isBlank()) return GaanaHealthStatus(ok = false, message = "Gaana API base URL is empty")
        return runCatching {
            val (code, json) = executeGaanaGetJson("$base/api/health")
            val success = json.optBoolean("success", code in 200..299)
            val status = json.optJSONObject("data")?.optString("status", "").orEmpty()
                .ifBlank { json.optString("status", "") }
            val err = json.optString("error", "").trim()
            when {
                code in 200..299 && (success || status.equals("ok", ignoreCase = true)) ->
                    GaanaHealthStatus(ok = true, message = "Online (HTTP $code · ${status.ifBlank { "ok" }})")
                err.isNotEmpty() ->
                    GaanaHealthStatus(ok = false, message = "HTTP $code · $err")
                else ->
                    GaanaHealthStatus(ok = false, message = "Unexpected status (HTTP $code)")
            }
        }.getOrElse { e ->
            GaanaHealthStatus(ok = false, message = e.message?.take(120) ?: "Unable to reach Gaana API")
        }
    }

    suspend fun getGaanaNewReleaseTracks(
        language: String = "hindi",
        page: Int = 0
    ): List<GaanaSongMatch> {
        val base = gaanaRootBase()
        if (base.isBlank()) return emptyList()
        val safeLang = language.trim().lowercase(Locale.US).ifBlank { "hindi" }
        val safePage = page.coerceAtLeast(0)
        return runCatching {
            val (code, json) = executeGaanaGetJson(
                "$base/api/new-releases?language=${encodeUrl(safeLang)}&page=$safePage"
            )
            if (code !in 200..299 || json.has("error")) return@runCatching emptyList()
            val arr = when (val data = json.opt("data")) {
                is JSONArray -> data
                is JSONObject -> data.optJSONArray("tracks") ?: data.optJSONArray("songs")
                else -> json.optJSONArray("tracks") ?: json.optJSONArray("songs")
            }
            jsonArrayToObjectList(arr).mapNotNull { obj ->
                val itemType = obj.optString("type", "").trim().lowercase(Locale.US)
                if (itemType.isNotEmpty() && itemType != "track" && itemType != "song") {
                    return@mapNotNull null
                }
                parseGaanaSongItem(obj)
            }
        }.getOrDefault(emptyList())
    }

    suspend fun searchGaanaSongsDetailed(query: String, limit: Int = 15): GaanaSearchResult {
        val base = gaanaRootBase()
        val cleanQuery = query.trim()
        if (base.isBlank() || cleanQuery.isEmpty()) {
            return GaanaSearchResult(emptyList(), if (base.isBlank()) "Gaana API URL missing" else null)
        }
        val encoded = encodeUrl(cleanQuery)
        val safeLimit = limit.coerceIn(1, 25)
        var lastErr: String? = null

        val primary = runCatching {
            val (code, json) = executeGaanaGetJson("$base/api/search?q=$encoded&limit=$safeLimit")
            if (json.has("error")) {
                lastErr = json.optString("error", "Search error (HTTP $code)").trim()
                return@runCatching emptyList()
            }
            if (code !in 200..299) {
                lastErr = "Search HTTP $code"
                return@runCatching emptyList()
            }
            val arr = when (val data = json.opt("data")) {
                is JSONArray -> data
                is JSONObject -> data.optJSONArray("songs")
                else -> json.optJSONArray("songs")
            }
            jsonArrayToObjectList(arr).mapNotNull(::parseGaanaSongItem)
        }.onFailure { e ->
            lastErr = e.message?.take(140) ?: "Search request failed"
        }.getOrDefault(emptyList())
        if (primary.isNotEmpty()) return GaanaSearchResult(primary, null)

        val fallback = runCatching {
            val (code, json) = executeGaanaGetJson("$base/api/search/songs?q=$encoded&limit=$safeLimit")
            if (json.has("error")) {
                lastErr = json.optString("error", "Search error (HTTP $code)").trim()
                return@runCatching emptyList()
            }
            if (code !in 200..299) {
                lastErr = "Search HTTP $code"
                return@runCatching emptyList()
            }
            val arr = when (val data = json.opt("data")) {
                is JSONArray -> data
                is JSONObject -> data.optJSONArray("songs")
                else -> json.optJSONArray("songs")
            }
            jsonArrayToObjectList(arr).mapNotNull(::parseGaanaSongItem)
        }.onFailure { e ->
            lastErr = e.message?.take(140) ?: "Fallback search request failed"
        }.getOrDefault(emptyList())

        val errText = lastErr
        val readableErr = when {
            fallback.isNotEmpty() -> null
            !errText.isNullOrBlank() && errText.contains("<HTML>", ignoreCase = true) ->
                "Blocked by Gaana WAF (HTML returned from Cloudflare Worker IP)"
            !errText.isNullOrBlank() -> errText
            else -> "No matching songs returned by /api/search"
        }
        return GaanaSearchResult(fallback, readableErr)
    }

    suspend fun resolveGaanaTrackForPlayback(
        match: GaanaSongMatch,
        preferredQuality: String = "high"
    ): GaanaStreamCheckResult {
        val base = gaanaRootBase()
        if (base.isBlank()) {
            return GaanaStreamCheckResult(match.trackId, match.seokey, emptyList(), "Gaana API URL is empty")
        }
        var resolvedTrackId = match.trackId.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }.orEmpty()
        var lookupError: String? = null
        if (resolvedTrackId.isEmpty() && match.seokey.isNotBlank()) {
            runCatching {
                val (code, json) = executeGaanaGetJson("$base/api/songs/${encodeUrl(match.seokey.trim())}")
                val err = json.optString("error", "").trim()
                if (err.isNotEmpty()) {
                    lookupError = if (err.contains("<HTML>", ignoreCase = true)) {
                        "seokey lookup blocked by Gaana WAF (HTTP $code)"
                    } else {
                        "seokey lookup failed: $err"
                    }
                } else if (code in 200..299) {
                    val node = json.optJSONObject("data") ?: json
                    resolvedTrackId = node.optString("track_id", "")
                        .ifBlank { node.optString("entity_id", "") }
                        .trim()
                        .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                        .orEmpty()
                    if (resolvedTrackId.isEmpty()) {
                        lookupError = "No numeric track_id found for seokey '${match.seokey}'"
                    }
                } else {
                    lookupError = "seokey lookup HTTP $code"
                }
            }.onFailure { e ->
                lookupError = e.message?.take(140) ?: "seokey lookup failed"
            }
        }

        if (resolvedTrackId.isEmpty()) {
            return GaanaStreamCheckResult(
                trackId = "",
                seokey = match.seokey,
                options = emptyList(),
                errorMessage = lookupError ?: "Missing numeric track_id for this song"
            )
        }

        val qualityOrder = listOf(preferredQuality.lowercase(Locale.US), "high", "medium", "low")
            .filter { it in setOf("high", "medium", "low") }
            .distinct()
        var lastStreamErr: String? = null

        for (quality in qualityOrder) {
            val result = runCatching {
                executeGaanaGetJson("$base/api/stream/${encodeUrl(resolvedTrackId)}?quality=$quality")
            }.onFailure { e ->
                lastStreamErr = e.message?.take(140) ?: "Stream request failed"
            }.getOrNull() ?: continue

            val (code, json) = result
            val err = json.optString("error", "").trim()
            if (err.isNotEmpty()) {
                lastStreamErr = if (err.contains("<HTML>", ignoreCase = true)) {
                    "Stream endpoint blocked by Gaana WAF (HTTP $code)"
                } else {
                    "$err (HTTP $code, quality=$quality)"
                }
                continue
            }
            if (code !in 200..299) {
                lastStreamErr = "Stream endpoint returned HTTP $code (quality=$quality)"
                continue
            }

            val payload = json.optJSONObject("data") ?: json
            val hlsUrl = payload.optString("hlsUrl", "").trim()
            val directUrl = payload.optString("url", "").trim()
            val rawFormat = payload.optString("format", "").trim().lowercase(Locale.US)
            val bitRateKbps = payload.optString("bitRate", "").trim().toIntOrNull()
                ?: when (quality) {
                    "high" -> 128
                    "medium" -> 64
                    else -> 32
                }
            val qualityLabel = when (quality) {
                "high" -> "High (${bitRateKbps}k HLS)"
                "medium" -> "Medium (${bitRateKbps}k HLS)"
                else -> "Low (${bitRateKbps}k HLS)"
            }

            val options = buildList {
                if (hlsUrl.isNotEmpty() && isSafeMediaUrl(hlsUrl)) {
                    add(
                        MusicAudioStreamOption(
                            url = hlsUrl,
                            mimeType = "application/x-mpegURL",
                            bitrate = bitRateKbps * 1000,
                            audioQuality = qualityLabel,
                            source = StreamSourceType.GAANA,
                            isFullTrack = true
                        )
                    )
                } else if (directUrl.isNotEmpty() &&
                    isSafeMediaUrl(directUrl) &&
                    !directUrl.lowercase(Locale.US).contains("segment-0.")
                ) {
                    val mime = when {
                        directUrl.lowercase(Locale.US).contains(".m3u8") -> "application/x-mpegURL"
                        rawFormat == "mp3" -> "audio/mpeg"
                        else -> "audio/mp4"
                    }
                    add(
                        MusicAudioStreamOption(
                            url = directUrl,
                            mimeType = mime,
                            bitrate = bitRateKbps * 1000,
                            audioQuality = qualityLabel.replace(" HLS", ""),
                            source = StreamSourceType.GAANA,
                            isFullTrack = true
                        )
                    )
                } else {
                    lastStreamErr = if (directUrl.contains("segment-0.", ignoreCase = true)) {
                        "API returned only segment-0 without playable hlsUrl (.m3u8)"
                    } else {
                        "No playable HLS/audio URL returned (quality=$quality)"
                    }
                }
            }
            if (options.isNotEmpty()) {
                return GaanaStreamCheckResult(
                    trackId = resolvedTrackId,
                    seokey = match.seokey,
                    options = options,
                    errorMessage = null
                )
            }
        }

        return GaanaStreamCheckResult(
            trackId = resolvedTrackId,
            seokey = match.seokey,
            options = emptyList(),
            errorMessage = lastStreamErr ?: "Failed to get stream URL"
        )
    }

    suspend fun searchPlayableFallbackTracks(
        query: String,
        limit: Int = 20,
        page: Int = 1
    ): List<GaanaSongMatch> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 30)
        val safePage = page.coerceAtLeast(1)
        return runCatching {
            val url =
                "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=$safeLimit&p=$safePage&q=${encodeUrl(cleanQuery)}"
            val json = executeGetJson(url, bypassHttpCache = true)
            jsonArrayToObjectList(json.optJSONArray("results")).mapNotNull { item ->
                val rawId = item.optString("id", "").trim()
                val moreInfo = item.optJSONObject("more_info") ?: return@mapNotNull null
                val encUrl = moreInfo.optString("encrypted_media_url", "").trim()
                if (rawId.isEmpty() || encUrl.isEmpty()) return@mapNotNull null
                val title = decodeHtmlEntities(item.optString("title", "")).trim()
                if (title.isEmpty()) return@mapNotNull null
                val artistMap = moreInfo.optJSONObject("artistMap")
                val artists = jsonArrayToObjectList(
                    artistMap?.optJSONArray("primary_artists") ?: artistMap?.optJSONArray("artists")
                ).mapNotNull { it.optString("name", "").trim().takeIf(String::isNotEmpty) }
                    .distinct()
                    .joinToString(", ")
                    .ifBlank { decodeHtmlEntities(item.optString("subtitle", "")).trim() }
                val artwork = item.optString("image", "")
                    .trim()
                    .replace("150x150", "500x500")
                    .replace("50x50", "500x500")
                val durationSec = moreInfo.optString("duration", "").toIntOrNull()?.takeIf { it > 0 }
                GaanaSongMatch(
                    trackId = "sv_$rawId",
                    seokey = rawId,
                    title = title,
                    artists = decodeHtmlEntities(artists),
                    album = decodeHtmlEntities(moreInfo.optString("album", "").trim()),
                    artworkUrl = normalizeImageUrl(artwork),
                    durationSeconds = durationSec,
                    songUrl = item.optString("perma_url", "").trim(),
                    language = item.optString("language", "").trim()
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun resolveDirectPlayableFallback(
        title: String,
        artist: String = "",
        durationSeconds: Int? = null,
        thumbnail: String = ""
    ): MusicStreamResponse? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return null
        val saavnOptions = runCatching {
            resolveSaavnFullStreams(
                title = cleanTitle,
                artist = artist,
                targetDurationSec = durationSeconds,
                requireArtistMatchWhenProvided = false
            )
        }.getOrDefault(emptyList())
        val finalOptions = if (saavnOptions.isNotEmpty()) {
            saavnOptions
        } else {
            runCatching {
                resolveAudiusFallbackStreams(cleanTitle, artist, durationSeconds)
            }.getOrDefault(emptyList())
        }
        val best = finalOptions.firstOrNull() ?: return null
        return MusicStreamResponse(
            videoId = "sv_fallback",
            title = cleanTitle,
            artist = artist,
            durationSeconds = durationSeconds,
            thumbnail = thumbnail,
            bestAudioUrl = best.url,
            source = best.source,
            isFullTrack = true,
            streams = finalOptions
        )
    }

    private fun parseGaanaArtists(obj: JSONObject): String {
        val raw = obj.opt("artists")
        return when (raw) {
            is String -> raw.trim()
            is JSONArray -> jsonArrayToObjectList(raw)
                .mapNotNull { it.optString("name", "").trim().takeIf(String::isNotEmpty) }
                .joinToString(", ")
            else -> obj.optString("artists_string", "").trim()
        }
    }

    private fun parseGaanaSongItem(obj: JSONObject): GaanaSongMatch? {
        val rawTrackId = obj.optString("track_id", "")
            .ifBlank { obj.optString("entity_id", "") }
            .ifBlank { obj.optString("id", "") }
            .trim()
        val seokey = obj.optString("seokey", "").trim()
        if (rawTrackId.isEmpty() && seokey.isEmpty()) return null
        val title = decodeHtmlEntities(obj.optString("title", "")).trim()
        if (title.isEmpty()) return null
        val durationSec = when (val d = obj.opt("duration")) {
            is Number -> d.toInt().takeIf { it > 0 }
            is String -> d.trim().toIntOrNull()?.takeIf { it > 0 }
            else -> null
        }
        return GaanaSongMatch(
            trackId = rawTrackId,
            seokey = seokey,
            title = title,
            artists = decodeHtmlEntities(parseGaanaArtists(obj)),
            album = decodeHtmlEntities(obj.optString("album", "").trim()),
            artworkUrl = normalizeImageUrl(obj.optString("artworkUrl", "").trim()),
            durationSeconds = durationSec,
            songUrl = obj.optString("song_url", "").trim(),
            language = obj.optString("language", "").trim()
        )
    }

    suspend fun searchGaanaSongs(query: String, limit: Int = 10): List<GaanaSongMatch> {
        val base = gaanaRootBase()
        val cleanQuery = query.trim()
        if (base.isBlank() || cleanQuery.isEmpty()) return emptyList()
        val encoded = encodeUrl(cleanQuery)
        val safeLimit = limit.coerceIn(1, 25)
        val headers = mapOf("User-Agent" to LRCLIB_USER_AGENT)

        val primary = runCatching {
            val json = executeGetJson(
                url = "$base/api/search?q=$encoded&limit=$safeLimit",
                headers = headers,
                bypassHttpCache = true
            )
            if (json.has("error")) return@runCatching emptyList()
            val arr = when (val data = json.opt("data")) {
                is JSONArray -> data
                is JSONObject -> data.optJSONArray("songs")
                else -> json.optJSONArray("songs")
            }
            jsonArrayToObjectList(arr).mapNotNull(::parseGaanaSongItem)
        }.getOrDefault(emptyList())
        if (primary.isNotEmpty()) return primary

        return runCatching {
            val json = executeGetJson(
                url = "$base/api/search/songs?q=$encoded&limit=$safeLimit",
                headers = headers,
                bypassHttpCache = true
            )
            if (json.has("error")) return@runCatching emptyList()
            val arr = when (val data = json.opt("data")) {
                is JSONArray -> data
                is JSONObject -> data.optJSONArray("songs")
                else -> json.optJSONArray("songs")
            }
            jsonArrayToObjectList(arr).mapNotNull(::parseGaanaSongItem)
        }.getOrDefault(emptyList())
    }

    suspend fun fetchGaanaSongTrackId(seokey: String): String? {
        val base = gaanaRootBase()
        val cleanKey = seokey.trim()
        if (base.isBlank() || cleanKey.isEmpty()) return null
        return runCatching {
            val json = executeGetJson(
                url = "$base/api/songs/${encodeUrl(cleanKey)}",
                headers = mapOf("User-Agent" to LRCLIB_USER_AGENT),
                bypassHttpCache = true
            )
            if (json.has("error")) return@runCatching null
            val node = json.optJSONObject("data") ?: json
            node.optString("track_id", "")
                .ifBlank { node.optString("entity_id", "") }
                .trim()
                .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        }.getOrNull()
    }

    suspend fun getGaanaStreamOptions(
        trackId: String,
        preferredQuality: String = "high"
    ): List<MusicAudioStreamOption> {
        val base = gaanaRootBase()
        val cleanId = trackId.trim()
        if (base.isBlank() || cleanId.isEmpty() || !cleanId.all(Char::isDigit)) return emptyList()
        val qualityOrder = listOf(preferredQuality.lowercase(Locale.US), "high", "medium", "low")
            .filter { it in setOf("high", "medium", "low") }
            .distinct()
        val headers = mapOf("User-Agent" to LRCLIB_USER_AGENT)

        for (quality in qualityOrder) {
            val json = runCatching {
                executeGetJson(
                    url = "$base/api/stream/${encodeUrl(cleanId)}?quality=$quality",
                    headers = headers,
                    bypassHttpCache = true
                )
            }.getOrNull() ?: continue
            if (json.has("error")) continue

            val payload = json.optJSONObject("data") ?: json
            val hlsUrl = payload.optString("hlsUrl", "").trim()
            val directUrl = payload.optString("url", "").trim()
            val rawFormat = payload.optString("format", "").trim().lowercase(Locale.US)
            val bitRateKbps = payload.optString("bitRate", "").trim().toIntOrNull()
                ?: when (quality) {
                    "high" -> 128
                    "medium" -> 64
                    else -> 32
                }
            val qualityLabel = when (quality) {
                "high" -> "High (${bitRateKbps}k HLS)"
                "medium" -> "Medium (${bitRateKbps}k HLS)"
                else -> "Low (${bitRateKbps}k HLS)"
            }

            val options = buildList {
                if (hlsUrl.isNotEmpty() && isSafeMediaUrl(hlsUrl)) {
                    add(
                        MusicAudioStreamOption(
                            url = hlsUrl,
                            mimeType = "application/x-mpegURL",
                            bitrate = bitRateKbps * 1000,
                            audioQuality = qualityLabel,
                            source = StreamSourceType.GAANA,
                            isFullTrack = true
                        )
                    )
                } else if (directUrl.isNotEmpty() &&
                    isSafeMediaUrl(directUrl) &&
                    !directUrl.lowercase(Locale.US).contains("segment-0.")
                ) {
                    val mime = when {
                        directUrl.lowercase(Locale.US).contains(".m3u8") -> "application/x-mpegURL"
                        rawFormat == "mp3" -> "audio/mpeg"
                        else -> "audio/mp4"
                    }
                    add(
                        MusicAudioStreamOption(
                            url = directUrl,
                            mimeType = mime,
                            bitrate = bitRateKbps * 1000,
                            audioQuality = qualityLabel.replace(" HLS", ""),
                            source = StreamSourceType.GAANA,
                            isFullTrack = true
                        )
                    )
                }
            }
            if (options.isNotEmpty()) return options
        }
        return emptyList()
    }

    suspend fun searchAndResolveGaanaSong(
        query: String,
        hintArtist: String = "",
        preferredQuality: String = "high"
    ): MusicStreamResponse? {
        val matches = searchGaanaSongs(query, limit = 10)
        if (matches.isEmpty()) return null
        val normArtist = normalizeForMatch(hintArtist)
        val best = matches.maxByOrNull { m ->
            val artistBonus = if (normArtist.isNotEmpty() && normalizeForMatch(m.artists).contains(normArtist)) 20 else 0
            artistBonus + (if (m.trackId.all(Char::isDigit) && m.trackId.isNotEmpty()) 5 else 0)
        } ?: return null
        val resolvedTrackId = best.trackId.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            ?: best.seokey.takeIf { it.isNotEmpty() }?.let { fetchGaanaSongTrackId(it) }
            ?: return null
        val options = getGaanaStreamOptions(resolvedTrackId, preferredQuality)
        if (options.isEmpty()) return null
        return MusicStreamResponse(
            videoId = resolvedTrackId,
            title = best.title,
            artist = best.artists,
            durationSeconds = best.durationSeconds,
            thumbnail = best.artworkUrl,
            bestAudioUrl = options.first().url,
            source = StreamSourceType.GAANA,
            isFullTrack = true,
            streams = options
        )
    }

    private suspend fun resolveGaanaFullStreams(
        title: String,
        artist: String,
        targetDurationSec: Int?
    ): List<MusicAudioStreamOption> {
        if (gaanaApiBaseUrl.isBlank()) return emptyList()
        val (cleanTitle, cleanArtist, queries) = extractCleanTitleAndArtist(title, artist)
        val normTitle = normalizeForMatch(cleanTitle)
        if (normTitle.isEmpty() || queries.isEmpty()) return emptyList()
        val normArtist = normalizeForMatch(cleanArtist)
        val artistWords = normArtist.split(" ").filter { it.length > 1 }
        val suspiciousVariants = listOf("nightcore", "karaoke", "instrumental", "8d audio", "sped up", "slowed", "ringtone")
        val lowerReqTitle = title.lowercase(Locale.US)
        val maxDurDiff = if (targetDurationSec != null && targetDurationSec >= 900) {
            max(180, (targetDurationSec * 0.12).toInt())
        } else {
            95
        }

        return runCatching {
            withTimeoutOrNull(6_000L) {
                val collected = mutableListOf<Pair<Int, GaanaSongMatch>>()
                for (q in queries.take(2)) {
                    for (item in searchGaanaSongs(q, limit = 8)) {
                        val itemDur = item.durationSeconds ?: 0
                        if (targetDurationSec != null && targetDurationSec > 60 && itemDur in 1..44) continue
                        if (targetDurationSec != null && itemDur > 0 && abs(targetDurationSec - itemDur) > maxDurDiff) continue

                        val lowerRawItem = item.title.lowercase(Locale.US)
                        if (suspiciousVariants.any { v -> lowerRawItem.contains(v) && !lowerReqTitle.contains(v) }) continue

                        val itemTitle = normalizeForMatch(item.title)
                        val titleScore = when {
                            itemTitle == normTitle -> 65
                            (itemTitle.contains(normTitle) || normTitle.contains(itemTitle)) &&
                                min(itemTitle.length, normTitle.length) >= 3 -> 44
                            else -> {
                                val titleWords = normTitle.split(" ").filter { it.length > 1 }
                                val hits = titleWords.count { itemTitle.contains(it) }
                                if (titleWords.isNotEmpty() && hits == titleWords.size) 38 else min(24, hits * 8)
                            }
                        }
                        if (titleScore < 38) continue

                        val itemArtistsNorm = normalizeForMatch(item.artists)
                        val artistHits = if (artistWords.isNotEmpty() && itemArtistsNorm.isNotEmpty()) {
                            artistWords.count { itemArtistsNorm.contains(it) }
                        } else 0
                        if (artistWords.isNotEmpty() && artistHits == 0 && titleScore < 65) continue

                        val score = titleScore + min(35, artistHits * 16)
                        collected.add(score to item)
                    }
                    if (collected.any { it.first >= 75 }) break
                }

                val topMatches = collected
                    .distinctBy { it.second.trackId.ifEmpty { it.second.seokey } }
                    .sortedByDescending { it.first }
                    .take(2)
                    .map { it.second }

                for (match in topMatches) {
                    val trackId = match.trackId.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                        ?: match.seokey.takeIf { it.isNotEmpty() }?.let { fetchGaanaSongTrackId(it) }
                        ?: continue
                    val streamOptions = getGaanaStreamOptions(trackId)
                    if (streamOptions.isEmpty()) continue
                    val firstOpt = streamOptions.first()
                    val probe = probeStreamStatus(
                        rawUrl = firstOpt.url,
                        sendRange = !isAdaptiveManifestOption(firstOpt)
                    )
                    if (probe != StreamProbeResult.BLOCKED && probe != StreamProbeResult.NOT_FOUND) {
                        return@withTimeoutOrNull streamOptions
                    }
                }
                emptyList()
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun normalizeWorkerStreamUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        return if (trimmed.startsWith("/") && apiBaseUrl.isNotBlank()) {
            "$apiBaseUrl$trimmed"
        } else {
            trimmed
        }
    }

    private fun isAdaptiveManifestOption(option: MusicAudioStreamOption): Boolean {
        val cleanMime = option.mimeType.substringBefore(';').trim().lowercase()
        val cleanUrl = option.url.lowercase()
        return cleanMime == "application/x-mpegurl" ||
            cleanMime == "application/vnd.apple.mpegurl" ||
            cleanMime == "application/dash+xml" ||
            cleanMime == "application/vnd.ms-sstr+xml" ||
            cleanUrl.contains(".m3u8") ||
            cleanUrl.contains(".mpd") ||
            cleanUrl.contains(".ism")
    }

    private data class WorkerStreamResolution(
        val response: MusicStreamResponse,
        val verifiedDirectUrls: Set<String>
    )

    private suspend fun resolveWorkerStreams(
        videoId: String,
        hintTitle: String,
        sanitizedHintArtist: String
    ): WorkerStreamResolution? = coroutineScope {
        if (apiBaseUrl.isBlank() || System.currentTimeMillis() < workerCooldownUntilMs.get()) return@coroutineScope null
        // Bypass OkHttp HTTP cache so expired CDN links are never returned from disk
        val workerStreamJson = fetchWorkerJson(
            "/api/stream?id=${encodeUrl(videoId)}",
            bypassHttpCache = true
        ) ?: return@coroutineScope null
        val workerOptions = mutableListOf<MusicAudioStreamOption>()
        for (obj in jsonArrayToObjectList(workerStreamJson.optJSONArray("streams"))) {
            val resolvedUrl = normalizeWorkerStreamUrl(obj.optString("url", ""))
            if (isSafeWorkerMediaUrl(resolvedUrl)) {
                val bitrate = obj.optInt("bitrate", 128000).coerceAtLeast(32000)
                val mime = obj.optString("mimeType", "audio/mp4").ifBlank { "audio/mp4" }
                workerOptions.add(
                    MusicAudioStreamOption(
                        url = resolvedUrl,
                        mimeType = mime,
                        bitrate = bitrate,
                        audioQuality = formatBitrateLabel(bitrate),
                        source = StreamSourceType.YOUTUBE,
                        isFullTrack = true
                    )
                )
            }
        }
        if (workerOptions.isEmpty()) {
            val primaryUrl = normalizeWorkerStreamUrl(workerStreamJson.optString("streamUrl", ""))
            if (isSafeWorkerMediaUrl(primaryUrl)) {
                val bitrate = workerStreamJson.optInt("bitrate", 128000).coerceAtLeast(32000)
                val mime = workerStreamJson.optString("mimeType", "audio/mp4").ifBlank { "audio/mp4" }
                workerOptions.add(
                    MusicAudioStreamOption(
                        url = primaryUrl,
                        mimeType = mime,
                        bitrate = bitrate,
                        audioQuality = formatBitrateLabel(bitrate),
                        source = StreamSourceType.YOUTUBE,
                        isFullTrack = true
                    )
                )
            }
        }
        if (workerOptions.isEmpty()) return@coroutineScope null

        val sortedWorker = workerOptions
            .distinctBy { it.url }
            .sortedWith(
                compareBy<MusicAudioStreamOption> { it.mimeType.startsWith("video/", ignoreCase = true) }
                    .thenByDescending { it.bitrate >= 96_000 }
                    .thenByDescending { it.mimeType.startsWith("audio/mp4", ignoreCase = true) }
                    .thenByDescending { it.bitrate }
            )
        // Probe progressive non-proxy URLs to rewrite HTTP 403/410 links through /api/proxy;
        // keep adaptive manifests, proxy URLs, and non-blocked results intact so fast worker URLs are not dropped.
        val probeResults = sortedWorker.take(2).map { opt ->
            async {
                if (isAdaptiveManifestOption(opt)) {
                    return@async opt to true
                }
                if (opt.url.startsWith("$apiBaseUrl/api/proxy")) {
                    // Proxy links outrank failed direct CDN probes inside usableWorker, while verifiedDirectUrls filters them out so Direct Innertube still runs
                    return@async opt to true
                }
                val directStatus = probeStreamStatus(opt.url, allowWorkerHost = true)
                when {
                    directStatus == StreamProbeResult.REACHABLE -> opt to true
                    (directStatus == StreamProbeResult.BLOCKED || directStatus == StreamProbeResult.NOT_FOUND) &&
                        !opt.url.startsWith("$apiBaseUrl/api/proxy") -> {
                        val proxiedUrl = "$apiBaseUrl/api/proxy?url=${encodeUrl(opt.url)}"
                        val proxyStatus = probeStreamStatus(proxiedUrl, allowWorkerHost = true)
                        if (proxyStatus != StreamProbeResult.BLOCKED && proxyStatus != StreamProbeResult.NOT_FOUND) {
                            // Keep proxy fallback non-verified so direct Innertube isn't cancelled prematurely
                            opt.copy(url = proxiedUrl) to false
                        } else {
                            null to false
                        }
                    }
                    // Transient non-403 failure (e.g. slow probe or range quirk): keep as usable fallback
                    else -> opt to false
                }
            }
        }.awaitAll()

        val verifiedWorker = probeResults.filter { it.second }.mapNotNull { it.first }
        val nonBlockedFallback = probeResults.filter { !it.second }.mapNotNull { it.first }
        val usableWorker = if (verifiedWorker.isNotEmpty() || nonBlockedFallback.isNotEmpty()) {
            (verifiedWorker + nonBlockedFallback + sortedWorker.drop(2)).distinctBy { it.url }
        } else {
            emptyList()
        }

        if (usableWorker.isNotEmpty()) {
            val workerDuration = workerStreamJson.optInt("duration", 0).takeIf { it > 0 }
            val verifiedDirectUrls = verifiedWorker
                .filter { !it.url.startsWith("$apiBaseUrl/api/proxy") }
                .mapTo(HashSet()) { it.url }
            WorkerStreamResolution(
                response = MusicStreamResponse(
                    videoId = videoId,
                    title = hintTitle.ifBlank { workerStreamJson.optString("title", "").ifBlank { "Unknown Track" } },
                    artist = sanitizedHintArtist.ifBlank { workerStreamJson.optString("artist", "") },
                    durationSeconds = workerDuration,
                    thumbnail = workerStreamJson.optString("thumbnail", "")
                        .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
                    bestAudioUrl = usableWorker.first().url,
                    source = StreamSourceType.YOUTUBE,
                    isFullTrack = true,
                    streams = usableWorker
                ),
                verifiedDirectUrls = verifiedDirectUrls
            )
        } else {
            Log.w(
                STREAM_LOG_TAG,
                "Worker /api/stream URLs failed verification for videoId=$videoId; falling back to direct resolvers"
            )
            null
        }
    }

    private sealed interface StreamRaceEvent {
        data class Winner(val response: MusicStreamResponse) : StreamRaceEvent
        data class WorkerSoftFallback(val response: MusicStreamResponse) : StreamRaceEvent
        data class YtSoftFallback(val response: MusicStreamResponse) : StreamRaceEvent
        data class YtFinishedEmpty(val result: DirectYtResult) : StreamRaceEvent
        data object NoStreams : StreamRaceEvent
    }

    suspend fun getAudioStreamsForVideo(
        videoId: String,
        hintTitle: String = "",
        hintArtist: String = "",
        bypassCache: Boolean = false,
        hintDurationSec: Int? = null,
        excludeUrls: Set<String> = emptySet(),
        excludeSources: Set<StreamSourceType> = emptySet(),
        preferAlternateClientOrder: Boolean = bypassCache
    ): MusicStreamResponse = coroutineScope {
        if (!isValidVideoId(videoId)) {
            throw AppException.UnavailableContentException("Invalid track identifier.")
        }
        val resolveStartNs = System.nanoTime()
        if (!bypassCache && excludeUrls.isEmpty() && excludeSources.isEmpty()) {
            streamCache.get(videoId)?.let { cached ->
                val elapsedMs = String.format(Locale.US, "%.1f", (System.nanoTime() - resolveStartNs) / 1_000_000.0)
                streamLogSink(
                    Log.INFO,
                    STREAM_LOG_TAG,
                    "[AudioStreamFetch] videoId=$videoId cacheHit=true source=${cached.source.name} streamCount=${cached.streams.size} totalTimeMs=$elapsedMs"
                )
                return@coroutineScope cached
            }
        }

        fun filterExcluded(options: List<MusicAudioStreamOption>): List<MusicAudioStreamOption> {
            if (excludeUrls.isEmpty()) return options
            return options.filterNot { it.url in excludeUrls }
        }

        val sanitizedHintArtist = cleanRawArtistHint(hintArtist)
        if (videoId.startsWith("gn_") && excludeSources.none { it == StreamSourceType.GAANA }) {
            val rawGaanaId = videoId.removePrefix("gn_").trim()
            if (rawGaanaId.isNotEmpty() && rawGaanaId.all(Char::isDigit)) {
                val gaanaOpts = filterExcluded(getGaanaStreamOptions(rawGaanaId))
                if (gaanaOpts.isNotEmpty()) {
                    val response = MusicStreamResponse(
                        videoId = videoId,
                        title = hintTitle.ifBlank { "Gaana Track $rawGaanaId" },
                        artist = sanitizedHintArtist,
                        durationSeconds = hintDurationSec,
                        thumbnail = "",
                        bestAudioUrl = gaanaOpts.first().url,
                        source = StreamSourceType.GAANA,
                        isFullTrack = true,
                        streams = gaanaOpts
                    )
                    streamCache.put(videoId, response)
                    return@coroutineScope response
                }
            }
        }
        if (videoId.startsWith("sv_") && StreamSourceType.SAAVN !in excludeSources) {
            val rawSaavnId = videoId.removePrefix("sv_").trim()
            val directSaavn = resolveSaavnStreamsById(
                saavnId = rawSaavnId,
                hintTitle = hintTitle,
                hintArtist = sanitizedHintArtist,
                hintDurationSec = hintDurationSec
            )
            val usableStreams = filterExcluded(directSaavn?.streams.orEmpty())
            if (directSaavn != null && usableStreams.isNotEmpty()) {
                val response = directSaavn.copy(
                    bestAudioUrl = usableStreams.first().url,
                    streams = usableStreams
                )
                if (!bypassCache && excludeUrls.isEmpty() && excludeSources.isEmpty()) {
                    streamCache.put(videoId, response)
                }
                val elapsedMs = String.format(Locale.US, "%.1f", (System.nanoTime() - resolveStartNs) / 1_000_000.0)
                streamLogSink(
                    Log.INFO,
                    STREAM_LOG_TAG,
                    "[AudioStreamFetch] videoId=$videoId cacheHit=false source=SAAVN_DIRECT streamCount=${usableStreams.size} totalTimeMs=$elapsedMs"
                )
                return@coroutineScope response
            }
        }

        val defaultThumbnail = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        val ytExcluded = StreamSourceType.YOUTUBE in excludeSources
        val saavnExcluded = StreamSourceType.SAAVN in excludeSources
        val workerActive = apiBaseUrl.isNotBlank() && System.currentTimeMillis() >= workerCooldownUntilMs.get()
        val allowWorkerRacer = workerActive && !ytExcluded
        val allowSaavnRacer = hintTitle.isNotBlank() && (!saavnExcluded || excludeUrls.isNotEmpty())
        // Direct YouTube Innertube uses 7 distinct clients + HLS/DASH fallbacks, so never lock it out on
        // smart retry when Saavn doesn't match (e.g. 30-40 min audio) or Worker previously failed.
        val allowYtRacer = !ytExcluded || allowSaavnRacer || excludeUrls.isNotEmpty() || preferAlternateClientOrder
        val hasAnyFilteredRacer = allowWorkerRacer || allowYtRacer || allowSaavnRacer
        val runWorkerRacer = workerActive && (allowWorkerRacer || !hasAnyFilteredRacer)
        val runYtRacer = allowYtRacer || !hasAnyFilteredRacer
        val runSaavnRacer = hintTitle.isNotBlank() && (allowSaavnRacer || !hasAnyFilteredRacer)

        // First-Success-Wins parallel race across Tier-1 resolvers (Worker, Direct Innertube, Saavn hint).
        // Metadata (getSongDetails) is NOT awaited on the critical playback path.
        val racerCount = (if (runWorkerRacer) 1 else 0) +
            (if (runYtRacer) 1 else 0) +
            (if (runSaavnRacer) 1 else 0)
        val raceChannel = Channel<StreamRaceEvent>(racerCount.coerceAtLeast(1))
        val racerJobs = mutableListOf<Job>()

        if (runWorkerRacer) {
            racerJobs += launch {
                val workerResolution = try {
                    resolveWorkerStreams(videoId, hintTitle, sanitizedHintArtist)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val workerRes = workerResolution?.response
                val filteredWorker = workerRes?.streams?.let(::filterExcluded).orEmpty()
                if (workerRes != null && filteredWorker.isNotEmpty()) {
                    val updatedWorker = workerRes.copy(
                        bestAudioUrl = filteredWorker.first().url,
                        source = filteredWorker.first().source,
                        streams = filteredWorker
                    )
                    val hasVerifiedDirect = filteredWorker.any { it.url in workerResolution.verifiedDirectUrls }
                    if (hasVerifiedDirect) {
                        raceChannel.trySend(StreamRaceEvent.Winner(updatedWorker))
                    } else {
                        // Do not let unverified or /api/proxy Worker links cancel Direct Innertube resolution
                        raceChannel.trySend(StreamRaceEvent.WorkerSoftFallback(updatedWorker))
                    }
                } else {
                    raceChannel.trySend(StreamRaceEvent.NoStreams)
                }
            }
        }

        if (runYtRacer) {
            racerJobs += launch {
                val ytDirect = resolveDirectYouTubeStreams(
                    videoId,
                    preferAlternateOrder = preferAlternateClientOrder || bypassCache
                )
                val filteredYt = filterExcluded(ytDirect.streams)
                if (filteredYt.isNotEmpty()) {
                    val verifiedSet = ytDirect.verifiedUrls
                    val sortedYt = filteredYt
                        .distinctBy { it.url }
                        .sortedWith(
                            compareBy<MusicAudioStreamOption> { it.mimeType.startsWith("video/", ignoreCase = true) }
                                .thenByDescending { it.url in verifiedSet }
                                .thenByDescending { it.bitrate >= 96_000 }
                                .thenByDescending { it.mimeType.startsWith("audio/mp4", ignoreCase = true) }
                                .thenByDescending { it.bitrate }
                        )
                    val resolvedTitle = hintTitle.ifBlank { ytDirect.title ?: "Unknown Track" }
                    val resolvedArtist = sanitizedHintArtist.ifBlank {
                        ytDirect.author?.let(::cleanRawArtistHint)?.takeIf { it.isNotEmpty() } ?: ""
                    }
                    val response = MusicStreamResponse(
                        videoId = videoId,
                        title = resolvedTitle,
                        artist = resolvedArtist,
                        durationSeconds = ytDirect.durationSeconds ?: hintDurationSec,
                        thumbnail = defaultThumbnail,
                        bestAudioUrl = sortedYt.first().url,
                        source = sortedYt.first().source,
                        isFullTrack = true,
                        streams = sortedYt
                    )
                    if (ytExcluded && runSaavnRacer) {
                        raceChannel.trySend(StreamRaceEvent.YtSoftFallback(response))
                    } else {
                        raceChannel.trySend(StreamRaceEvent.Winner(response))
                    }
                } else {
                    raceChannel.trySend(StreamRaceEvent.YtFinishedEmpty(ytDirect))
                }
            }
        }

        if (runSaavnRacer) {
            racerJobs += launch {
                val saavnStreams = try {
                    resolveSaavnFullStreams(
                        title = hintTitle,
                        artist = sanitizedHintArtist,
                        targetDurationSec = hintDurationSec,
                        requireArtistMatchWhenProvided = !ytExcluded
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                val filteredSaavn = filterExcluded(saavnStreams)
                if (filteredSaavn.isNotEmpty()) {
                    val sortedSaavn = filteredSaavn.distinctBy { it.url }
                    val response = MusicStreamResponse(
                        videoId = videoId,
                        title = hintTitle,
                        artist = sanitizedHintArtist,
                        durationSeconds = hintDurationSec,
                        thumbnail = defaultThumbnail,
                        bestAudioUrl = sortedSaavn.first().url,
                        source = sortedSaavn.first().source,
                        isFullTrack = true,
                        streams = sortedSaavn
                    )
                    raceChannel.trySend(StreamRaceEvent.Winner(response))
                } else {
                    raceChannel.trySend(StreamRaceEvent.NoStreams)
                }
            }
        }

        var ytEmptyResult: DirectYtResult? = null
        var softWorkerWinner: MusicStreamResponse? = null
        var softYtWinner: MusicStreamResponse? = null
        val raceWinner: MusicStreamResponse? = try {
            var remaining = racerCount
            var winner: MusicStreamResponse? = null
            while (remaining > 0) {
                when (val event = raceChannel.receive()) {
                    is StreamRaceEvent.Winner -> {
                        winner = event.response
                        racerJobs.forEach { it.cancel() }
                        break
                    }
                    is StreamRaceEvent.WorkerSoftFallback -> {
                        softWorkerWinner = event.response
                    }
                    is StreamRaceEvent.YtSoftFallback -> {
                        softYtWinner = event.response
                    }
                    is StreamRaceEvent.YtFinishedEmpty -> {
                        ytEmptyResult = event.result
                    }
                    StreamRaceEvent.NoStreams -> Unit
                }
                remaining--
            }
            winner
        } finally {
            racerJobs.forEach { it.cancel() }
            raceChannel.close()
        }

        val fastWinner = when {
            raceWinner != null -> {
                val extraWorkerStreams = softWorkerWinner?.streams.orEmpty()
                if (extraWorkerStreams.isNotEmpty()) {
                    val merged = (raceWinner.streams + extraWorkerStreams).distinctBy { it.url }
                    raceWinner.copy(streams = merged)
                } else {
                    raceWinner
                }
            }
            softYtWinner != null -> {
                val localSoftYt = softYtWinner
                val extraWorkerStreams = softWorkerWinner?.streams.orEmpty()
                if (extraWorkerStreams.isNotEmpty()) {
                    val merged = (localSoftYt.streams + extraWorkerStreams).distinctBy { it.url }
                    localSoftYt.copy(streams = merged)
                } else {
                    localSoftYt
                }
            }
            else -> softWorkerWinner
        }

        if (fastWinner != null) {
            streamCache.put(videoId, fastWinner)
            val elapsedMs = String.format(Locale.US, "%.1f", (System.nanoTime() - resolveStartNs) / 1_000_000.0)
            streamLogSink(
                Log.INFO,
                STREAM_LOG_TAG,
                "[AudioStreamFetch] videoId=$videoId cacheHit=false source=${fastWinner.source.name} streamCount=${fastWinner.streams.size} totalTimeMs=$elapsedMs"
            )
            return@coroutineScope fastWinner
        }

        // Fallback path (runs only if all fast Tier-1 racers returned empty):
        // Now fetch song details if needed to enrich fallback title/artist/duration.
        val ytDirect = ytEmptyResult ?: DirectYtResult()
        val songMeta = try {
            getSongDetails(videoId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val title = hintTitle.ifBlank { ytDirect.title ?: songMeta?.title ?: "Unknown Track" }
        val artist = sanitizedHintArtist.ifBlank {
            songMeta?.artists?.firstOrNull()?.name?.takeIf { !isGenericOrLabelArtist(it) }
                ?: ytDirect.author?.let(::cleanRawArtistHint)?.takeIf { it.isNotEmpty() }
                ?: ""
        }
        val durationSeconds = ytDirect.durationSeconds ?: songMeta?.durationSeconds
        val thumbnail = songMeta?.thumbnail?.ifEmpty { null } ?: defaultThumbnail

        val allStreams = mutableListOf<MusicAudioStreamOption>()
        if (title != "Unknown Track") {
            val ranStrictArtistSaavn = runSaavnRacer && !ytExcluded && sanitizedHintArtist.isNotBlank()
            val artistWasEnriched = sanitizedHintArtist.isBlank() && artist.isNotBlank()
            val saavnDeferred = if (!runSaavnRacer || ranStrictArtistSaavn || artistWasEnriched || title != hintTitle || durationSeconds != null) {
                async { resolveSaavnFullStreams(title, artist, durationSeconds) }
            } else null
            val altDef = async {
                resolveAlternateYouTubeTrackStreams(
                    originalVideoId = videoId,
                    title = title,
                    artist = artist,
                    targetDurationSec = durationSeconds
                )
            }
            val audiusDef = async {
                resolveAudiusFallbackStreams(title, artist, durationSeconds)
            }
            val gaanaDef = if (StreamSourceType.GAANA !in excludeSources || excludeUrls.isNotEmpty()) {
                async { resolveGaanaFullStreams(title, artist, durationSeconds) }
            } else null
            if (saavnDeferred != null) {
                allStreams.addAll(saavnDeferred.await())
            }
            allStreams.addAll(altDef.await())
            allStreams.addAll(audiusDef.await())
            if (gaanaDef != null) {
                allStreams.addAll(gaanaDef.await())
            }
        }

        val sortedStreams = allStreams
            .filterNot { excludeUrls.isNotEmpty() && it.url in excludeUrls }
            .distinctBy { it.url }
            .sortedWith(
                compareBy<MusicAudioStreamOption> { it.mimeType.startsWith("video/", ignoreCase = true) }
                    .thenByDescending { it.bitrate }
            )

        // If every upstream resolution attempt failed with a network/timeout/server error,
        // propagate it so the player surfaces a clear Retry error instead of "Stream unavailable".
        if (sortedStreams.isEmpty() && ytDirect.lastError != null &&
            (ErrorMapper.isNetworkCause(ytDirect.lastError) ||
                ErrorMapper.isTimeoutCause(ytDirect.lastError) ||
                ytDirect.lastError is AppException.HttpStatusException ||
                ytDirect.lastError is AppException.UnavailableContentException)
        ) {
            throw ytDirect.lastError
        }

        val best = sortedStreams.firstOrNull()
        val response = MusicStreamResponse(
            videoId = videoId,
            title = title,
            artist = artist,
            durationSeconds = durationSeconds,
            thumbnail = thumbnail,
            bestAudioUrl = best?.url.orEmpty(),
            source = best?.source ?: StreamSourceType.NONE,
            isFullTrack = true,
            streams = sortedStreams
        )
        if (sortedStreams.isNotEmpty()) {
            streamCache.put(videoId, response)
        }
        val elapsedMs = String.format(Locale.US, "%.1f", (System.nanoTime() - resolveStartNs) / 1_000_000.0)
        streamLogSink(
            if (sortedStreams.isNotEmpty()) Log.INFO else Log.WARN,
            STREAM_LOG_TAG,
            "[AudioStreamFetch] videoId=$videoId cacheHit=false source=${response.source.name} streamCount=${sortedStreams.size} totalTimeMs=$elapsedMs"
        )
        response
    }

    suspend fun verifyTrackPlayableUrl(
        videoId: String,
        hintTitle: String = "",
        hintArtist: String = ""
    ): TrackUrlVerificationResult = withContext(Dispatchers.IO) {
        if (!isValidVideoId(videoId)) {
            return@withContext TrackUrlVerificationResult.INVALID
        }
        try {
            suspend fun checkResponse(streamResponse: MusicStreamResponse): TrackUrlVerificationResult {
                val candidateUrls = buildList {
                    if (streamResponse.bestAudioUrl.isNotBlank()) add(streamResponse.bestAudioUrl)
                    streamResponse.streams.forEach { if (it.url.isNotBlank()) add(it.url) }
                }.distinct()
                if (candidateUrls.isEmpty()) {
                    return TrackUrlVerificationResult.INVALID
                }

                var sawTransientFailure = false
                for (url in candidateUrls.take(3)) {
                    val isDirectSafe = isSafeMediaUrl(url)
                    val isWorkerSafe = !isDirectSafe && isSafeWorkerMediaUrl(url)
                    if (!isDirectSafe && !isWorkerSafe) continue
                    val isManifest = url.lowercase().let { it.contains(".m3u8") || it.contains(".mpd") || it.contains(".ism") }
                    when (probeStreamStatus(url, allowWorkerHost = isWorkerSafe, sendRange = !isManifest)) {
                        StreamProbeResult.REACHABLE -> return TrackUrlVerificationResult.VALID
                        StreamProbeResult.NOT_FOUND -> Unit
                        // 403 / 410 / timeout / 5xx can be caused by IP, client UA, or temporary URL expiry
                        StreamProbeResult.BLOCKED,
                        StreamProbeResult.FAILED -> sawTransientFailure = true
                    }
                }
                return if (sawTransientFailure) {
                    TrackUrlVerificationResult.NETWORK_ERROR
                } else {
                    TrackUrlVerificationResult.INVALID
                }
            }

            val firstResult = checkResponse(
                getAudioStreamsForVideo(
                    videoId = videoId,
                    hintTitle = hintTitle,
                    hintArtist = hintArtist,
                    bypassCache = false
                )
            )
            if (firstResult != TrackUrlVerificationResult.INVALID) {
                return@withContext firstResult
            }

            // Re-resolve once bypassing streamCache so expired cached links don't falsely mark tracks unplayable
            checkResponse(
                getAudioStreamsForVideo(
                    videoId = videoId,
                    hintTitle = hintTitle,
                    hintArtist = hintArtist,
                    bypassCache = true
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: AppException.UnavailableContentException) {
            TrackUrlVerificationResult.INVALID
        } catch (e: Exception) {
            val httpCode = ErrorMapper.findHttpStatusCode(e)
            when {
                ErrorMapper.isNetworkCause(e) || ErrorMapper.isTimeoutCause(e) -> TrackUrlVerificationResult.NETWORK_ERROR
                httpCode == 404 -> TrackUrlVerificationResult.INVALID
                else -> TrackUrlVerificationResult.NETWORK_ERROR
            }
        }
    }

    // -------------------------------------------------------------------------
    // 10. Synced Lyrics (LRCLIB Exact -> LRCLIB Fuzzy -> YTMusic Plain Lyrics)
    // -------------------------------------------------------------------------
    suspend fun getSyncedLyrics(
        title: String,
        artist: String = "",
        videoId: String = "",
        preferredProvider: LyricsProviderPreference = LyricsProviderPreference.AUTO
    ): MusicLyricsResponse {
        val cleanTitle = title
            .replace(Regex("\\([^)]*(?:official|video|audio|lyrics?|hd|4k|visualizer|remaster)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[[^\\]]*]"), "")
            .trim()
        val cleanArtist = artist.replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "").trim()

        var transientError: Throwable? = null
        var anyNonErrorResponse = false

        // If user explicitly chose YouTube Music as main lyrics provider, try YTMusic first
        if (preferredProvider == LyricsProviderPreference.YTMUSIC && isValidVideoId(videoId)) {
            runCatching {
                val song = getSongDetails(videoId)
                val lid = song.lyricsBrowseId
                if (!lid.isNullOrEmpty()) {
                    val browse = postYtmInnertube("browse", JSONObject().put("browseId", lid))
                    val sections = jsonArrayToObjectList(
                        browse.optJSONObject("contents")
                            ?.optJSONObject("sectionListRenderer")
                            ?.optJSONArray("contents")
                    )
                    for (section in sections) {
                        val desc = getRunsText(
                            section.optJSONObject("musicDescriptionShelfRenderer")?.optJSONObject("description")
                        ).trim()
                        if (desc.isNotEmpty()) {
                            return MusicLyricsResponse(
                                title = cleanTitle.ifEmpty { song.title },
                                artist = cleanArtist.ifEmpty { song.artists.firstOrNull()?.name.orEmpty() },
                                synced = false,
                                source = LyricsSource.YTMUSIC,
                                plainLyrics = desc
                            )
                        }
                    }
                }
            }
        }

        // 0. Cloudflare Worker lyrics lookup (skipped when LRCLIB is explicitly selected first)
        if (cleanTitle.isNotEmpty() && preferredProvider != LyricsProviderPreference.LRCLIB) {
            val artistQuery = if (cleanArtist.isNotEmpty()) "&artist=${encodeUrl(cleanArtist)}" else ""
            val workerLyrics = fetchWorkerJson("/api/lyrics?track=${encodeUrl(cleanTitle)}$artistQuery")
            if (workerLyrics != null) {
                val syncedStr = workerLyrics.optString("syncedLyrics", "").trim()
                if (syncedStr.isNotEmpty() && syncedStr != "null") {
                    return MusicLyricsResponse(
                        title = cleanTitle,
                        artist = cleanArtist,
                        synced = true,
                        source = LyricsSource.LRCLIB,
                        lines = parseLrcLyrics(syncedStr),
                        plainLyrics = workerLyrics.optString("plainLyrics", "").takeUnless { it == "null" }.orEmpty()
                    )
                }
                val plainStr = workerLyrics.optString("plainLyrics", "").trim()
                if (plainStr.isNotEmpty() && plainStr != "null") {
                    return MusicLyricsResponse(
                        title = cleanTitle,
                        artist = cleanArtist,
                        synced = false,
                        source = LyricsSource.LRCLIB,
                        plainLyrics = plainStr
                    )
                }
            }
        }

        // 1. Exact LRCLIB lookup
        if (cleanTitle.isNotEmpty() && cleanArtist.isNotEmpty()) {
            try {
                val url = "https://lrclib.net/api/get?track_name=${encodeUrl(cleanTitle)}&artist_name=${encodeUrl(cleanArtist)}"
                val json = executeGetJson(url, mapOf("User-Agent" to LRCLIB_USER_AGENT))
                anyNonErrorResponse = true
                val syncedStr = json.optString("syncedLyrics", "").trim()
                if (syncedStr.isNotEmpty()) {
                    return MusicLyricsResponse(
                        title = cleanTitle,
                        artist = cleanArtist,
                        synced = true,
                        source = LyricsSource.LRCLIB,
                        lines = parseLrcLyrics(syncedStr),
                        plainLyrics = json.optString("plainLyrics", "")
                    )
                }
                val plainStr = json.optString("plainLyrics", "").trim()
                if (plainStr.isNotEmpty()) {
                    return MusicLyricsResponse(
                        title = cleanTitle,
                        artist = cleanArtist,
                        synced = false,
                        source = LyricsSource.LRCLIB,
                        plainLyrics = plainStr
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AppException.HttpStatusException) {
                if (e.statusCode == 404) {
                    anyNonErrorResponse = true
                } else {
                    transientError = e
                }
            } catch (e: Exception) {
                transientError = e
            }
        }

        // 2. Fuzzy LRCLIB search
        val query = listOf(cleanTitle, cleanArtist).filter { it.isNotEmpty() }.joinToString(" ").trim()
        if (query.isNotEmpty()) {
            try {
                val url = "https://lrclib.net/api/search?q=${encodeUrl(query)}"
                val raw = executeGetText(url, mapOf("User-Agent" to LRCLIB_USER_AGENT))
                anyNonErrorResponse = true
                val list = jsonArrayToObjectList(JSONArray(raw))
                val withSynced = list.firstOrNull { it.optString("syncedLyrics", "").trim().isNotEmpty() }
                if (withSynced != null) {
                    return MusicLyricsResponse(
                        title = cleanTitle.ifEmpty { withSynced.optString("trackName", "") },
                        artist = cleanArtist.ifEmpty { withSynced.optString("artistName", "") },
                        synced = true,
                        source = LyricsSource.LRCLIB,
                        lines = parseLrcLyrics(withSynced.optString("syncedLyrics")),
                        plainLyrics = withSynced.optString("plainLyrics", "")
                    )
                }
                val withPlain = list.firstOrNull { it.optString("plainLyrics", "").trim().isNotEmpty() }
                if (withPlain != null) {
                    return MusicLyricsResponse(
                        title = cleanTitle.ifEmpty { withPlain.optString("trackName", "") },
                        artist = cleanArtist.ifEmpty { withPlain.optString("artistName", "") },
                        synced = false,
                        source = LyricsSource.LRCLIB,
                        plainLyrics = withPlain.optString("plainLyrics", "").trim()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (transientError == null) transientError = e
            }
        }

        // 3. YTMusic plain lyrics fallback via lyricsBrowseId
        if (isValidVideoId(videoId)) {
            try {
                val song = getSongDetails(videoId)
                val lid = song.lyricsBrowseId
                if (!lid.isNullOrEmpty()) {
                    val browse = postYtmInnertube("browse", JSONObject().put("browseId", lid))
                    anyNonErrorResponse = true
                    val sections = jsonArrayToObjectList(
                        browse.optJSONObject("contents")
                            ?.optJSONObject("sectionListRenderer")
                            ?.optJSONArray("contents")
                    )
                    for (section in sections) {
                        val desc = getRunsText(
                            section.optJSONObject("musicDescriptionShelfRenderer")?.optJSONObject("description")
                        ).trim()
                        if (desc.isNotEmpty()) {
                            return MusicLyricsResponse(
                                title = cleanTitle.ifEmpty { song.title },
                                artist = cleanArtist.ifEmpty { song.artists.firstOrNull()?.name.orEmpty() },
                                synced = false,
                                source = LyricsSource.YTMUSIC,
                                plainLyrics = desc
                            )
                        }
                    }
                } else {
                    anyNonErrorResponse = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (transientError == null) transientError = e
            }
        }

        if (!anyNonErrorResponse && transientError != null) {
            throw transientError
        }

        return MusicLyricsResponse(
            title = cleanTitle,
            artist = cleanArtist,
            synced = false,
            source = LyricsSource.NONE
        )
    }

    // -------------------------------------------------------------------------
    // 11. Recommendations, Moods, Languages & Paginated Discovery Feed
    // -------------------------------------------------------------------------
    private fun normalizeMoodKey(rawMood: String?): String {
        val clean = rawMood.orEmpty().trim().lowercase().replace(Regex("\\s+"), "-")
        return if (clean in HOME_MOOD_CONFIGS) clean else "all"
    }

    private fun normalizeSelectedLanguages(rawLanguages: List<String>): List<MusicLanguageOption> {
        val out = mutableListOf<MusicLanguageOption>()
        val seen = HashSet<String>()
        for (raw in rawLanguages) {
            val clean = raw.trim().lowercase()
            val opt = LANGUAGE_MAP[clean]
            if (opt != null && seen.add(opt.id)) {
                out.add(opt)
                if (out.size >= 8) break
            }
        }
        return out
    }

    private fun itemMatchesLanguage(item: MusicSearchItem, langs: List<MusicLanguageOption>): Boolean {
        if (langs.isEmpty()) return false
        val text = buildString {
            append(item.title).append(' ')
            append(item.subtitle).append(' ')
            append(item.album?.name.orEmpty()).append(' ')
            item.artists.forEach { append(it.name).append(' ') }
        }
        val lower = text.lowercase()
        return langs.any { lang ->
            val pattern = LANGUAGE_SCRIPT_TESTS[lang.id]
            (pattern != null && pattern.containsMatchIn(text)) || lower.contains(lang.label.lowercase())
        }
    }

    private fun interleaveGroups(groups: List<List<MusicSearchItem>>): List<MusicSearchItem> {
        val out = mutableListOf<MusicSearchItem>()
        val maxLen = groups.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (group in groups) {
                if (i < group.size) out.add(group[i])
            }
        }
        return out
    }

    private fun prioritizeItemsByLanguage(
        items: List<MusicSearchItem>,
        langs: List<MusicLanguageOption>
    ): List<MusicSearchItem> {
        if (langs.isEmpty() || items.size <= 1) return items
        val (matched, rest) = items.partition { itemMatchesLanguage(it, langs) }
        return matched + rest
    }

    private fun isCleanDiscoveryTrack(item: MusicSearchItem): Boolean {
        val vid = item.videoId ?: return false
        if (!isValidVideoId(vid)) return false
        if (item.type != MusicItemType.SONG && item.type != MusicItemType.VIDEO) return false
        if (NON_MUSIC_SPAM_REGEX.containsMatchIn(item.title)) return false
        if (!isAllowedOnHomeFeed(item)) return false
        val secs = item.durationSeconds?.takeIf { it > 0 } ?: parseDurationToSeconds(item.duration) ?: 0
        if (secs in 1..69) return false
        return true
    }

    private fun sortByLanguageAndViews(
        items: List<MusicSearchItem>,
        lang: MusicLanguageOption?
    ): List<MusicSearchItem> {
        val seen = HashSet<String>()
        val deduped = items.filter { item ->
            val vid = item.videoId ?: return@filter false
            seen.add(vid) && isCleanDiscoveryTrack(item)
        }
        val targets = if (lang != null) listOf(lang) else emptyList()
        return deduped.sortedWith(
            compareByDescending<MusicSearchItem> {
                if (targets.isNotEmpty() && itemMatchesLanguage(it, targets)) 1 else 0
            }.thenByDescending {
                UserTasteAnalyzer.extractItemViewCount(it)
            }
        )
    }

    private suspend fun fetchMostViewedForLanguage(
        lang: MusicLanguageOption,
        moodKey: String,
        moodLabel: String,
        source: MusicSearchSource,
        primaryStyleTerms: String,
        bypassCache: Boolean = false,
        queryModifier: String = "",
        onSuccess: () -> Unit,
        onError: (Throwable) -> Unit
    ): List<MusicSearchItem> = coroutineScope {
        val modSuffix = queryModifier.trim().let { if (it.isNotEmpty()) " $it" else "" }
        val ytQuery = when {
            moodKey != "all" -> "${lang.label} $moodLabel official song$modSuffix"
            primaryStyleTerms.isNotEmpty() -> "${lang.label} $primaryStyleTerms official song$modSuffix"
            else -> "${lang.label} official music song$modSuffix"
        }
        val ytmQuery = when {
            moodKey != "all" -> "${lang.label} $moodLabel hit songs audio$modSuffix"
            primaryStyleTerms.isNotEmpty() -> "${lang.label} $primaryStyleTerms hit songs$modSuffix"
            else -> "${lang.label} most played hit songs audio$modSuffix"
        }

        val mostViewedYtDef = async {
            try {
                val res = searchYouTube(ytQuery, filter = "videos_most_viewed", bypassCache = bypassCache).results
                onSuccess()
                res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
                emptyList()
            }
        }
        val ytmOrFallbackDef = async {
            try {
                val res = if (source == MusicSearchSource.YTMUSIC) {
                    searchYouTubeMusic(ytmQuery, "songs", bypassCache = bypassCache).results
                } else {
                    searchYouTube("${lang.label} top hit song audio$modSuffix", "videos", bypassCache = bypassCache).results
                }
                onSuccess()
                res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
                emptyList()
            }
        }

        val mostViewedYt = mostViewedYtDef.await()
        val ytmOrFallback = ytmOrFallbackDef.await()
        sortByLanguageAndViews(mostViewedYt + ytmOrFallback, lang)
    }

    private fun dedupePlayableTracks(
        items: List<MusicSearchItem>,
        excludeVideoIds: Set<String> = emptySet(),
        preferSingleTracks: Boolean = false
    ): List<MusicSearchItem> {
        val seen = excludeVideoIds.toMutableSet()
        val unique = mutableListOf<MusicSearchItem>()
        for (item in items) {
            val vid = item.videoId ?: continue
            if (!isValidVideoId(vid)) continue
            if (item.type != MusicItemType.SONG && item.type != MusicItemType.VIDEO) continue
            if (!isAllowedOnHomeFeed(item)) continue
            if (seen.add(vid)) unique.add(item)
        }
        if (!preferSingleTracks || unique.size <= 1) return unique
        return unique
    }

    private fun dedupeCommunityItems(items: List<MusicSearchItem>, maxCount: Int = 180): List<MusicSearchItem> {
        val seen = HashSet<String>()
        val out = mutableListOf<MusicSearchItem>()
        for (item in items) {
            val key = item.playlistId ?: item.browseId ?: item.videoId ?: ""
            if (key.isEmpty() || item.title.isEmpty() || !seen.add(key)) continue
            out.add(item)
            if (out.size >= maxCount) break
        }
        return out
    }

    private fun dedupeFeaturedArtists(items: List<MusicSearchItem>, maxCount: Int = 24): List<MusicSearchItem> {
        val seen = HashSet<String>()
        val out = mutableListOf<MusicSearchItem>()
        for (item in items) {
            if (item.type != MusicItemType.ARTIST) continue
            val key = (item.browseId ?: item.title).trim().lowercase()
            if (key.isEmpty() || item.browseId.isNullOrEmpty() || item.title.isEmpty() || !seen.add(key)) continue
            out.add(item)
        }
        val (withArtwork, withoutArtwork) = out.partition { it.thumbnail.isNotBlank() }
        return (withArtwork + withoutArtwork).take(maxCount)
    }

    suspend fun getMusicRecommendations(
        source: MusicSearchSource,
        page: Int,
        seedVideoId: String? = null,
        seedQuery: String? = null,
        mood: String = "all",
        languages: List<String> = emptyList(),
        tasteProfile: UserTasteProfile? = null,
        bypassCache: Boolean = false
    ): MusicRecommendationsResponse = coroutineScope {
        val safePage = max(0, min(MAX_RECOMMENDATION_PAGES, page))
        val validSeed = seedVideoId?.takeIf(::isValidVideoId).orEmpty()
        val cleanSeedQuery = seedQuery?.trim()?.take(80).orEmpty()
        val moodKey = normalizeMoodKey(mood)
        val moodCfg = HOME_MOOD_CONFIGS[moodKey] ?: HOME_MOOD_CONFIGS.getValue("all")
        val explicitLangs = normalizeSelectedLanguages(languages)
        val effectiveLangs = if (explicitLangs.isNotEmpty()) {
            explicitLangs
        } else {
            normalizeSelectedLanguages(tasteProfile?.topLanguages.orEmpty())
        }
        val langKey = effectiveLangs.joinToString(",") { it.id }
        val tasteKey = tasteProfile?.signature.orEmpty()
        val excludedDisliked = tasteProfile?.dislikedVideoIds.orEmpty()

        val cacheKey = "${source.apiValue}|$moodKey|$langKey|$safePage|$tasteKey|${if (safePage == 0) validSeed else ""}|${if (safePage == 0) cleanSeedQuery.lowercase() else ""}"
        if (!bypassCache) {
            recommendationCache.get(cacheKey)?.let { return@coroutineScope it }
        }

        val successfulSearches = AtomicInteger(0)
        val firstSearchError = AtomicReference<Throwable?>(null)

        suspend fun runSearch(query: String, filterOverride: String? = null): List<MusicSearchItem> {
            return try {
                val res = if (source == MusicSearchSource.YOUTUBE) {
                    searchYouTube(query, filterOverride ?: "videos").results
                } else {
                    searchYouTubeMusic(query, filterOverride ?: "songs").results
                }
                successfulSearches.incrementAndGet()
                res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                firstSearchError.compareAndSet(null, e)
                emptyList()
            }
        }

        val trending: List<MusicSearchItem>
        val recommendations: List<MusicSearchItem>
        var songMixes: List<MusicSearchItem> = emptyList()
        var homeSections: List<MusicHomeShelf> = emptyList()
        val categoryLabel: String

        if (safePage == 0) {
            val leadLangLabel = effectiveLangs.firstOrNull()?.label.orEmpty()
            val secondLangLabel = effectiveLangs.getOrNull(1)?.label ?: leadLangLabel
            val thirdLangLabel = effectiveLangs.getOrNull(2)?.label ?: leadLangLabel
            val primaryStyleTerms = tasteProfile?.topStyles?.firstOrNull()?.searchTerms.orEmpty()
            val mixesSearchQuery = when {
                cleanSeedQuery.isNotEmpty() -> "${if (leadLangLabel.isNotEmpty()) "$leadLangLabel " else ""}$cleanSeedQuery mix songs"
                moodKey != "all" && leadLangLabel.isNotEmpty() -> "$leadLangLabel ${moodCfg.label} hit songs mix"
                leadLangLabel.isNotEmpty() && primaryStyleTerms.isNotEmpty() -> "$leadLangLabel $primaryStyleTerms"
                leadLangLabel.isNotEmpty() -> "$leadLangLabel most played hit songs"
                primaryStyleTerms.isNotEmpty() && moodKey == "all" -> "$primaryStyleTerms mix"
                else -> moodCfg.mixesQuery
            }
            val speedDialQuery = if (leadLangLabel.isNotEmpty()) "$leadLangLabel ${moodCfg.speedDialQuery}" else moodCfg.speedDialQuery
            val listenTogetherQuery = if (secondLangLabel.isNotEmpty()) "$secondLangLabel ${moodCfg.listenTogetherQuery}" else moodCfg.listenTogetherQuery
            val coversQuery = if (thirdLangLabel.isNotEmpty()) "$thirdLangLabel ${moodCfg.coversQuery}" else moodCfg.coversQuery
            val communityQuery = if (leadLangLabel.isNotEmpty()) "$leadLangLabel ${moodCfg.communityQuery}" else moodCfg.communityQuery

            val tasteQueries = if (moodKey == "all") {
                tasteProfile?.personalizedQueries.orEmpty().take(2)
            } else {
                tasteProfile?.topArtists.orEmpty().take(1).map { artist ->
                    "$artist ${moodCfg.label} songs"
                }
            }
            val tasteQueryDeferred = tasteQueries.map { q -> async { runSearch(q) } }

            val perLangDeferred = effectiveLangs.take(8).map { lang ->
                async {
                    if (explicitLangs.isNotEmpty()) {
                        fetchMostViewedForLanguage(
                            lang = lang,
                            moodKey = moodKey,
                            moodLabel = moodCfg.label,
                            source = source,
                            primaryStyleTerms = primaryStyleTerms,
                            onSuccess = { successfulSearches.incrementAndGet() },
                            onError = { e -> firstSearchError.compareAndSet(null, e) }
                        )
                    } else {
                        val q = when {
                            moodKey != "all" -> "${lang.label} ${moodCfg.label} hit songs audio"
                            primaryStyleTerms.isNotEmpty() -> "${lang.label} $primaryStyleTerms"
                            else -> "${lang.label} most played hit songs audio"
                        }
                        sortByLanguageAndViews(runSearch(q), lang)
                    }
                }
            }
            val mixesDef = async { runSearch(mixesSearchQuery) }

            val seedCandidates = buildList {
                if (validSeed.isNotEmpty()) add(validSeed)
                tasteProfile?.seedVideoIds.orEmpty().forEach { id ->
                    if (isValidVideoId(id) && id !in this) add(id)
                }
            }.take(2)

            val seedRelatedDef = async {
                if (seedCandidates.isNotEmpty() && moodKey == "all") {
                    seedCandidates.flatMap { sid ->
                        try {
                            getSongDetails(sid).related
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                } else emptyList()
            }
            val communitySecondaryQuery = buildString {
                if (secondLangLabel.isNotEmpty()) append("$secondLangLabel ")
                append(if (moodKey != "all") "${moodCfg.label} " else "trending ")
                append("music playlists")
            }.trim()
            val communityTertiaryQuery = "${moodCfg.communityQuery} official curated playlists"
            val communityQuaternaryQuery = buildString {
                if (leadLangLabel.isNotEmpty()) append("$leadLangLabel ")
                append(if (moodKey != "all") "${moodCfg.label} " else "popular ")
                append("best playlists")
            }.trim()
            val communityQuinaryQuery = buildString {
                if (leadLangLabel.isNotEmpty()) append("$leadLangLabel ")
                if (moodKey != "all") append("${moodCfg.label} ") else append("top ")
                append("official playlists")
            }.trim()

            val speedDialDef = async { runSearch(speedDialQuery) }
            val listenTogetherDef = async { runSearch(listenTogetherQuery) }
            val coversDef = async { runSearch(coversQuery) }
            val communityDef = async { runSearch(communityQuery, "playlists") }
            val communitySecondaryDef = async { runSearch(communitySecondaryQuery, "playlists") }
            val communityTertiaryDef = async { runSearch(communityTertiaryQuery, "playlists") }
            val communityQuaternaryDef = async { runSearch(communityQuaternaryQuery, "playlists") }
            val communityQuinaryDef = async { runSearch(communityQuinaryQuery, "playlists") }

            val tasteBatches = tasteQueryDeferred.awaitAll()
            val langBatches = perLangDeferred.awaitAll()
            val mixesRaw = mixesDef.await()
            val seedRelatedRaw = seedRelatedDef.await()
            val speedDialRaw = speedDialDef.await()
            val listenTogetherRaw = listenTogetherDef.await()
            val coversRaw = coversDef.await()
            val communityRaw = communityDef.await() +
                communitySecondaryDef.await() +
                communityTertiaryDef.await() +
                communityQuaternaryDef.await() +
                communityQuinaryDef.await()

            val searchError = firstSearchError.get()
            if (successfulSearches.get() == 0 && seedRelatedRaw.isEmpty() && searchError != null) {
                throw searchError
            }

            val usedIds = HashSet<String>(excludedDisliked)
            val interleavedTaste = interleaveGroups(tasteBatches)
            val interleavedLang = interleaveGroups(langBatches)
            val primaryMixPool = if (explicitLangs.isNotEmpty() && interleavedLang.isNotEmpty()) {
                interleavedLang + interleavedTaste + mixesRaw + seedRelatedRaw
            } else {
                prioritizeItemsByLanguage(seedRelatedRaw + interleavedTaste + mixesRaw, effectiveLangs) + interleavedLang
            }

            val preferSingles = moodKey != "podcasts"
            val dedupedMixCandidates = dedupePlayableTracks(
                primaryMixPool,
                usedIds,
                preferSingleTracks = preferSingles
            )
            songMixes = UserTasteAnalyzer.rankAndDiversify(dedupedMixCandidates, tasteProfile)
                .take(if (effectiveLangs.isNotEmpty() || tasteProfile?.hasPersonalization == true) 12 else 8)
            songMixes.mapNotNullTo(usedIds) { it.videoId }

            val speedDialPool = if (explicitLangs.isNotEmpty()) {
                interleavedLang + speedDialRaw + interleavedTaste
            } else {
                prioritizeItemsByLanguage(speedDialRaw + interleavedTaste + interleavedLang, effectiveLangs)
            }
            val speedDial = UserTasteAnalyzer.rankAndDiversify(
                dedupePlayableTracks(
                    speedDialPool,
                    usedIds,
                    preferSingleTracks = preferSingles
                ),
                tasteProfile
            ).take(30)
            speedDial.mapNotNullTo(usedIds) { it.videoId }

            val listenTogether = UserTasteAnalyzer.rankAndDiversify(
                dedupePlayableTracks(
                    prioritizeItemsByLanguage(listenTogetherRaw + interleavedLang, effectiveLangs),
                    usedIds,
                    preferSingleTracks = preferSingles
                ),
                tasteProfile
            ).take(30)
            listenTogether.mapNotNullTo(usedIds) { it.videoId }

            val coversAndRemixes = UserTasteAnalyzer.rankAndDiversify(
                dedupePlayableTracks(
                    prioritizeItemsByLanguage(coversRaw + interleavedLang, effectiveLangs),
                    usedIds,
                    preferSingleTracks = preferSingles
                ),
                tasteProfile
            ).take(30)
            coversAndRemixes.mapNotNullTo(usedIds) { it.videoId }

            var fromCommunity = dedupeCommunityItems(
                prioritizeItemsByLanguage(communityRaw, effectiveLangs),
                180
            ).sortedByDescending { PlaylistRelevanceFilter.scorePlaylistAuthority(it) }
            if (fromCommunity.isEmpty()) {
                fromCommunity = UserTasteAnalyzer.rankAndDiversify(
                    dedupePlayableTracks(
                        prioritizeItemsByLanguage(listenTogetherRaw + mixesRaw, effectiveLangs),
                        usedIds,
                        preferSingleTracks = preferSingles
                    ),
                    tasteProfile
                ).take(24)
            }

            homeSections = listOf(
                MusicHomeShelf(MusicHomeShelfId.SPEED_DIAL, "Speed dial", speedDial),
                MusicHomeShelf(MusicHomeShelfId.LISTEN_TOGETHER, "Listen together", listenTogether),
                MusicHomeShelf(MusicHomeShelfId.COVERS_REMIXES, "Covers and remixes", coversAndRemixes),
                MusicHomeShelf(MusicHomeShelfId.FROM_COMMUNITY, "From the community", fromCommunity)
            ).filter { it.items.isNotEmpty() }

            trending = speedDial
            recommendations = songMixes
            categoryLabel = when {
                explicitLangs.isNotEmpty() && moodKey == "all" ->
                    "Most Played · ${explicitLangs.joinToString(" & ") { it.label }}"
                explicitLangs.isNotEmpty() ->
                    "${moodCfg.label} · Most Played ${explicitLangs.joinToString(" & ") { it.label }}"
                tasteProfile?.summarySubtitle != null && moodKey == "all" -> tasteProfile.summarySubtitle
                effectiveLangs.isNotEmpty() -> "Top ${effectiveLangs.joinToString(" & ") { it.label }} mixes"
                moodKey != "all" -> "${moodCfg.label} mixes"
                validSeed.isNotEmpty() && seedRelatedRaw.isNotEmpty() -> "Inspired by Your Listening"
                cleanSeedQuery.isNotEmpty() -> "Because You Explored \"$cleanSeedQuery\""
                else -> "Song mixes"
            }
        } else {
            val feedIdx = safePage % RECOMMENDATION_DISCOVERY_FEEDS.size
            val cycleIdx = safePage / RECOMMENDATION_DISCOVERY_FEEDS.size
            val modifier = RECOMMENDATION_CYCLE_MODIFIERS[cycleIdx % RECOMMENDATION_CYCLE_MODIFIERS.size]
            val feed = RECOMMENDATION_DISCOVERY_FEEDS[feedIdx]
            val activeLang = if (effectiveLangs.isNotEmpty()) effectiveLangs[safePage % effectiveLangs.size] else null
            val langPrefix = activeLang?.label.orEmpty()
            val prefix = if (langPrefix.isNotEmpty()) "$langPrefix " else ""
            val tasteQueries = tasteProfile?.personalizedQueries.orEmpty()
            val useTasteQuery = moodKey == "all" && tasteQueries.isNotEmpty() && (safePage % 2 == 1) && explicitLangs.isEmpty()

            val raw = if (explicitLangs.isNotEmpty() && activeLang != null) {
                val styleSuffix = if (moodKey != "all") moodCfg.label else feed.ytmQuery.substringBefore(" ")
                val ytRes = try {
                    searchYouTube(
                        "$langPrefix $styleSuffix official music song ${modifier.ifEmpty { "" }}".trim(),
                        filter = "videos_most_viewed"
                    ).results.also { successfulSearches.incrementAndGet() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    firstSearchError.compareAndSet(null, e)
                    emptyList()
                }
                val ytmRes = if (source == MusicSearchSource.YTMUSIC) {
                    runSearch("$langPrefix ${feed.ytmQuery} $modifier".trim())
                } else emptyList()
                sortByLanguageAndViews(ytRes + ytmRes, activeLang)
            } else {
                val baseQuery = when {
                    useTasteQuery -> tasteQueries[(safePage / 2) % tasteQueries.size]
                    moodKey != "all" -> "$prefix${moodCfg.mixesQuery} ${feed.ytmQuery.substringBefore(" ")}"
                    source == MusicSearchSource.YOUTUBE -> "$prefix${feed.ytQuery}"
                    else -> "$prefix${feed.ytmQuery}"
                }
                val query = if (modifier.isNotEmpty()) "$baseQuery $modifier" else baseQuery
                runSearch(query)
            }

            val searchError = firstSearchError.get()
            if (successfulSearches.get() == 0 && searchError != null) {
                throw searchError
            }
            recommendations = UserTasteAnalyzer.rankAndDiversify(
                dedupePlayableTracks(
                    prioritizeItemsByLanguage(raw, effectiveLangs),
                    excludeVideoIds = excludedDisliked
                ),
                tasteProfile
            ).take(18)
            trending = emptyList()
            categoryLabel = when {
                explicitLangs.isNotEmpty() && langPrefix.isNotEmpty() -> "$langPrefix Most Viewed · ${feed.label}"
                useTasteQuery && tasteProfile?.summarySubtitle != null -> tasteProfile.summarySubtitle
                langPrefix.isNotEmpty() -> "$langPrefix · ${feed.label}"
                modifier.isNotEmpty() -> "${feed.label} · ${modifier.replaceFirstChar { it.uppercase() }}"
                else -> feed.label
            }
        }

        val hasMore = safePage < MAX_RECOMMENDATION_PAGES
        val payload = MusicRecommendationsResponse(
            source = source,
            page = safePage,
            hasMore = hasMore,
            nextPage = if (hasMore) safePage + 1 else null,
            categoryLabel = categoryLabel,
            mood = moodCfg.label,
            languages = effectiveLangs.map { it.id },
            songMixes = songMixes,
            homeSections = homeSections,
            trending = trending,
            recommendations = recommendations
        )
        recommendationCache.put(cacheKey, payload)
        payload
    }

    // -------------------------------------------------------------------------
    // 12. Rich Home Discovery Feed
    // -------------------------------------------------------------------------
    suspend fun getMusicDiscoveryFeed(
        source: MusicSearchSource,
        page: Int = 0,
        seedVideoId: String? = null,
        seedQuery: String? = null,
        mood: String = "all",
        languages: List<String> = emptyList(),
        tasteProfile: UserTasteProfile? = null,
        bypassCache: Boolean = false
    ): MusicDiscoverResponse = coroutineScope {
        val safePage = max(0, min(MAX_RECOMMENDATION_PAGES, page))
        val moodKey = normalizeMoodKey(mood)
        val moodCfg = HOME_MOOD_CONFIGS[moodKey] ?: HOME_MOOD_CONFIGS.getValue("all")
        val explicitLangs = normalizeSelectedLanguages(languages)
        val selectedLangs = if (explicitLangs.isNotEmpty()) {
            explicitLangs
        } else {
            normalizeSelectedLanguages(tasteProfile?.topLanguages.orEmpty())
        }
        val langKey = selectedLangs.joinToString(",") { it.id }
        val tasteKey = tasteProfile?.signature.orEmpty()
        val validSeed = seedVideoId?.takeIf(::isValidVideoId).orEmpty()
        val cleanSeedQuery = seedQuery?.trim()?.take(80).orEmpty()

        val cacheKey = "${source.apiValue}|$moodKey|$langKey|$safePage|$tasteKey|${if (safePage == 0) validSeed else ""}|${if (safePage == 0) cleanSeedQuery.lowercase() else ""}"
        if (!bypassCache) {
            discoverCache.get(cacheKey)?.let { return@coroutineScope it }
        }

        val leadLangName = selectedLangs.firstOrNull()?.label.orEmpty()
        val primaryStyleLabel = tasteProfile?.topStyles?.firstOrNull()?.label.orEmpty()
        val artistSearchQuery = when {
            leadLangName.isNotEmpty() -> "$leadLangName ${if (moodKey != "all") moodCfg.label else primaryStyleLabel.ifEmpty { "popular" }} music artists"
            moodKey != "all" -> "${moodCfg.label} music artists"
            primaryStyleLabel.isNotEmpty() -> "$primaryStyleLabel music artists"
            else -> "popular music artists singers"
        }

        val recsDef = async {
            getMusicRecommendations(
                source = source,
                page = safePage,
                seedVideoId = validSeed.ifEmpty { null },
                seedQuery = cleanSeedQuery.ifEmpty { null },
                mood = moodKey,
                languages = languages,
                tasteProfile = tasteProfile,
                bypassCache = bypassCache
            )
        }
        val artistsDef = async {
            if (safePage == 0) {
                runCatching { searchYouTubeMusic(artistSearchQuery, "artists").results }.getOrDefault(emptyList())
            } else emptyList()
        }

        val baseRecs = recsDef.await()
        val artistResults = artistsDef.await()

        var spotlight: MusicDiscoverSpotlight? = null
        var quickPicks: List<MusicSearchItem> = emptyList()
        var featuredArtists: List<MusicSearchItem> = emptyList()

        if (safePage == 0) {
            val mixPool = baseRecs.songMixes.ifEmpty { baseRecs.recommendations }
            val speedDialItems = baseRecs.homeSections
                .firstOrNull { it.id == MusicHomeShelfId.SPEED_DIAL }?.items
                ?: baseRecs.trending
            val spotlightPool = mixPool + speedDialItems

            fun isCleanSingleTrack(item: MusicSearchItem): Boolean {
                val secs = item.durationSeconds?.takeIf { it > 0 } ?: parseDurationToSeconds(item.duration) ?: 0
                val reasonableLen = secs == 0 || secs in 90..MAX_HOME_AUDIO_DURATION_SECONDS
                return !item.videoId.isNullOrEmpty() && reasonableLen && isAllowedOnHomeFeed(item)
            }

            val candidate = spotlightPool.firstOrNull { isCleanSingleTrack(it) && !it.artists.firstOrNull()?.browseId.isNullOrEmpty() }
                ?: spotlightPool.firstOrNull { isCleanSingleTrack(it) }
                ?: mixPool.firstOrNull { isAllowedOnHomeFeed(it) }
                ?: speedDialItems.firstOrNull { isAllowedOnHomeFeed(it) }

            if (candidate != null) {
                val artistLine = candidate.artists.displayNames(candidate.subtitle.ifEmpty { "Featured mix" })
                val eyebrow = when {
                    selectedLangs.isNotEmpty() -> "${selectedLangs.joinToString(" · ") { it.label }} Spotlight"
                    moodKey != "all" -> "${moodCfg.label} Spotlight"
                    else -> "Featured Spotlight"
                }
                spotlight = MusicDiscoverSpotlight(
                    eyebrow = eyebrow,
                    headline = candidate.title,
                    description = "$artistLine · ${SPOTLIGHT_DESCRIPTIONS[moodKey] ?: SPOTLIGHT_DESCRIPTIONS.getValue("all")}",
                    track = candidate,
                    moodLabel = moodCfg.label
                )
            }

            quickPicks = dedupePlayableTracks(mixPool + speedDialItems).take(6)

            val artistCandidates = artistResults.toMutableList()
            val artistThumbById = artistResults.mapNotNull { art ->
                val bid = art.browseId?.lowercase()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val thumb = art.thumbnail.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                bid to thumb
            }.toMap()
            val existingIds = artistCandidates.mapNotNull { it.browseId?.lowercase() }.toMutableSet()
            for (item in mixPool + speedDialItems) {
                for (art in item.artists) {
                    val bid = art.browseId ?: continue
                    if (art.name.isBlank() || !existingIds.add(bid.lowercase())) continue
                    artistCandidates.add(
                        MusicSearchItem(
                            type = MusicItemType.ARTIST,
                            browseId = bid,
                            title = art.name,
                            subtitle = "Artist",
                            artists = listOf(MusicArtistRef(art.name, bid)),
                            thumbnail = artistThumbById[bid.lowercase()] ?: item.thumbnail
                        )
                    )
                }
            }
            featuredArtists = dedupeFeaturedArtists(artistCandidates, 24)
        }

        val payload = MusicDiscoverResponse(
            source = baseRecs.source,
            page = baseRecs.page,
            hasMore = baseRecs.hasMore,
            nextPage = baseRecs.nextPage,
            categoryLabel = baseRecs.categoryLabel,
            mood = baseRecs.mood,
            languages = baseRecs.languages,
            songMixes = baseRecs.songMixes,
            homeSections = baseRecs.homeSections,
            trending = baseRecs.trending,
            recommendations = baseRecs.recommendations,
            generatedAt = System.currentTimeMillis(),
            spotlight = spotlight,
            quickPicks = quickPicks,
            featuredArtists = featuredArtists
        )
        discoverCache.put(cacheKey, payload)
        payload
    }

    /**
     * Loads the home discovery feed strictly section-by-section from top to bottom:
     * 1. Song Mixes -> 2. Artists to explore -> 3..6. Category Shelves one-by-one -> 7. Featured Spotlight.
     * Avoids firing 10+ concurrent requests on startup to keep memory, CPU, and network stable on all devices.
     */
    suspend fun loadMusicDiscoveryFeedProgressive(
        source: MusicSearchSource,
        seedVideoId: String? = null,
        seedQuery: String? = null,
        mood: String = "all",
        languages: List<String> = emptyList(),
        tasteProfile: UserTasteProfile? = null,
        bypassCache: Boolean = false,
        refreshIteration: Int = 0,
        excludeVideoIds: Set<String> = emptySet(),
        excludeArtistIds: Set<String> = emptySet(),
        onSection: suspend (MusicDiscoverSectionChunk) -> Unit
    ) {
        val moodKey = normalizeMoodKey(mood)
        val moodCfg = HOME_MOOD_CONFIGS[moodKey] ?: HOME_MOOD_CONFIGS.getValue("all")
        val explicitLangs = normalizeSelectedLanguages(languages)
        val effectiveLangs = if (explicitLangs.isNotEmpty()) {
            explicitLangs
        } else {
            normalizeSelectedLanguages(tasteProfile?.topLanguages.orEmpty())
        }
        val langKey = effectiveLangs.joinToString(",") { it.id }
        val tasteKey = tasteProfile?.signature.orEmpty()
        val excludedDisliked = tasteProfile?.dislikedVideoIds.orEmpty()
        val validSeed = seedVideoId?.takeIf(::isValidVideoId).orEmpty()
        val cleanSeedQuery = seedQuery?.trim()?.take(80).orEmpty()

        val cacheKey = "${source.apiValue}|$moodKey|$langKey|0|$tasteKey|$validSeed|${cleanSeedQuery.lowercase()}"
        if (!bypassCache && refreshIteration == 0) {
            discoverCache.get(cacheKey)?.let { cached ->
                onSection(MusicDiscoverSectionChunk.CachedFull(cached))
                return
            }
        }

        val successfulSearches = AtomicInteger(0)
        val firstSearchError = AtomicReference<Throwable?>(null)
        val safeRefreshCycle = max(0, refreshIteration)
        val trackMod = if (safeRefreshCycle > 0) {
            HOME_REFRESH_TRACK_MODIFIERS[safeRefreshCycle % HOME_REFRESH_TRACK_MODIFIERS.size]
        } else ""
        fun withRefreshMod(baseQuery: String, offset: Int): String {
            if (safeRefreshCycle <= 0) return baseQuery
            val mod = HOME_REFRESH_TRACK_MODIFIERS[(safeRefreshCycle + offset) % HOME_REFRESH_TRACK_MODIFIERS.size]
            return if (mod.isNotBlank()) "$baseQuery $mod" else baseQuery
        }

        suspend fun runSafeSearch(query: String, filterOverride: String? = null): List<MusicSearchItem> {
            return try {
                val res = if (source == MusicSearchSource.YOUTUBE) {
                    searchYouTube(query, filterOverride ?: "videos", bypassCache = bypassCache).results
                } else {
                    searchYouTubeMusic(query, filterOverride ?: "songs", bypassCache = bypassCache).results
                }
                successfulSearches.incrementAndGet()
                res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                firstSearchError.compareAndSet(null, e)
                emptyList()
            }
        }

        suspend fun runExpandedSearch(
            query: String,
            filterOverride: String? = null,
            targetCount: Int = 30,
            maxPages: Int = 2
        ): List<MusicSearchItem> {
            return try {
                if (source == MusicSearchSource.YOUTUBE) {
                    val res = searchYouTube(query, filterOverride ?: "videos", bypassCache = bypassCache).results
                    successfulSearches.incrementAndGet()
                    res
                } else {
                    val effectiveFilter = filterOverride ?: "songs"
                    val first = searchYouTubeMusic(query, effectiveFilter, bypassCache = bypassCache)
                    successfulSearches.incrementAndGet()
                    val collected = first.results.toMutableList()
                    var token = first.continuationToken
                    var pagesFetched = 1
                    while (collected.size < targetCount && !token.isNullOrBlank() && pagesFetched < maxPages) {
                        val moreResp = try {
                            searchYouTubeMusicMore(query, effectiveFilter, token)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        } ?: break
                        if (moreResp.results.isEmpty()) break
                        collected.addAll(moreResp.results)
                        token = moreResp.continuationToken
                        pagesFetched++
                    }
                    collected
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                firstSearchError.compareAndSet(null, e)
                emptyList()
            }
        }

        val leadLangLabel = effectiveLangs.firstOrNull()?.label.orEmpty()
        val secondLangLabel = effectiveLangs.getOrNull(1)?.label ?: leadLangLabel
        val thirdLangLabel = effectiveLangs.getOrNull(2)?.label ?: leadLangLabel
        val primaryStyle = tasteProfile?.topStyles?.firstOrNull()
        val primaryStyleTerms = primaryStyle?.searchTerms.orEmpty()
        val preferSingles = moodKey != "podcasts"
        val usedIds = HashSet<String>(excludedDisliked)
        val softExcludeIds = excludeVideoIds.filter { it.isNotBlank() }.toSet()

        fun selectSectionTracks(
            candidates: List<MusicSearchItem>,
            targetCount: Int,
            minFreshBeforeFallback: Int = minOf(4, targetCount)
        ): List<MusicSearchItem> {
            val ranked = UserTasteAnalyzer.rankAndDiversify(
                dedupePlayableTracks(
                    candidates,
                    usedIds,
                    preferSingleTracks = preferSingles
                ),
                tasteProfile
            )
            if (softExcludeIds.isEmpty()) return ranked.take(targetCount)
            val freshOnly = ranked.filter { it.videoId !in softExcludeIds }
            if (freshOnly.size >= minFreshBeforeFallback) {
                return freshOnly.take(targetCount)
            }
            val remaining = ranked.filter { it.videoId in softExcludeIds }
            return (freshOnly + remaining).take(targetCount)
        }

        // Stage 1: Song Mixes (top playable section first — prioritizes most-viewed/played songs for ALL selected languages)
        val baseMixesQuery = when {
            cleanSeedQuery.isNotEmpty() -> "${if (leadLangLabel.isNotEmpty()) "$leadLangLabel " else ""}$cleanSeedQuery mix songs"
            moodKey != "all" && leadLangLabel.isNotEmpty() -> "$leadLangLabel ${moodCfg.label} hit songs mix"
            leadLangLabel.isNotEmpty() && primaryStyleTerms.isNotEmpty() -> "$leadLangLabel $primaryStyleTerms"
            leadLangLabel.isNotEmpty() -> "$leadLangLabel most played hit songs"
            primaryStyleTerms.isNotEmpty() && moodKey == "all" -> "$primaryStyleTerms mix"
            else -> moodCfg.mixesQuery
        }
        val mixesSearchQuery = withRefreshMod(baseMixesQuery, offset = 0)

        // 1A. Real related songs from the user's most-listened / liked seed tracks (when in All mood and no explicit language filter)
        val seedCandidates = buildList {
            if (validSeed.isNotEmpty()) add(validSeed)
            tasteProfile?.seedVideoIds.orEmpty().forEach { id ->
                if (isValidVideoId(id) && id !in this) add(id)
            }
        }.let { list ->
            if (safeRefreshCycle > 0 && list.size > 1) {
                val shift = safeRefreshCycle % list.size
                list.drop(shift) + list.take(shift)
            } else {
                list
            }
        }.take(2)

        val seedRelatedRaw = mutableListOf<MusicSearchItem>()
        if (seedCandidates.isNotEmpty() && moodKey == "all") {
            for (sid in seedCandidates) {
                kotlinx.coroutines.yield()
                try {
                    seedRelatedRaw.addAll(getSongDetails(sid).related)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }

        // 1B. Personalized taste searches
        val allTasteQueries = if (moodKey == "all") {
            tasteProfile?.personalizedQueries.orEmpty()
        } else {
            tasteProfile?.topArtists.orEmpty().map { artist ->
                "$artist ${moodCfg.label} songs"
            }
        }
        val tasteQueries = if (allTasteQueries.isNotEmpty() && safeRefreshCycle > 0) {
            val shift = safeRefreshCycle % allTasteQueries.size
            (allTasteQueries.drop(shift) + allTasteQueries.take(shift)).take(2).mapIndexed { idx, q ->
                withRefreshMod(q, offset = idx + 1)
            }
        } else {
            allTasteQueries.take(2)
        }
        val tasteBatches = mutableListOf<List<MusicSearchItem>>()
        for (q in tasteQueries) {
            kotlinx.coroutines.yield()
            tasteBatches.add(runSafeSearch(q))
        }

        // 1C. Per-language most-viewed & most-played tracks for EVERY selected language
        val langBatches = if (effectiveLangs.isNotEmpty()) {
            coroutineScope {
                effectiveLangs.take(8).mapIndexed { idx, lang ->
                    async {
                        if (explicitLangs.isNotEmpty()) {
                            fetchMostViewedForLanguage(
                                lang = lang,
                                moodKey = moodKey,
                                moodLabel = moodCfg.label,
                                source = source,
                                primaryStyleTerms = primaryStyleTerms,
                                bypassCache = bypassCache,
                                queryModifier = if (safeRefreshCycle > 0) {
                                    HOME_REFRESH_TRACK_MODIFIERS[(safeRefreshCycle + idx) % HOME_REFRESH_TRACK_MODIFIERS.size]
                                } else "",
                                onSuccess = { successfulSearches.incrementAndGet() },
                                onError = { e -> firstSearchError.compareAndSet(null, e) }
                            )
                        } else {
                            val baseQ = when {
                                moodKey != "all" -> "${lang.label} ${moodCfg.label} hit songs audio"
                                primaryStyleTerms.isNotEmpty() -> "${lang.label} $primaryStyleTerms"
                                else -> "${lang.label} most played hit songs audio"
                            }
                            sortByLanguageAndViews(
                                runSafeSearch(withRefreshMod(baseQ, offset = idx)),
                                lang
                            )
                        }
                    }
                }.awaitAll()
            }
        } else emptyList()

        kotlinx.coroutines.yield()
        val mixesRaw = if (explicitLangs.isNotEmpty() && langBatches.any { it.isNotEmpty() } && safeRefreshCycle == 0) {
            emptyList()
        } else {
            runSafeSearch(mixesSearchQuery)
        }

        val searchError = firstSearchError.get()
        if (successfulSearches.get() == 0 && seedRelatedRaw.isEmpty() && searchError != null) {
            throw searchError
        }

        val interleavedTaste = interleaveGroups(tasteBatches)
        val interleavedLang = interleaveGroups(langBatches)
        val orderedMixCandidates = if (explicitLangs.isNotEmpty() && interleavedLang.isNotEmpty()) {
            if (safeRefreshCycle > 0) {
                mixesRaw + interleavedLang + interleavedTaste + seedRelatedRaw
            } else {
                interleavedLang + interleavedTaste + mixesRaw + seedRelatedRaw
            }
        } else {
            prioritizeItemsByLanguage(
                if (safeRefreshCycle > 0) mixesRaw + interleavedTaste + seedRelatedRaw else seedRelatedRaw + interleavedTaste + mixesRaw,
                effectiveLangs
            ) + interleavedLang
        }
        val mixesTargetCount = if (effectiveLangs.isNotEmpty() || tasteProfile?.hasPersonalization == true) 12 else 8
        val songMixes = selectSectionTracks(orderedMixCandidates, mixesTargetCount)
        songMixes.mapNotNullTo(usedIds) { it.videoId }

        val initialNextPage = if (safeRefreshCycle > 0) {
            1 + (safeRefreshCycle % RECOMMENDATION_DISCOVERY_FEEDS.size)
        } else 1

        onSection(
            MusicDiscoverSectionChunk.SongMixesReady(
                songMixes = songMixes,
                nextPage = initialNextPage,
                hasMore = true,
                nextLoadingLabel = "Loading Artists to explore..."
            )
        )

        // Stage 2: Artists to explore (aligned with user's selected languages, style, and top tracks)
        kotlinx.coroutines.yield()
        val primaryStyleLabel = primaryStyle?.label.orEmpty()
        val artistAdj = HOME_REFRESH_ARTIST_MODIFIERS[safeRefreshCycle % HOME_REFRESH_ARTIST_MODIFIERS.size]
        val artistSearchQuery = when {
            leadLangLabel.isNotEmpty() -> "$leadLangLabel ${if (moodKey != "all") moodCfg.label else primaryStyleLabel.ifEmpty { artistAdj }} music artists"
            moodKey != "all" -> "$artistAdj ${moodCfg.label} music artists"
            primaryStyleLabel.isNotEmpty() -> "$artistAdj $primaryStyleLabel music artists"
            else -> "$artistAdj music artists singers"
        }
        val artistResults = try {
            searchYouTubeMusic(artistSearchQuery, "artists", bypassCache = bypassCache).results
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }

        val artistThumbById = artistResults.mapNotNull { art ->
            val bid = art.browseId?.lowercase()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val thumb = art.thumbnail.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            bid to thumb
        }.toMap()
        val artistCandidates = mutableListOf<MusicSearchItem>()
        val existingArtistIds = HashSet<String>()
        for (item in songMixes) {
            for (art in item.artists) {
                val bid = art.browseId ?: continue
                if (art.name.isBlank() || !existingArtistIds.add(bid.lowercase())) continue
                if (tasteProfile?.dislikedArtists?.contains(art.name.lowercase()) == true) continue
                artistCandidates.add(
                    MusicSearchItem(
                        type = MusicItemType.ARTIST,
                        browseId = bid,
                        title = art.name,
                        subtitle = "Artist",
                        artists = listOf(MusicArtistRef(art.name, bid)),
                        thumbnail = artistThumbById[bid.lowercase()] ?: item.thumbnail
                    )
                )
            }
        }
        for (artist in artistResults) {
            val bid = artist.browseId ?: continue
            if (tasteProfile?.dislikedArtists?.contains(artist.title.lowercase()) == true) continue
            if (existingArtistIds.add(bid.lowercase())) {
                artistCandidates.add(artist)
            }
        }
        val lowerExcludedArtists = excludeArtistIds.map { it.lowercase() }.toSet()
        val prioritizedArtists = if (lowerExcludedArtists.isNotEmpty()) {
            val (freshArtists, seenArtists) = artistCandidates.partition {
                (it.browseId ?: it.title).lowercase() !in lowerExcludedArtists
            }
            if (freshArtists.size >= 4) freshArtists else freshArtists + seenArtists
        } else {
            artistCandidates
        }
        val featuredArtists = dedupeFeaturedArtists(prioritizedArtists, 24)
        onSection(
            MusicDiscoverSectionChunk.FeaturedArtistsReady(
                featuredArtists = featuredArtists,
                nextLoadingLabel = "Loading Speed dial..."
            )
        )

        // Stage 3..6: Home Category Shelves one-by-one from top to bottom
        val loadedShelves = mutableListOf<MusicHomeShelf>()
        var speedDialItems: List<MusicSearchItem> = emptyList()
        var listenTogetherRaw: List<MusicSearchItem> = emptyList()

        // Stage 3: Speed dial (continues with next highest-viewed tracks across all selected languages)
        kotlinx.coroutines.yield()
        val baseSpeedDialQuery = when {
            leadLangLabel.isNotEmpty() && primaryStyleTerms.isNotEmpty() && moodKey == "all" ->
                "$leadLangLabel $primaryStyleTerms hits"
            leadLangLabel.isNotEmpty() -> "$leadLangLabel ${moodCfg.speedDialQuery}"
            else -> moodCfg.speedDialQuery
        }
        val speedDialQuery = withRefreshMod(baseSpeedDialQuery, offset = 1)
        val speedDialRaw = runExpandedSearch(speedDialQuery, targetCount = 30)
        val speedDialPool = if (explicitLangs.isNotEmpty() && interleavedLang.isNotEmpty()) {
            if (safeRefreshCycle > 0) speedDialRaw + interleavedLang + interleavedTaste else interleavedLang + speedDialRaw + interleavedTaste
        } else {
            prioritizeItemsByLanguage(speedDialRaw + interleavedTaste + interleavedLang, effectiveLangs)
        }
        speedDialItems = selectSectionTracks(speedDialPool, 30)
        speedDialItems.mapNotNullTo(usedIds) { it.videoId }
        if (speedDialItems.isNotEmpty()) {
            val shelf = MusicHomeShelf(MusicHomeShelfId.SPEED_DIAL, "Speed dial", speedDialItems)
            loadedShelves.add(shelf)
            onSection(MusicDiscoverSectionChunk.HomeShelfReady(shelf, "Loading Listen together..."))
        }

        // Stage 4: Listen together
        kotlinx.coroutines.yield()
        val baseListenTogetherQuery = if (secondLangLabel.isNotEmpty()) "$secondLangLabel ${moodCfg.listenTogetherQuery}" else moodCfg.listenTogetherQuery
        val listenTogetherQuery = withRefreshMod(baseListenTogetherQuery, offset = 2)
        listenTogetherRaw = runExpandedSearch(listenTogetherQuery, targetCount = 30)
        val listenTogether = selectSectionTracks(
            prioritizeItemsByLanguage(listenTogetherRaw + interleavedLang, effectiveLangs),
            30
        )
        listenTogether.mapNotNullTo(usedIds) { it.videoId }
        if (listenTogether.isNotEmpty()) {
            val shelf = MusicHomeShelf(MusicHomeShelfId.LISTEN_TOGETHER, "Listen together", listenTogether)
            loadedShelves.add(shelf)
            onSection(MusicDiscoverSectionChunk.HomeShelfReady(shelf, "Loading Covers and remixes..."))
        }

        // Stage 5: Covers and remixes
        kotlinx.coroutines.yield()
        val baseCoversQuery = if (thirdLangLabel.isNotEmpty()) "$thirdLangLabel ${moodCfg.coversQuery}" else moodCfg.coversQuery
        val coversQuery = withRefreshMod(baseCoversQuery, offset = 3)
        val coversRaw = runExpandedSearch(coversQuery, targetCount = 30)
        val coversAndRemixes = selectSectionTracks(
            prioritizeItemsByLanguage(coversRaw + interleavedLang, effectiveLangs),
            30
        )
        coversAndRemixes.mapNotNullTo(usedIds) { it.videoId }
        if (coversAndRemixes.isNotEmpty()) {
            val shelf = MusicHomeShelf(MusicHomeShelfId.COVERS_REMIXES, "Covers and remixes", coversAndRemixes)
            loadedShelves.add(shelf)
            onSection(MusicDiscoverSectionChunk.HomeShelfReady(shelf, "Loading From the community..."))
        }

        // Stage 6: From the community (fetches 5 expanded multi-page playlist batches for deep horizontal scrolling across 3 rows)
        kotlinx.coroutines.yield()
        val communityMod = if (safeRefreshCycle > 0) {
            HOME_REFRESH_COMMUNITY_MODIFIERS[safeRefreshCycle % HOME_REFRESH_COMMUNITY_MODIFIERS.size]
        } else ""
        val communityMod2 = HOME_REFRESH_COMMUNITY_MODIFIERS[(safeRefreshCycle + 2) % HOME_REFRESH_COMMUNITY_MODIFIERS.size]
        val baseCommunityQuery = if (leadLangLabel.isNotEmpty()) "$leadLangLabel ${moodCfg.communityQuery}" else moodCfg.communityQuery
        val communityQuery = if (communityMod.isNotBlank()) "$baseCommunityQuery $communityMod" else baseCommunityQuery
        val communityQuery2 = buildString {
            if (secondLangLabel.isNotEmpty()) append("$secondLangLabel ")
            append(if (moodKey != "all") "${moodCfg.label} " else "trending ")
            append("music playlists")
            if (communityMod2.isNotBlank()) append(" $communityMod2")
        }.trim()
        val communityQuery3 = "${moodCfg.communityQuery} official curated playlists"
        val communityQuery4 = buildString {
            if (leadLangLabel.isNotEmpty()) append("$leadLangLabel ")
            append(if (moodKey != "all") "${moodCfg.label} " else "popular ")
            append("best playlists")
        }.trim()
        val communityQuery5 = buildString {
            if (leadLangLabel.isNotEmpty()) append("$leadLangLabel ")
            if (moodKey != "all") append("${moodCfg.label} ") else append("top ")
            append("official playlists")
        }.trim()
        val communityRaw = coroutineScope {
            val batch1 = async { runExpandedSearch(communityQuery, "playlists", targetCount = 60, maxPages = 3) }
            val batch2 = async { runExpandedSearch(communityQuery2, "playlists", targetCount = 54, maxPages = 3) }
            val batch3 = async { runExpandedSearch(communityQuery3, "playlists", targetCount = 48, maxPages = 3) }
            val batch4 = async { runExpandedSearch(communityQuery4, "playlists", targetCount = 48, maxPages = 3) }
            val batch5 = async { runExpandedSearch(communityQuery5, "playlists", targetCount = 48, maxPages = 3) }
            batch1.await() + batch2.await() + batch3.await() + batch4.await() + batch5.await()
        }
        val orderedCommunity = prioritizeItemsByLanguage(communityRaw, effectiveLangs)
        var fromCommunity = (if (softExcludeIds.isNotEmpty()) {
            val freshCommunity = dedupeCommunityItems(
                orderedCommunity.filter { (it.playlistId ?: it.browseId ?: it.videoId) !in softExcludeIds },
                180
            )
            if (freshCommunity.size >= 36) freshCommunity else dedupeCommunityItems(orderedCommunity, 180)
        } else {
            dedupeCommunityItems(orderedCommunity, 180)
        }).sortedByDescending { PlaylistRelevanceFilter.scorePlaylistAuthority(it) }
        if (fromCommunity.isEmpty()) {
            fromCommunity = selectSectionTracks(
                prioritizeItemsByLanguage(listenTogetherRaw + mixesRaw, effectiveLangs),
                36
            )
        }
        if (fromCommunity.isNotEmpty()) {
            val shelf = MusicHomeShelf(MusicHomeShelfId.FROM_COMMUNITY, "From the community", fromCommunity)
            loadedShelves.add(shelf)
            onSection(MusicDiscoverSectionChunk.HomeShelfReady(shelf, "Loading Featured Spotlight..."))
        }

        // Stage 7: Featured Spotlight (placed at the very bottom)
        kotlinx.coroutines.yield()
        val spotlightPool = (speedDialItems + songMixes).let { pool ->
            if (safeRefreshCycle > 0 && softExcludeIds.isNotEmpty()) {
                val fresh = pool.filter { it.videoId !in softExcludeIds }
                if (fresh.isNotEmpty()) fresh else pool
            } else {
                pool
            }
        }
        fun isCleanSingleTrack(item: MusicSearchItem): Boolean {
            val secs = item.durationSeconds?.takeIf { it > 0 } ?: parseDurationToSeconds(item.duration) ?: 0
            val reasonableLen = secs == 0 || secs in 90..MAX_HOME_AUDIO_DURATION_SECONDS
            return !item.videoId.isNullOrEmpty() && reasonableLen && isAllowedOnHomeFeed(item)
        }
        val cleanArtistPool = spotlightPool.filter { isCleanSingleTrack(it) && !it.artists.firstOrNull()?.browseId.isNullOrEmpty() }
        val cleanAnyPool = spotlightPool.filter { isCleanSingleTrack(it) }
        val allowedMixes = songMixes.filter { isAllowedOnHomeFeed(it) }
        val candidate = when {
            cleanArtistPool.isNotEmpty() -> cleanArtistPool[safeRefreshCycle % cleanArtistPool.size]
            cleanAnyPool.isNotEmpty() -> cleanAnyPool[safeRefreshCycle % cleanAnyPool.size]
            allowedMixes.isNotEmpty() -> allowedMixes[safeRefreshCycle % allowedMixes.size]
            else -> speedDialItems.firstOrNull { isAllowedOnHomeFeed(it) }
        }

        val spotlight = candidate?.let { track ->
            val artistLine = track.artists.displayNames(track.subtitle.ifEmpty { "Featured mix" })
            val eyebrow = when {
                explicitLangs.isNotEmpty() ->
                    "Most Played · ${explicitLangs.take(3).joinToString(" · ") { it.label }}"
                tasteProfile?.hasPersonalization == true && moodKey == "all" ->
                    if (effectiveLangs.isNotEmpty()) "${effectiveLangs.take(2).joinToString(" · ") { it.label }} For You"
                    else "Picked For You"
                effectiveLangs.isNotEmpty() -> "${effectiveLangs.joinToString(" · ") { it.label }} Spotlight"
                moodKey != "all" -> "${moodCfg.label} Spotlight"
                else -> "Featured Spotlight"
            }
            MusicDiscoverSpotlight(
                eyebrow = eyebrow,
                headline = track.title,
                description = "$artistLine · ${SPOTLIGHT_DESCRIPTIONS[moodKey] ?: SPOTLIGHT_DESCRIPTIONS.getValue("all")}",
                track = track,
                moodLabel = moodCfg.label
            )
        }

        val categoryLabel = when {
            explicitLangs.isNotEmpty() && moodKey == "all" ->
                "Most Played · ${explicitLangs.joinToString(" & ") { it.label }}"
            explicitLangs.isNotEmpty() ->
                "${moodCfg.label} · Most Played ${explicitLangs.joinToString(" & ") { it.label }}"
            tasteProfile?.summarySubtitle != null && moodKey == "all" -> tasteProfile.summarySubtitle
            effectiveLangs.isNotEmpty() -> "Top ${effectiveLangs.joinToString(" & ") { it.label }} mixes"
            moodKey != "all" -> "${moodCfg.label} mixes"
            validSeed.isNotEmpty() && seedRelatedRaw.isNotEmpty() -> "Inspired by Your Listening"
            cleanSeedQuery.isNotEmpty() -> "Because You Explored \"$cleanSeedQuery\""
            else -> "Song mixes"
        }

        val completedPayload = MusicDiscoverResponse(
            source = source,
            page = 0,
            hasMore = true,
            nextPage = initialNextPage,
            categoryLabel = categoryLabel,
            mood = moodCfg.label,
            languages = effectiveLangs.map { it.id },
            songMixes = songMixes,
            homeSections = loadedShelves,
            trending = speedDialItems,
            recommendations = songMixes,
            generatedAt = System.currentTimeMillis(),
            spotlight = spotlight,
            quickPicks = dedupePlayableTracks(spotlightPool).take(6),
            featuredArtists = featuredArtists
        )
        discoverCache.put(cacheKey, completedPayload)
        onSection(MusicDiscoverSectionChunk.SpotlightReady(spotlight, completedPayload))
    }

    // -------------------------------------------------------------------------
    // 13. Hydrated Track & Artist Metadata Info Cards
    // -------------------------------------------------------------------------
    suspend fun getTrackAndArtistMetadata(
        videoId: String,
        hintTitle: String = "",
        hintArtist: String = "",
        bypassCache: Boolean = false
    ): MusicTrackMetadataResponse {
        val cleanId = videoId.trim()
        val cleanHintTitle = hintTitle.trim().take(120)
        val cleanHintArtist = hintArtist.trim().take(100)
        val cacheKey = "$cleanId|${cleanHintArtist.lowercase()}"
        if (!bypassCache) {
            metadataCache.get(cacheKey)?.let { return it }
            diskCacheStore?.loadTrackMetadata(cleanId)?.let { cached ->
                metadataCache.put(cacheKey, cached)
                return cached
            }
        }

        val chain = getSongArtistAlbumChain(cleanId)
        val song = chain.song
        var artistDetails = chain.artist

        if (artistDetails == null && cleanHintArtist.isNotEmpty()) {
            val primaryHintArtist = cleanHintArtist
                .split(Regex(",|&|\\bfeat\\.?\\b|\\bft\\.?\\b", RegexOption.IGNORE_CASE))
                .firstOrNull()?.trim().orEmpty()
            if (primaryHintArtist.isNotEmpty()) {
                runCatching {
                    val searchRes = searchYouTubeMusic(primaryHintArtist, "artists")
                    val matchedBrowseId = searchRes.results.firstOrNull { !it.browseId.isNullOrEmpty() }?.browseId
                    if (matchedBrowseId != null) {
                        artistDetails = getArtistDetails(matchedBrowseId)
                    }
                }
            }
        }

        var releaseYear = chain.currentAlbum?.year
        var views: String? = null
        val lookupTitle = if (song.title.isNotBlank() && song.title != "Unknown Track") song.title else cleanHintTitle
        val lookupArtist = song.artists.firstOrNull()?.name ?: artistDetails?.name ?: cleanHintArtist

        if (lookupTitle.isNotEmpty() && (releaseYear == null || views == null)) {
            runCatching {
                val searchQ = listOf(lookupTitle, lookupArtist).filter { it.isNotEmpty() }.joinToString(" ").take(100)
                val searchRes = searchYouTubeMusic(searchQ, "songs")
                val exact = searchRes.results.firstOrNull { it.videoId == cleanId }
                    ?: searchRes.results.firstOrNull { it.title.equals(lookupTitle, ignoreCase = true) }
                if (exact != null) {
                    if (releaseYear == null && exact.year != null) releaseYear = exact.year
                    if (views == null && exact.views != null) views = exact.views
                }
            }
        }

        val resolvedArtists = when {
            song.artists.isNotEmpty() -> song.artists
            artistDetails != null -> listOf(MusicArtistRef(artistDetails.name, artistDetails.browseId))
            cleanHintArtist.isNotEmpty() -> listOf(MusicArtistRef(cleanHintArtist))
            else -> emptyList()
        }

        val resolvedAlbum = song.album ?: chain.currentAlbum?.let {
            MusicAlbumRef(name = it.title, browseId = it.browseId)
        }

        val artistCard = artistDetails?.let { a ->
            MusicArtistMetadataCard(
                browseId = a.browseId,
                name = a.name,
                thumbnail = a.thumbnail,
                subscribers = a.subscribers,
                description = a.description,
                topSongs = a.topSongs,
                albums = a.albums,
                singles = a.singles,
                relatedArtists = a.relatedArtists
            )
        }

        val response = MusicTrackMetadataResponse(
            videoId = cleanId,
            fetchedAt = System.currentTimeMillis(),
            track = MusicTrackMetadataCard(
                videoId = cleanId,
                title = lookupTitle.ifEmpty { "Unknown Track" },
                subtitle = song.subtitle.ifEmpty { resolvedArtists.displayNames() },
                artists = resolvedArtists,
                album = resolvedAlbum,
                duration = song.duration,
                durationSeconds = song.durationSeconds,
                thumbnail = song.thumbnail.ifEmpty { "https://i.ytimg.com/vi/$cleanId/hqdefault.jpg" },
                releaseYear = releaseYear,
                views = views,
                lyricsAvailable = !song.lyricsBrowseId.isNullOrEmpty() || lookupTitle.isNotEmpty(),
                lyricsBrowseId = song.lyricsBrowseId
            ),
            artist = artistCard,
            album = chain.currentAlbum,
            relatedTracks = song.related
        )
        metadataCache.put(cacheKey, response)
        diskCacheStore?.saveTrackMetadata(response)
        return response
    }

    suspend fun resolveExternalMusicLink(link: ExternalMusicLink): ResolvedExternalMusicMetadata? {
        return when (link) {
            is ExternalMusicLink.YouTubeTrack -> {
                val details = runCatching { getSongDetails(link.videoId) }.getOrNull()
                val title = details?.title?.takeIf { it.isNotBlank() && !it.equals("Unknown Track", ignoreCase = true) }
                    ?: return ResolvedExternalMusicMetadata(
                        title = "Shared Track",
                        youtubeVideoId = link.videoId,
                        thumbnail = "https://i.ytimg.com/vi/${link.videoId}/hqdefault.jpg",
                        platformLabel = "YouTube"
                    )
                ResolvedExternalMusicMetadata(
                    title = title,
                    artist = details.artists.joinToString(", ") { it.name }.trim(),
                    thumbnail = details.thumbnail.ifBlank { "https://i.ytimg.com/vi/${link.videoId}/hqdefault.jpg" },
                    youtubeVideoId = link.videoId,
                    durationText = details.duration,
                    platformLabel = "YouTube"
                )
            }

            is ExternalMusicLink.SpotifyLink -> {
                var oembedTitle = ""
                var oembedThumb = ""
                runCatching {
                    val oembedUrl = "https://open.spotify.com/oembed?url=${encodeUrl(link.canonicalUrl)}"
                    val json = executeGetJson(oembedUrl)
                    oembedTitle = json.optString("title", "").trim()
                    oembedThumb = json.optString("thumbnail_url", "").trim()
                }
                val htmlMeta = runCatching {
                    val html = executeGetText(
                        url = link.canonicalUrl,
                        headers = mapOf(
                            "Accept" to "text/html,application/xhtml+xml",
                            "User-Agent" to USER_AGENT
                        )
                    )
                    ExternalMusicLinkParser.parseOpenGraphMetadata(
                        html = html.take(128 * 1024),
                        host = "open.spotify.com"
                    )
                }.getOrNull()
                val finalTitle = htmlMeta?.title?.takeIf { it.isNotBlank() } ?: oembedTitle
                if (finalTitle.isBlank()) return null
                ResolvedExternalMusicMetadata(
                    title = finalTitle,
                    artist = htmlMeta?.artist.orEmpty(),
                    thumbnail = htmlMeta?.thumbnail?.ifBlank { oembedThumb } ?: oembedThumb,
                    platformLabel = "Spotify"
                )
            }

            is ExternalMusicLink.GenericMusicUrl -> {
                if (!ExternalMusicLinkParser.isAllowedMetadataHost(link.host)) return null
                val resolvedMeta = runCatching {
                    val html = executeGetText(
                        url = link.url,
                        headers = mapOf(
                            "Accept" to "text/html,application/xhtml+xml",
                            "User-Agent" to USER_AGENT
                        )
                    )
                    ExternalMusicLinkParser.parseOpenGraphMetadata(
                        html = html.take(128 * 1024),
                        host = link.host
                    )
                }.getOrNull()
                resolvedMeta?.takeIf { it.title.isNotBlank() }
            }
        }
    }
}
