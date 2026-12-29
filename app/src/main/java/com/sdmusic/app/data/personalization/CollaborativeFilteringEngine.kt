package com.sdmusic.app.data.personalization

import androidx.compose.runtime.Immutable
import kotlin.math.sqrt

/**
 * Zero-PII taste snapshot published per authenticated user for collaborative filtering.
 */
@Immutable
data class AnonymizedTasteVector(
    val userId: String,
    val topArtists: List<String> = emptyList(),
    val topLanguages: List<String> = emptyList(),
    val topStyles: List<String> = emptyList(),
    val topVideoIds: List<String> = emptyList(),
    val likedVideoIds: List<String> = emptyList(),
    val updatedAtMs: Long = 0L
)

@Immutable
data class CollaborativeRecommendationResult(
    val recommendedVideoIds: List<String> = emptyList(),
    val recommendedArtists: List<String> = emptyList(),
    val recommendedStyles: List<String> = emptyList(),
    val matchedListenerCount: Int = 0
) {
    val isNotEmpty: Boolean
        get() = recommendedVideoIds.isNotEmpty() || recommendedArtists.isNotEmpty()
}

/**
 * Pure Kotlin collaborative filtering engine that finds listeners with similar
 * listening habits using weighted cosine similarity over artists, languages,
 * styles, and engaged/liked tracks, then recommends unseen tracks and artists.
 */
object CollaborativeFilteringEngine {

    private const val MIN_SIMILARITY_THRESHOLD = 0.08
    private const val MAX_NEIGHBORS = 12
    private const val MAX_RECOMMENDED_VIDEOS = 20
    private const val MAX_RECOMMENDED_ARTISTS = 6

    private const val WEIGHT_ARTIST = 2.4
    private const val WEIGHT_TRACK = 2.0
    private const val WEIGHT_LIKED = 2.6
    private const val WEIGHT_STYLE = 1.4
    private const val WEIGHT_LANGUAGE = 1.2

