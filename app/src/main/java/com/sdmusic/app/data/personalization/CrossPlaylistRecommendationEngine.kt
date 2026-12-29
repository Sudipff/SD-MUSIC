package com.sdmusic.app.data.personalization

import androidx.compose.runtime.Immutable
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicPlaylistDetails
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.displayNames
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import kotlin.math.ln

@Immutable
data class CrossPlaylistCandidate(
    val item: MusicSearchItem,
    val sourcePlaylistTitle: String,
    val isFromLocalPlaylist: Boolean = false
)

@Immutable
data class CrossPlaylistDiscoveryResult(
    val items: List<MusicSearchItem> = emptyList(),
    val sourcePlaylistTitles: List<String> = emptyList(),
    val scannedPlaylistCount: Int = 0,
    val localMatchedCount: Int = 0,
    val queryUsed: String = ""
) {
    val isNotEmpty: Boolean get() = items.isNotEmpty()
    val shelfLabel: String
        get() = when {
            sourcePlaylistTitles.size >= 2 -> "From similar playlists"
            sourcePlaylistTitles.size == 1 -> "More from ${sourcePlaylistTitles.first().take(26)}"
            localMatchedCount > 0 -> "Similar songs in your playlists"
            else -> "Discovered in playlists"
        }
}

/**
 * Cross-playlist similarity recommendation engine.
 * Analyzes the user's listening history (history + play events + likes), discovers matching
 * playlists across different sources (user's own playlists + remote YouTube Music/YouTube
 * playlists), inspects tracks *inside* those playlists, and ranks similar fresh songs using
 * multi-playlist co-occurrence, artist affinity, language/style match, and title similarity.
 */
object CrossPlaylistRecommendationEngine {

    private const val MAX_PLAYLIST_SEARCH_RESULTS = 8
    private const val MAX_REMOTE_PLAYLISTS_TO_SCAN = 3
    private const val MAX_SAME_ARTIST = 2
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "official", "video", "audio", "song", "songs",
        "music", "lyrics", "lyric", "full", "version", "hd", "4k", "new", "hit", "hits",
        "best", "mix", "playlist", "album", "ost", "movie", "film", "feat", "ft"
    )
    private val TOKEN_SPLIT = Regex("[^\\p{L}\\p{N}]+")

    /**
     * Generates diverse playlist search queries derived from the user's listening history,
     * top artists, languages, styles, and selected mood — rotated by [iteration] so each
     * pull-to-refresh or infinite scroll explores different playlists.
     */
    fun buildPlaylistSearchQueries(
        libraryState: UserLibraryState,
        tasteProfile: UserTasteProfile,
        mood: String = "all",
        iteration: Int = 0
    ): List<String> {
        val queries = LinkedHashSet<String>()

        // 1. Seed from top recently-listened tracks (history + individual listening events)
        val topHistoryTracks = collectSeedTracks(libraryState)
        topHistoryTracks.take(4).forEach { track ->
            val primaryArtist = track.artists.firstOrNull()?.name
                ?: track.artist.substringBefore(",").substringBefore("&").trim()
            val cleanTitle = track.title
                .substringBefore("(")
                .substringBefore("[")
                .substringBefore("|")
                .substringBefore("-")
                .trim()
            if (cleanTitle.length >= 3 && primaryArtist.length >= 2 &&
                !primaryArtist.equals("Unknown Artist", ignoreCase = true)
            ) {
                queries.add("$cleanTitle $primaryArtist playlist")
            } else if (cleanTitle.length >= 3) {
                queries.add("$cleanTitle similar songs playlist")
            }
        }

        // 2. Top artists from taste profile
        tasteProfile.topArtists.take(4).forEach { artist ->
            val styleHint = tasteProfile.topStyles.firstOrNull()?.label?.substringBefore("&")?.trim()
            if (!styleHint.isNullOrBlank()) {
                queries.add("$artist $styleHint playlist")
            } else {
                queries.add("$artist best mix playlist")
            }
        }

        // 3. Language + style + mood combos
        val topLang = tasteProfile.topLanguages.firstOrNull()?.replaceFirstChar { it.uppercase() }
        val topStyle = tasteProfile.topStyles.firstOrNull()?.searchTerms
        if (!topLang.isNullOrBlank() && !topStyle.isNullOrBlank()) {
            queries.add("$topLang $topStyle playlist")
        }
        val cleanMood = mood.trim().takeIf { it.isNotEmpty() && !it.equals("all", ignoreCase = true) }
        if (cleanMood != null) {
            val langPrefix = topLang?.let { "$it " }.orEmpty()
            queries.add("$langPrefix$cleanMood songs playlist")
        }

        val ordered = queries.toList()
        if (ordered.isEmpty()) return listOf("trending hit songs playlist")
        val shift = ((iteration % ordered.size) + ordered.size) % ordered.size
        return ordered.drop(shift) + ordered.take(shift)
    }

    /**
     * Collects candidate tracks from the user's own saved playlists that are similar to
     * their listening history and haven't been excluded yet.
     */
    fun collectLocalPlaylistCandidates(
        libraryState: UserLibraryState,
        excludeVideoIds: Set<String>
    ): List<CrossPlaylistCandidate> {
        val out = ArrayList<CrossPlaylistCandidate>()
        for (playlist in libraryState.playlists) {
            if (playlist.tracks.isEmpty()) continue
            for (track in playlist.tracks) {
                if (track.videoId.isBlank() || track.videoId in excludeVideoIds) continue
                out.add(
                    CrossPlaylistCandidate(
                        item = track.toSearchItem(),
                        sourcePlaylistTitle = playlist.name,
                        isFromLocalPlaylist = true
                    )
                )
            }
        }
        return out
    }

    /**
     * Main orchestrator: searches matching remote playlists, inspects tracks *inside* each
     * playlist, merges with candidates from the user's own playlists, and returns ranked,
     * deduplicated, artist-diversified similar songs.
     */
    suspend fun discoverFromPlaylists(
        libraryState: UserLibraryState,
        tasteProfile: UserTasteProfile,
        mood: String,
        iteration: Int,
        excludeVideoIds: Set<String>,
        searchPlaylists: suspend (query: String) -> List<MusicSearchItem>,
        fetchPlaylistDetails: suspend (playlistId: String) -> MusicPlaylistDetails?,
        maxResults: Int = 18
    ): CrossPlaylistDiscoveryResult = coroutineScope {
        val seedTracks = collectSeedTracks(libraryState)
        val localCandidates = collectLocalPlaylistCandidates(libraryState, excludeVideoIds)

        val candidateQueries = buildPlaylistSearchQueries(
            libraryState = libraryState,
            tasteProfile = tasteProfile,
            mood = mood,
            iteration = iteration
        )
        val activeQuery = candidateQueries.first()
        val remoteCandidates = ArrayList<CrossPlaylistCandidate>()
        val scannedPlaylistTitles = LinkedHashSet<String>()

        // Search playlists using up to 2 rotated queries so we gather diverse playlists
        val playlistItems = ArrayList<MusicSearchItem>()
        val seenPlaylistIds = HashSet<String>()
        for (query in candidateQueries.take(2)) {
            val found = runCatching { searchPlaylists(query) }.getOrDefault(emptyList())
            for (pl in found) {
                val pid = pl.playlistId?.takeIf { it.isNotBlank() }
                    ?: pl.browseId?.takeIf { it.startsWith("VL") || it.startsWith("PL") || it.startsWith("RDCLAK") }
                    ?: continue
                if (seenPlaylistIds.add(pid)) {
                    playlistItems.add(pl.copy(playlistId = pid))
                }
                if (playlistItems.size >= MAX_PLAYLIST_SEARCH_RESULTS) break
            }
            if (playlistItems.size >= MAX_PLAYLIST_SEARCH_RESULTS) break
        }

        // Rotate which playlists we open inside based on iteration so pull-to-refresh discovers new songs
        val selectedPlaylists = if (playlistItems.isNotEmpty()) {
            val start = ((iteration % playlistItems.size) + playlistItems.size) % playlistItems.size
            val rotated = playlistItems.drop(start) + playlistItems.take(start)
            rotated.take(MAX_REMOTE_PLAYLISTS_TO_SCAN)
        } else {
            emptyList()
        }

        val fetchedDetails = selectedPlaylists.map { pl ->
            val pid = pl.playlistId.orEmpty()
            async {
                runCatching { fetchPlaylistDetails(pid) }.getOrNull()
                    ?.takeIf { it.tracks.isNotEmpty() }
            }
        }.awaitAll().filterNotNull()

        for (details in fetchedDetails) {
            val title = details.title.ifBlank { "Playlist" }
            scannedPlaylistTitles.add(title)
            for (track in details.tracks.take(40)) {
                if (track.videoId.isBlank() || track.videoId in excludeVideoIds) continue
                remoteCandidates.add(
                    CrossPlaylistCandidate(
                        item = MusicSearchItem(
                            type = MusicItemType.SONG,
                            videoId = track.videoId,
                            title = track.title,
                            subtitle = track.artists.displayNames(title),
                            artists = track.artists,
                            duration = track.duration,
                            durationSeconds = track.durationSeconds,
                            thumbnail = track.thumbnail.ifBlank { details.thumbnail },
                            isExplicit = track.isExplicit
                        ),
                        sourcePlaylistTitle = title,
                        isFromLocalPlaylist = false
                    )
                )
            }
        }

        val ranked = rankSimilarPlaylistCandidates(
            candidates = localCandidates + remoteCandidates,
            seedTracks = seedTracks,
            tasteProfile = tasteProfile,
            excludeVideoIds = excludeVideoIds,
            maxResults = maxResults
        )

        val usedTitles = ranked.map { it.sourcePlaylistTitle }.distinct().take(4)
        val localCount = ranked.count { it.isFromLocalPlaylist }

        CrossPlaylistDiscoveryResult(
            items = ranked.map { it.item },
            sourcePlaylistTitles = usedTitles,
            scannedPlaylistCount = scannedPlaylistTitles.size + libraryState.playlists.count { it.tracks.isNotEmpty() },
            localMatchedCount = localCount,
            queryUsed = activeQuery
        )
    }

    /**
     * Pure scoring function that ranks tracks found inside multiple playlists by:
     * 1. Multi-playlist co-occurrence (tracks endorsed by 2+ similar playlists rise up!)
     * 2. Artist affinity with listening history & likes
     * 3. Language & style affinity via [UserTasteAnalyzer]
     * 4. Token similarity against recently played titles/albums
     * 5. Freshness balance (avoids echoing heavily played songs)
     */
    fun rankSimilarPlaylistCandidates(
        candidates: List<CrossPlaylistCandidate>,
        seedTracks: List<QueueTrack>,
        tasteProfile: UserTasteProfile,
        excludeVideoIds: Set<String> = emptySet(),
        maxResults: Int = 18
    ): List<CrossPlaylistCandidate> {
        if (candidates.isEmpty()) return emptyList()

        val seedTokens = seedTracks.flatMapTo(HashSet()) { tokenize("${it.title} ${it.album?.name.orEmpty()}") }
        val seedArtistKeys = seedTracks.flatMapTo(HashSet()) { track ->
            val fromRefs = track.artists.mapNotNull { it.name.trim().lowercase(Locale.ROOT).takeIf { n -> n.length >= 2 } }
            if (fromRefs.isNotEmpty()) fromRefs
            else track.artist.split(",", "&", " feat. ", " ft. ")
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.length >= 2 }
        }
        val maxLangW = (tasteProfile.languageWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        val maxStyleW = (tasteProfile.styleWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        val maxArtistW = (tasteProfile.artistWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)

        // Group by videoId to compute cross-playlist co-occurrence!
        val groupedByVideo = LinkedHashMap<String, MutableList<CrossPlaylistCandidate>>()
        for (c in candidates) {
            val vid = c.item.videoId?.takeIf { it.isNotBlank() } ?: continue
            if (vid in excludeVideoIds || vid in tasteProfile.dislikedVideoIds) continue
            groupedByVideo.getOrPut(vid) { ArrayList() }.add(c)
        }

        data class ScoredCandidate(
            val candidate: CrossPlaylistCandidate,
            val primaryArtistKey: String,
            val score: Double
        )

        val scored = groupedByVideo.values.mapNotNull { group ->
            // Prefer remote candidate metadata when present, else local
            val best = group.firstOrNull { !it.isFromLocalPlaylist } ?: group.first()
            val item = best.item
            val vid = item.videoId ?: return@mapNotNull null

            val artistNames = if (item.artists.isNotEmpty()) {
                item.artists.map { it.name.trim() }.filter { it.isNotBlank() }
            } else {
                item.subtitle.substringBefore("•").substringBefore("·")
                    .split(",", "&")
                    .map { it.trim() }
                    .filter { it.length >= 2 }
            }
            val primaryArtistKey = artistNames.firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
            if (artistNames.any { it.lowercase(Locale.ROOT) in tasteProfile.dislikedArtists }) {
                return@mapNotNull null
            }

            val distinctPlaylistCount = group.map { it.sourcePlaylistTitle.lowercase(Locale.ROOT) }.distinct().size
            var score = 0.0

            // 1. Multi-playlist co-occurrence boost (strongest cross-playlist signal!)
            if (distinctPlaylistCount > 1) {
                score += (distinctPlaylistCount - 1) * 18.0 + ln(distinctPlaylistCount.toDouble()) * 6.0
            }
            // Slight preference for discovering fresh songs from external playlists
            if (!best.isFromLocalPlaylist) {
                score += 6.0
            }

            // 2. Artist affinity with taste profile & seed history
            var artistScore = 0.0
            for (name in artistNames) {
                val key = name.lowercase(Locale.ROOT)
                val w = tasteProfile.artistWeights[key]
                if (w != null) artistScore = maxOf(artistScore, (w / maxArtistW) * 26.0)
                if (key in seedArtistKeys) artistScore = maxOf(artistScore, 16.0)
            }
            score += artistScore

            // 3. Language & style similarity
            val text = "${item.title} ${item.subtitle} ${item.album?.name.orEmpty()}"
            val artistBlob = artistNames.joinToString(" ")
            val langs = UserTasteAnalyzer.detectLanguages(text, artistBlob)
            for ((langId, conf) in langs) {
                val w = tasteProfile.languageWeights[langId] ?: continue
                score += (w / maxLangW) * conf * 20.0
                break
            }
            val styles = UserTasteAnalyzer.detectStyles(text)
            for (style in styles) {
                val w = tasteProfile.styleWeights[style.id] ?: continue
                score += (w / maxStyleW) * 14.0
                break
            }

            // 4. Token similarity against recently played track titles/albums
            val itemTokens = tokenize(text)
            if (itemTokens.isNotEmpty() && seedTokens.isNotEmpty()) {
                val overlap = itemTokens.count { it in seedTokens }
                if (overlap > 0) {
                    val jaccard = overlap.toDouble() / (itemTokens.size + seedTokens.size - overlap).coerceAtLeast(1)
                    score += jaccard * 40.0 + minOf(overlap, 3) * 3.5
                }
            }

            // 5. Freshness balance: gently demote songs already heavily played or liked
            if (vid in tasteProfile.heavilyPlayedVideoIds) {
                score -= 14.0
            } else if (vid in tasteProfile.likedVideoIds) {
                score -= 5.0
            }

            ScoredCandidate(best, primaryArtistKey, score)
        }.sortedByDescending { it.score }

        // Artist diversity pass
        val picked = ArrayList<CrossPlaylistCandidate>(maxResults)
        val overflow = ArrayList<CrossPlaylistCandidate>()
        val artistCounts = HashMap<String, Int>()
        for (entry in scored) {
            if (picked.size >= maxResults) break
            val aKey = entry.primaryArtistKey
            val count = if (aKey.isNotEmpty()) artistCounts[aKey] ?: 0 else 0
            if (aKey.isNotEmpty() && count >= MAX_SAME_ARTIST) {
                overflow.add(entry.candidate)
            } else {
                if (aKey.isNotEmpty()) artistCounts[aKey] = count + 1
                picked.add(entry.candidate)
            }
        }
        for (extra in overflow) {
            if (picked.size >= maxResults) break
            picked.add(extra)
        }
        return picked
    }

    private fun collectSeedTracks(libraryState: UserLibraryState): List<QueueTrack> {
        val byVideo = LinkedHashMap<String, QueueTrack>()
        // Prioritize recent individual listening events first
        for (ev in libraryState.listeningEvents.take(25)) {
            if (ev.videoId !in libraryState.dislikedIds) {
                byVideo.putIfAbsent(ev.videoId, ev.toQueueTrack())
            }
        }
        // Then aggregated history sorted by engagement (playCount * recency proxy)
        for (entry in libraryState.history.sortedByDescending { it.playCount * 2 + (if (it.totalPlayedMs > 60_000L) 3 else 0) }) {
            if (entry.track.videoId !in libraryState.dislikedIds) {
                byVideo.putIfAbsent(entry.track.videoId, entry.track)
            }
        }
        // Fallback to liked tracks
        for (track in libraryState.likedTracks.take(10)) {
            if (track.videoId !in libraryState.dislikedIds) {
                byVideo.putIfAbsent(track.videoId, track)
            }
        }
        return byVideo.values.take(12)
    }

    private fun tokenize(raw: String): Set<String> =
        raw.lowercase(Locale.ROOT)
            .split(TOKEN_SPLIT)
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()

    private fun QueueTrack.toSearchItem(): MusicSearchItem = MusicSearchItem(
        type = MusicItemType.SONG,
        videoId = videoId,
        title = title,
        subtitle = artist,
        artists = artists,
        album = album,
        duration = duration,
        durationSeconds = durationSeconds,
        thumbnail = thumbnail
    )
}