    fun toVector(
        userId: String,
        profile: UserTasteProfile,
        nowMs: Long = System.currentTimeMillis()
    ): AnonymizedTasteVector {
        val artists = profile.topArtists
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
        val languages = (profile.explicitLanguages + profile.topLanguages)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(6)
        val styles = profile.topStyles
            .map { it.id.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(6)
        val topVideos = (profile.seedVideoIds + profile.heavilyPlayedVideoIds.toList())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(25)
        val likedVideos = profile.likedVideoIds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(25)
        return AnonymizedTasteVector(
            userId = userId,
            topArtists = artists,
            topLanguages = languages,
            topStyles = styles,
            topVideoIds = topVideos,
            likedVideoIds = likedVideos,
            updatedAtMs = nowMs
        )
    }

    fun recommend(
        target: AnonymizedTasteVector,
        peers: List<AnonymizedTasteVector>,
        alreadyHeardVideoIds: Set<String> = emptySet(),
        dislikedVideoIds: Set<String> = emptySet(),
        dislikedArtists: Set<String> = emptySet()
    ): CollaborativeRecommendationResult {
        if (peers.isEmpty()) return CollaborativeRecommendationResult()

        val targetWeights = buildFeatureWeights(target)
        if (targetWeights.isEmpty()) return CollaborativeRecommendationResult()

        val scoredPeers = peers
            .asSequence()
            .filter { it.userId.isNotBlank() && it.userId != target.userId }
            .map { peer ->
                val sim = cosineSimilarity(targetWeights, buildFeatureWeights(peer))
                peer to sim
            }
            .filter { (_, sim) -> sim >= MIN_SIMILARITY_THRESHOLD }
            .sortedByDescending { (_, sim) -> sim }
            .take(MAX_NEIGHBORS)
            .toList()

        if (scoredPeers.isEmpty()) return CollaborativeRecommendationResult()

        val knownVideoIds = HashSet<String>().apply {
            addAll(target.topVideoIds)
            addAll(target.likedVideoIds)
            addAll(alreadyHeardVideoIds)
            addAll(dislikedVideoIds)
        }
        val knownArtists = target.topArtists.mapTo(HashSet()) { it.lowercase() }
        val normalizedDislikedArtists = dislikedArtists.mapTo(HashSet()) { it.lowercase() }

        val candidateVideoScores = HashMap<String, Double>()
        val candidateArtistScores = HashMap<String, Double>()
        val candidateStyleScores = HashMap<String, Double>()

        scoredPeers.forEach { (peer, sim) ->
            peer.likedVideoIds.forEachIndexed { idx, vid ->
                if (vid.isNotBlank() && vid !in knownVideoIds) {
                    val rankFactor = (1.0 - idx * 0.02).coerceAtLeast(0.5)
                    candidateVideoScores[vid] = (candidateVideoScores[vid] ?: 0.0) + sim * 1.45 * rankFactor
                }
            }
            peer.topVideoIds.forEachIndexed { idx, vid ->
                if (vid.isNotBlank() && vid !in knownVideoIds) {
                    val rankFactor = (1.0 - idx * 0.02).coerceAtLeast(0.5)
                    candidateVideoScores[vid] = (candidateVideoScores[vid] ?: 0.0) + sim * 1.0 * rankFactor
                }
            }
            peer.topArtists.forEachIndexed { idx, rawArtist ->
                val artist = rawArtist.trim().lowercase()
                if (artist.isNotEmpty() && artist !in normalizedDislikedArtists) {
                    val boost = if (artist !in knownArtists) 1.25 else 0.35
                    val rankFactor = (1.0 - idx * 0.05).coerceAtLeast(0.4)
                    candidateArtistScores[artist] =
                        (candidateArtistScores[artist] ?: 0.0) + sim * boost * rankFactor
                }
            }
            peer.topStyles.forEach { rawStyle ->
                val style = rawStyle.trim().lowercase()
                if (style.isNotEmpty()) {
                    candidateStyleScores[style] = (candidateStyleScores[style] ?: 0.0) + sim
                }
            }
        }

        return CollaborativeRecommendationResult(
            recommendedVideoIds = candidateVideoScores.entries
                .sortedByDescending { it.value }
                .map { it.key }
                .take(MAX_RECOMMENDED_VIDEOS),
            recommendedArtists = candidateArtistScores.entries
                .sortedByDescending { it.value }
                .map { it.key }
                .take(MAX_RECOMMENDED_ARTISTS),
            recommendedStyles = candidateStyleScores.entries
                .sortedByDescending { it.value }
                .map { it.key }
                .take(4),
            matchedListenerCount = scoredPeers.size
        )
    }

    private fun buildFeatureWeights(vector: AnonymizedTasteVector): Map<String, Double> {
        val map = HashMap<String, Double>()
        vector.topArtists.forEachIndexed { idx, artist ->
            val key = artist.trim().lowercase()
            if (key.isNotEmpty()) {
                val factor = (1.0 - idx * 0.04).coerceAtLeast(0.5)
                map["a:$key"] = (map["a:$key"] ?: 0.0) + WEIGHT_ARTIST * factor
            }
        }
        vector.topLanguages.forEach { lang ->
            val key = lang.trim().lowercase()
            if (key.isNotEmpty()) map["l:$key"] = WEIGHT_LANGUAGE
        }
        vector.topStyles.forEach { style ->
            val key = style.trim().lowercase()
            if (key.isNotEmpty()) map["s:$key"] = WEIGHT_STYLE
        }
        vector.topVideoIds.forEach { vid ->
            val key = vid.trim()
            if (key.isNotEmpty()) map["v:$key"] = (map["v:$key"] ?: 0.0) + WEIGHT_TRACK
        }
        vector.likedVideoIds.forEach { vid ->
            val key = vid.trim()
            if (key.isNotEmpty()) map["v:$key"] = (map["v:$key"] ?: 0.0) + WEIGHT_LIKED
        }
        return map
    }

    internal fun cosineSimilarity(a: Map<String, Double>, b: Map<String, Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val smaller = if (a.size <= b.size) a else b
        val larger = if (a.size <= b.size) b else a
        var dot = 0.0
        for ((k, v) in smaller) {
            val other = larger[k] ?: continue
            dot += v * other
        }
        if (dot <= 0.0) return 0.0
        var normA = 0.0
        for (v in a.values) normA += v * v
        var normB = 0.0
        for (v in b.values) normB += v * v
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 0.0) (dot / denom).coerceIn(0.0, 1.0) else 0.0
    }
}
