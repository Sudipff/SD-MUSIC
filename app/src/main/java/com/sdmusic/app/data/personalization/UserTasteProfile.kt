package com.sdmusic.app.data.personalization

import androidx.compose.runtime.Immutable
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.MUSIC_LANGUAGE_OPTIONS
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import kotlin.math.ln

@Immutable
data class TasteStyleOption(
    val id: String,
    val label: String,
    val searchTerms: String
)

@Immutable
data class UserTasteProfile(
    val explicitLanguages: List<String> = emptyList(),
    val topLanguages: List<String> = emptyList(),
    val languageWeights: Map<String, Double> = emptyMap(),
    val topStyles: List<TasteStyleOption> = emptyList(),
    val styleWeights: Map<String, Double> = emptyMap(),
    val topArtists: List<String> = emptyList(),
    val artistWeights: Map<String, Double> = emptyMap(),
    val dislikedArtists: Set<String> = emptySet(),
    val dislikedVideoIds: Set<String> = emptySet(),
    val likedVideoIds: Set<String> = emptySet(),
    val heavilyPlayedVideoIds: Set<String> = emptySet(),
    val seedVideoIds: List<String> = emptyList(),
    val personalizedQueries: List<String> = emptyList(),
    val collaborativeVideoIds: List<String> = emptyList(),
    val matchedListenerCount: Int = 0,
    val summarySubtitle: String? = null,
    val signature: String = ""
) {
    val hasPersonalization: Boolean
        get() = explicitLanguages.isNotEmpty() || seedVideoIds.isNotEmpty() || topArtists.isNotEmpty() ||
            topLanguages.isNotEmpty() || topStyles.isNotEmpty() || collaborativeVideoIds.isNotEmpty()
}

/**
 * Smart on-device taste profiler that learns each user's preferred languages,
 * favorite artists, and music genres/styles from listening history (play count + recency),
 * Firebase-synced liked songs, custom playlists, and dislikes.
 */
object UserTasteAnalyzer {

    private data class LanguageRule(
        val id: String,
        val label: String,
        val scriptRegex: Regex?,
        val keywordRegex: Regex,
        val artistHints: Regex? = null
    )

    private data class StyleRule(
        val option: TasteStyleOption,
        val pattern: Regex
    )

    private val LANGUAGE_LABEL_MAP: Map<String, String> =
        MUSIC_LANGUAGE_OPTIONS.associate { it.id to it.label }

    private val LANGUAGE_RULES: List<LanguageRule> = listOf(
        LanguageRule(
            id = "bengali",
            label = "Bengali",
            scriptRegex = Regex("[\\u0980-\\u09FF]"),
            keywordRegex = Regex(
                "\\b(bengali|bangla|kolkata|dhaka|rabindra|nazrul|adhunik|baul|bhalobasha|bhalobashi|tumi|ami|tomake|moner|premer|chokher|hridoy|gaan|ekla|swapno|bristi|tollywood|bangladeshi)\\b",
                RegexOption.IGNORE_CASE
            ),
            artistHints = Regex(
                "\\b(anupam roy|rupam islam|fossils|nachiketa|anjan dutt|tahsan|habib wahid|minar rahman|imran mahmudul|artcell|warfaze|shironamhin|james|nagar baul|arnob|kabir suman|lagnajita|iman chakraborty|somlata|jeeth ganguli|jeet gannguli|srikanto acharya|kishore kumar bangla|hemanta mukherjee|manna dey|subhamita|mahtim sakib|tanveer evan|muza|pritom hasan|sheikh sadi|avash|ashking|shaan bangla)\\b",
                RegexOption.IGNORE_CASE
            )
        ),
        LanguageRule(
            id = "hindi",
            label = "Hindi",
            scriptRegex = Regex("[\\u0900-\\u097F]"),
            keywordRegex = Regex(
                "\\b(hindi|bollywood|desi|ishq|pyar|pyaar|mohabbat|dil|tum|tumhi|tera|mera|tere|mere|sanam|jaan|zindagi|khuda|yaad|channa|kesariya|raataan|lambiyan|kabira|aashiqui|filmi|gaana|sufi hindi)\\b",
                RegexOption.IGNORE_CASE
            ),
            artistHints = Regex(
                "\\b(arijit singh|atif aslam|shreya ghoshal|jubin nautiyal|pritam|vishal mishra|darshan raval|armaan malik|sonu nigam|alka yagnik|udit narayan|kumar sanu|neha kakkar|badshah|yo yo honey singh|sachet tandon|parampara|anuv jain|b praak|vishal-shekhar|amit trivedi|a\\.r\\. rahman|ar rahman|mithoon|mohit chauhan|rahat fateh ali khan|tulsi kumar|sunidhi chauhan|kk|shaan|kailash kher|papon|palak muchhal|asees kaur|steven|stebin ben|shilpa rao|king|mc stan|divine|raftaar|krsna)\\b",
                RegexOption.IGNORE_CASE
            )
        ),
        LanguageRule(
            id = "punjabi",
            label = "Punjabi",
            scriptRegex = Regex("[\\u0A00-\\u0A7F]"),
            keywordRegex = Regex(
                "\\b(punjabi|pollywood|bhangra|jatt|mutiyaar|kudi|gabru|patiala|sohneya|sohn[iy]e|pind|chandigarh|velly|yaari|mahiyan|ve|ni|sajna)\\b",
                RegexOption.IGNORE_CASE
            ),
            artistHints = Regex(
                "\\b(sidhu moose wala|diljit dosanjh|karan aujla|ap dhillon|shubh|guru randhawa|harrdy sandhu|ammy virk|jass manak|jassie gill|parmish verma|babbu maan|gippy grewal|garry sandhu|nimrat khaira|sunanda sharma|mankirt aulakh|bohemia|talwiinder|cheema y|navaan sandhu|arjan dhillon)\\b",
                RegexOption.IGNORE_CASE
            )
        ),
        LanguageRule(
            id = "tamil",
            label = "Tamil",
            scriptRegex = Regex("[\\u0B80-\\u0BFF]"),
            keywordRegex = Regex(
                "\\b(tamil|kollywood|kaadhal|kadhal|uyire|anbe|kannamma|nenje|mazhai|chennai|kuthu)\\b",
                RegexOption.IGNORE_CASE
            ),
            artistHints = Regex(
                "\\b(anirudh ravichander|yuvan shankar raja|ilayaraja|ilaiyaraaja|sid sriram|harris jayaraj|g\\.v\\. prakash|santhosh narayanan|dhanush|chinmayi|karthik|haricharan|pradeep kumar|jonita gandhi)\\b",
                RegexOption.IGNORE_CASE
            )
        ),
        LanguageRule(
            id = "telugu",
            label = "Telugu",
            scriptRegex = Regex("[\\u0C00-\\u0C7F]"),
            keywordRegex = Regex(
                "\\b(telugu|tollywood|prema|manasu|ninnu|naa|oka|cheliya|hyderabad)\\b",
                RegexOption.IGNORE_CASE
            ),
            artistHints = Regex(
                "\\b(devi sri prasad|thaman s|m\\.m\\. keeravani|hesam abdul wahab|anurag kulkarni|mangli|arm|s\\.p\\. balasubrahmanyam|chitra)\\b",
                RegexOption.IGNORE_CASE
            )
        ),
        LanguageRule(
            id = "marathi",
            label = "Marathi",
            scriptRegex = null,
            keywordRegex = Regex("\\b(marathi|lavani|zingaat|sairat|majha|tujha|pune|maharashtra)\\b", RegexOption.IGNORE_CASE),
            artistHints = Regex("\\b(ajay-atul|ajay atul|avadhoot gupte|bela shende|swapnil bandodkar)\\b", RegexOption.IGNORE_CASE)
        ),
        LanguageRule(
            id = "bhojpuri",
            label = "Bhojpuri",
            scriptRegex = null,
            keywordRegex = Regex("\\b(bhojpuri|bihari|patna|chhath|holi bhojpuri)\\b", RegexOption.IGNORE_CASE),
            artistHints = Regex("\\b(pawan singh|khesari lal yadav|nirahua|shilpi raj|neelkamal singh|ritesh pandey)\\b", RegexOption.IGNORE_CASE)
        ),
        LanguageRule(
            id = "urdu",
            label = "Urdu",
            scriptRegex = Regex("[\\u0600-\\u06FF]"),
            keywordRegex = Regex("\\b(urdu|ghazal|qawwali|coke studio|pakistani|pasoori|kahani suno)\\b", RegexOption.IGNORE_CASE),
            artistHints = Regex("\\b(nusrat fateh ali khan|kaifi khalil|ali sethi|shae gill|asrar|abida parveen|hasan raheem|young stunners|talha anjum|talhah yunus|asim azhar|bilal saeed|momina mustehsan|strings|jal)\\b", RegexOption.IGNORE_CASE)
        ),
        LanguageRule(
            id = "arabic",
            label = "Arabic",
            scriptRegex = Regex("[\\u0600-\\u06FF]"),
            keywordRegex = Regex("\\b(arabic|habibi|khaleeji|egyptian|lebanese|dabke|oud)\\b", RegexOption.IGNORE_CASE),
            artistHints = Regex("\\b(amr diab|nancy ajram|elissa|saad lamjarred|tamer hosny|fairuz|sherine)\\b", RegexOption.IGNORE_CASE)
        ),
        LanguageRule(
            id = "spanish",
            label = "Spanish",
            scriptRegex = null,
            keywordRegex = Regex("\\b(spanish|espa[nñ]ol|latino|latin|reggaeton|bachata|salsa|coraz[oó]n|amor|bailando|despacito)\\b", RegexOption.IGNORE_CASE),
            artistHints = Regex("\\b(bad bunny|j balvin|shakira|maluma|karol g|daddy yankee|ozuna|feid|rauw alejandro|peso pluma|enrique iglesias|rosal[ií]a)\\b", RegexOption.IGNORE_CASE)
        ),
        LanguageRule(
            id = "korean",
            label = "Korean",
            scriptRegex = Regex("[\\uAC00-\\uD7AF\\u1100-\\u11FF]"),
            keywordRegex = Regex("\\b(korean|k-pop|kpop|kdrama|k-drama|seoul|ost korean)\\b", RegexOption.IGNORE_CASE),
            artistHints = Regex("\\b(bts|blackpink|jung kook|jungkook|jimin|v|twice|stray kids|newjeans|exo|seventeen|aespa|ive|le sserafim|iu|enhypen|txt|bigbang|g-dragon)\\b", RegexOption.IGNORE_CASE)
        ),
        LanguageRule(
            id = "japanese",
            label = "Japanese",
            scriptRegex = Regex("[\\u3040-\\u30FF\\u4E00-\\u9FAF]"),
            keywordRegex = Regex("\\b(japanese|j-pop|jpop|anime|opening|ending|tokyo|city pop)\\b", RegexOption.IGNORE_CASE),
            artistHints = Regex("\\b(yoasobi|kenshi yonezu|ado|lisa|aimyon|fujii kaze|official hige dandism|radwimps|eve|vaundy|king gnu|mrs\\. green apple)\\b", RegexOption.IGNORE_CASE)
        ),
        LanguageRule(
            id = "english",
            label = "English",
            scriptRegex = null,
            keywordRegex = Regex("\\b(english|billboard|hollywood|american|uk top|british)\\b", RegexOption.IGNORE_CASE),
            artistHints = Regex(
                "\\b(the weeknd|taylor swift|ed sheeran|billie eilish|drake|eminem|justin bieber|dua lipa|ariana grande|bruno mars|coldplay|imagine dragons|linkin park|alan walker|marshmello|chainsmokers|post malone|travis scott|kendrick lamar|sza|lana del rey|sabrina carpenter|olivia rodrigo|shawn mendes|charlie puth|maroon 5|adele|rihanna|beyonc[eé]|kanye west|weeknd|harry styles|doja cat|arctic monkeys|cigarettes after sex|djo|benson boone|teddy swims)\\b",
                RegexOption.IGNORE_CASE
            )
        )
    )

    private val STYLE_RULES: List<StyleRule> = listOf(
        StyleRule(
            TasteStyleOption("romantic", "Romantic", "romantic love songs"),
            Regex("\\b(romantic|love|ishq|pyar|pyaar|prem|bhalobasha|mohabbat|dil|heart|valentine|ballad|moner|tumi|sanam|crush|couple)\\b", RegexOption.IGNORE_CASE)
        ),
        StyleRule(
            TasteStyleOption("sad", "Soulful & Sad", "sad soulful heartbreak songs"),
            Regex("\\b(sad|heartbreak|broken|bewafa|judai|lonely|tears|dukkho|biraha|viraha|dard|pain|alone|cry|melancholy|emotional)\\b", RegexOption.IGNORE_CASE)
        ),
        StyleRule(
            TasteStyleOption("lofi", "Lo-Fi & Chill", "lofi slowed reverb chill songs"),
            Regex("\\b(lo-fi|lofi|slowed|reverb|chill|chillhop|acoustic|unplugged|soft|ambient|study|calm|sleep|midnight|rain)\\b", RegexOption.IGNORE_CASE)
        ),
        StyleRule(
            TasteStyleOption("party", "Party & Dance", "party dance club dj remix hits"),
            Regex("\\b(party|dance|club|dj|remix|mashup|edm|bass|house|trance|bhangra|disco|floor|rave|groove)\\b", RegexOption.IGNORE_CASE)
        ),
        StyleRule(
            TasteStyleOption("hiphop", "Hip-Hop & Rap", "hip hop rap trap songs"),
            Regex("\\b(rap|hip-hop|hip hop|trap|drill|cypher|freestyle|phonk|bars|gangsta|rnb|r&b)\\b", RegexOption.IGNORE_CASE)
        ),
        StyleRule(
            TasteStyleOption("rock", "Rock & Band", "rock band indie guitar songs"),
            Regex("\\b(rock|band|metal|punk|grunge|guitar|indie|alternative|anthem|live concert)\\b", RegexOption.IGNORE_CASE)
        ),
        StyleRule(
            TasteStyleOption("folk_sufi", "Folk & Sufi", "sufi folk ghazal acoustic songs"),
            Regex("\\b(sufi|qawwali|ghazal|folk|baul|rabindra|classical|devotional|bhajan|kirtan|coke studio|traditional)\\b", RegexOption.IGNORE_CASE)
        ),
        StyleRule(
            TasteStyleOption("retro", "Classic & 90s", "90s retro evergreen classic hit songs"),
            Regex("\\b(90s|80s|70s|retro|classic|old|evergreen|golden|nostalgia|vintage|remastered)\\b", RegexOption.IGNORE_CASE)
        ),
        StyleRule(
            TasteStyleOption("workout", "High Energy", "workout gym energetic pump up songs"),
            Regex("\\b(workout|gym|energy|energetic|motivation|pump|cardio|beast|hardstyle|power)\\b", RegexOption.IGNORE_CASE)
        )
    )

    private val NON_ARTIST_TOKENS = setOf(
        "unknown artist",
        "various artists",
        "t-series",
        "sony music india",
        "zee music company",
        "saregama music",
        "tips official",
        "yrf",
        "svf",
        "svf music",
        "cd choice",
        "g series",
        "eagle music",
        "speed records",
        "vevo",
        "official",
        "music",
        "records"
    )

    fun buildProfile(
        libraryState: UserLibraryState,
        selectedLanguages: List<String>,
        activeTrack: QueueTrack? = null,
        collaborative: CollaborativeRecommendationResult? = null,
        nowMs: Long = System.currentTimeMillis()
    ): UserTasteProfile {
        val langScores = HashMap<String, Double>()
        val styleScores = HashMap<String, Double>()
        val artistScores = HashMap<String, Double>()
        val artistDisplayName = HashMap<String, String>()
        val trackScores = HashMap<String, Double>()
        val heavilyPlayed = HashSet<String>()

        val normalizedExplicitLangs = selectedLanguages
            .map { it.trim().lowercase() }
            .filter { it in LANGUAGE_LABEL_MAP }
            .distinct()

        // Explicit language settings always receive top priority boost
        normalizedExplicitLangs.forEachIndexed { idx, id ->
            langScores[id] = (langScores[id] ?: 0.0) + (30.0 - idx * 1.5).coerceAtLeast(18.0)
        }

        val dislikedIds = libraryState.dislikedIds
        val dislikedArtistKeys = HashSet<String>()
        libraryState.dislikedTracks.forEach { track ->
            extractArtistNames(track).forEach { artist ->
                dislikedArtistKeys.add(artist.lowercase())
            }
        }

        fun ingestTrack(track: QueueTrack, weight: Double) {
            if (track.videoId in dislikedIds || weight <= 0.0) return
            trackScores[track.videoId] = (trackScores[track.videoId] ?: 0.0) + weight

            val combinedText = buildTrackText(track)
            val artists = extractArtistNames(track)
            val artistBlob = artists.joinToString(" ")

            // 1. Artist affinity
            artists.forEachIndexed { idx, artist ->
                val norm = artist.lowercase()
                if (norm in dislikedArtistKeys || norm in NON_ARTIST_TOKENS || norm.length < 2) return@forEachIndexed
                val primaryFactor = if (idx == 0) 1.0 else 0.55
                artistScores[norm] = (artistScores[norm] ?: 0.0) + weight * primaryFactor
                artistDisplayName.putIfAbsent(norm, artist)
            }

            // 2. Language detection
            val detectedLangs = detectLanguages(combinedText, artistBlob)
            detectedLangs.forEach { (langId, confidence) ->
                langScores[langId] = (langScores[langId] ?: 0.0) + weight * confidence
            }

            // 3. Genre / Style detection
            val detectedStyles = detectStyles(combinedText)
            detectedStyles.forEach { style ->
                styleScores[style.id] = (styleScores[style.id] ?: 0.0) + weight
            }
        }

        // Listening history (playCount + recency + actual play duration / completion ratio)
        libraryState.history.forEach { entry ->
            val ageHours = ((nowMs - entry.playedAtMs).coerceAtLeast(0L)).toDouble() / 3_600_000.0
            val recencyBoost = when {
                ageHours <= 24.0 -> 3.2
                ageHours <= 24.0 * 7 -> 1.8
                ageHours <= 24.0 * 30 -> 0.8
                else -> 0.35
            }
            val countWeight = (entry.playCount.coerceIn(1, 25)).toDouble() * 1.65 +
                ln((entry.playCount + 1).toDouble()) * 1.4
            val durationMs = (entry.track.durationSeconds?.toLong() ?: 0L) * 1000L
            val totalPlayedMs = entry.totalPlayedMs.coerceAtLeast(0L)
            val engagementMultiplier = when {
                totalPlayedMs <= 0L -> 1.0 // Legacy entry without duration telemetry
                totalPlayedMs < 20_000L && entry.playCount == 1 -> 0.35 // Quick skip
                durationMs > 0L -> {
                    val avgListenMs = totalPlayedMs.toDouble() / entry.playCount.coerceAtLeast(1)
                    val completionRatio = (avgListenMs / durationMs.toDouble()).coerceIn(0.0, 2.0)
                    when {
                        completionRatio >= 0.85 -> 1.65
                        completionRatio >= 0.50 -> 1.35
                        completionRatio >= 0.25 -> 1.05
                        else -> 0.55
                    }
                }
                else -> {
                    val avgListenSec = (totalPlayedMs / 1000.0) / entry.playCount.coerceAtLeast(1)
                    when {
                        avgListenSec >= 180.0 -> 1.6
                        avgListenSec >= 90.0 -> 1.3
                        avgListenSec >= 45.0 -> 1.05
                        else -> 0.6
                    }
                }
            }
            val sustainedMinutesBonus = (totalPlayedMs.toDouble() / 180_000.0).coerceAtMost(4.5) * 0.9
            if (entry.playCount >= 3 || totalPlayedMs >= 300_000L) {
                heavilyPlayed.add(entry.track.videoId)
            }
            ingestTrack(entry.track, ((countWeight + recencyBoost) * engagementMultiplier) + sustainedMinutesBonus)
        }

        // Liked tracks (explicit strong preference, synced via Firebase Firestore)
        libraryState.likedTracks.forEachIndexed { idx, track ->
            val recencyRankBoost = (1.5 - idx * 0.05).coerceAtLeast(0.4)
            ingestTrack(track, 5.5 + recencyRankBoost)
        }

        // Custom playlists (curated intent)
        libraryState.playlists.forEach { playlist ->
            playlist.tracks.take(30).forEach { track ->
                ingestTrack(track, 2.2)
            }
        }

        // Active track (current listening session context)
        if (activeTrack != null) {
            ingestTrack(activeTrack, 3.6)
        }

        // Collaborative filtering signals from listeners with similar taste
        if (collaborative != null && collaborative.isNotEmpty) {
            collaborative.recommendedArtists.forEachIndexed { idx, rawArtist ->
                val norm = rawArtist.trim().lowercase()
                if (norm.length >= 2 && norm !in dislikedArtistKeys && norm !in NON_ARTIST_TOKENS) {
                    val collabWeight = (2.8 - idx * 0.3).coerceAtLeast(1.2)
                    artistScores[norm] = (artistScores[norm] ?: 0.0) + collabWeight
                    artistDisplayName.putIfAbsent(norm, rawArtist.trim().split(" ").joinToString(" ") { w ->
                        w.replaceFirstChar { it.uppercase() }
                    })
                }
            }
            collaborative.recommendedStyles.forEachIndexed { idx, styleId ->
                val norm = styleId.trim().lowercase()
                if (norm.isNotEmpty()) {
                    styleScores[norm] = (styleScores[norm] ?: 0.0) + (2.0 - idx * 0.3).coerceAtLeast(0.8)
                }
            }
        }

        val sortedLangs = langScores.entries
            .filter { it.value >= 2.2 }
            .sortedByDescending { it.value }
            .map { it.key }
            .take(3)

        val styleRuleMap = STYLE_RULES.associate { it.option.id to it.option }
        val sortedStyles = styleScores.entries
            .filter { it.value >= 2.0 }
            .sortedByDescending { it.value }
            .mapNotNull { styleRuleMap[it.key] }
            .take(3)

        val sortedArtists = artistScores.entries
            .filter { it.value >= 2.2 }
            .sortedByDescending { it.value }
            .mapNotNull { artistDisplayName[it.key] }
            .take(6)

        val topSeeds = trackScores.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .filter { it.isNotBlank() && it !in dislikedIds }
            .take(3)

        val queries = buildPersonalizedQueries(
            topLanguages = sortedLangs,
            topStyles = sortedStyles,
            topArtists = sortedArtists
        )

        val summary = buildSummarySubtitle(
            explicitLanguages = selectedLanguages,
            topLanguages = sortedLangs,
            topStyles = sortedStyles,
            topArtists = sortedArtists
        )

        val collabVids = collaborative?.recommendedVideoIds
            ?.filter { it.isNotBlank() && it !in dislikedIds }
            .orEmpty()
        val matchedCount = collaborative?.matchedListenerCount ?: 0
        val effectiveSummary = when {
            matchedCount > 0 && !summary.isNullOrBlank() -> "$summary · $matchedCount similar ${if (matchedCount == 1) "listener" else "listeners"}"
            matchedCount > 0 -> "Tuned with $matchedCount similar ${if (matchedCount == 1) "listener" else "listeners"}"
            else -> summary
        }

        val signature = buildString {
            append(normalizedExplicitLangs.joinToString(","))
            append('|')
            append(sortedLangs.joinToString(","))
            append('|')
            append(sortedStyles.take(2).joinToString(",") { it.id })
            append('|')
            append(sortedArtists.take(3).joinToString(",") { it.lowercase() })
            append('|')
            append(topSeeds.firstOrNull().orEmpty())
            append('|')
            append(collabVids.firstOrNull().orEmpty())
        }

        return UserTasteProfile(
            explicitLanguages = normalizedExplicitLangs,
            topLanguages = sortedLangs,
            languageWeights = langScores,
            topStyles = sortedStyles,
            styleWeights = styleScores,
            topArtists = sortedArtists,
            artistWeights = artistScores,
            dislikedArtists = dislikedArtistKeys,
            dislikedVideoIds = dislikedIds,
            likedVideoIds = libraryState.likedIds,
            heavilyPlayedVideoIds = heavilyPlayed,
            seedVideoIds = topSeeds,
            personalizedQueries = queries,
            collaborativeVideoIds = collabVids,
            matchedListenerCount = matchedCount,
            summarySubtitle = effectiveSummary,
            signature = signature
        )
    }

    /**
     * Scores and re-orders candidate tracks so songs matching the user's preferred
     * languages (prioritizing most-viewed / most-played hits), favorite artists, and dominant
     * styles rise smartly to the top, while preventing any single artist or single language
     * from monopolizing the top slots when multiple languages are selected.
     */
    fun rankAndDiversify(
        items: List<MusicSearchItem>,
        profile: UserTasteProfile?,
        maxSameArtistInTop: Int = 2
    ): List<MusicSearchItem> {
        if (profile == null || !profile.hasPersonalization || items.size <= 1) {
            return if (profile != null && profile.dislikedVideoIds.isNotEmpty()) {
                items.filter { it.videoId == null || it.videoId !in profile.dislikedVideoIds }
            } else items
        }

        val explicitSet = profile.explicitLanguages.toSet()
        val hasExplicitLangs = explicitSet.isNotEmpty()
        val maxLangW = (profile.languageWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        val maxStyleW = (profile.styleWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        val maxArtistW = (profile.artistWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)

        data class ScoredItem(
            val item: MusicSearchItem,
            val primaryArtistKey: String,
            val matchedExplicitLang: String?,
            val score: Double,
            val viewCount: Long,
            val originalIndex: Int
        )

        val scored = items.mapIndexedNotNull { index, item ->
            val vid = item.videoId
            if (vid != null && vid in profile.dislikedVideoIds) return@mapIndexedNotNull null

            val artists = extractArtistNames(item)
            val primaryArtistKey = artists.firstOrNull()?.lowercase().orEmpty()
            val text = buildItemText(item)
            val artistBlob = artists.joinToString(" ")

            var score = 0.0

            // 1. Language match (strongest signal so user's preferred languages lead)
            val detectedLangs = detectLanguages(text, artistBlob)
            var bestLangScore = 0.0
            var matchedExplicitLang: String? = null
            var matchedExplicitConf = 0.0
            for ((langId, conf) in detectedLangs) {
                val w = profile.languageWeights[langId] ?: 0.0
                if (w > 0.0) {
                    val normalized = (w / maxLangW) * conf
                    if (normalized > bestLangScore) bestLangScore = normalized
                }
                if (langId in explicitSet && conf > matchedExplicitConf) {
                    matchedExplicitConf = conf
                    matchedExplicitLang = langId
                }
            }
            score += bestLangScore * if (hasExplicitLangs) 42.0 else 36.0

            // Penalize tracks detected as an unrelated explicit language when the user selected specific languages
            if (hasExplicitLangs && detectedLangs.isNotEmpty() && matchedExplicitLang == null) {
                score -= 24.0
            }

            // 2. View / Play count popularity boost (most-viewed hits rise cleanly to the top)
            val viewCount = extractItemViewCount(item)
            if (viewCount > 0L) {
                val logPopularity = (ln(viewCount.toDouble() + 1.0) - 6.0).coerceAtLeast(0.0)
                score += logPopularity * if (hasExplicitLangs) 3.4 else 1.2
            }

            // 3. Favorite artist affinity (or penalty for disliked artists)
            var bestArtistScore = 0.0
            var isDislikedArtist = false
            for (artist in artists) {
                val key = artist.lowercase()
                if (key in profile.dislikedArtists) {
                    isDislikedArtist = true
                }
                val w = profile.artistWeights[key] ?: continue
                val normalized = w / maxArtistW
                if (normalized > bestArtistScore) bestArtistScore = normalized
            }
            if (isDislikedArtist) {
                score -= 45.0
            } else {
                score += bestArtistScore * 28.0
            }

            // 4. Genre / Style match
            val detectedStyles = detectStyles(text)
            var bestStyleScore = 0.0
            for (style in detectedStyles) {
                val w = profile.styleWeights[style.id] ?: continue
                val normalized = w / maxStyleW
                if (normalized > bestStyleScore) bestStyleScore = normalized
            }
            score += bestStyleScore * 18.0

            // 5. Mild freshness balance without hiding blockbuster tracks when languages are explicitly selected
            if (!hasExplicitLangs) {
                if (vid != null && vid in profile.heavilyPlayedVideoIds) {
                    score -= 6.0
                } else if (vid != null && vid in profile.likedVideoIds) {
                    score -= 2.5
                }
            }

            // 6. Gentle preservation of upstream relevance ordering
            score += (1.0 - (index.toDouble() / (items.size + 4))) * 6.0

            ScoredItem(item, primaryArtistKey, matchedExplicitLang, score, viewCount, index)
        }.sortedWith(
            compareByDescending<ScoredItem> { it.score }
                .thenByDescending { it.viewCount }
                .thenBy { it.originalIndex }
        )

        // Diversity pass: prevent one artist OR one language from monopolizing the top slots
        val topPick = mutableListOf<MusicSearchItem>()
        val overflow = mutableListOf<MusicSearchItem>()
        val artistCounts = HashMap<String, Int>()
        val langCounts = HashMap<String, Int>()
        val multiLangCapWindow = maxOf(10, profile.explicitLanguages.size * 3)
        val maxPerLangInTop = if (profile.explicitLanguages.size > 1) {
            ((multiLangCapWindow + profile.explicitLanguages.size - 1) / profile.explicitLanguages.size).coerceAtLeast(2)
        } else Int.MAX_VALUE

        for (entry in scored) {
            val artistKey = entry.primaryArtistKey
            val langKey = entry.matchedExplicitLang
            if (topPick.size < multiLangCapWindow) {
                val aCount = if (artistKey.isNotEmpty()) artistCounts[artistKey] ?: 0 else 0
                val lCount = if (langKey != null && topPick.size < multiLangCapWindow) langCounts[langKey] ?: 0 else 0
                if ((artistKey.isNotEmpty() && aCount >= maxSameArtistInTop && topPick.size < 10) ||
                    (langKey != null && lCount >= maxPerLangInTop)
                ) {
                    overflow.add(entry.item)
                    continue
                }
                if (artistKey.isNotEmpty()) artistCounts[artistKey] = aCount + 1
                if (langKey != null) langCounts[langKey] = lCount + 1
            }
            topPick.add(entry.item)
        }

        return topPick + overflow
    }

    fun detectLanguages(text: String, artistBlob: String): List<Pair<String, Double>> {
        if (text.isBlank()) return emptyList()
        val matches = mutableListOf<Pair<String, Double>>()

        for (rule in LANGUAGE_RULES) {
            var confidence = 0.0
            if (rule.scriptRegex != null && rule.scriptRegex.containsMatchIn(text)) {
                confidence = maxOf(confidence, 1.0)
            }
            if (rule.artistHints != null && artistBlob.isNotBlank() && rule.artistHints.containsMatchIn(artistBlob)) {
                confidence = maxOf(confidence, 0.92)
            }
            if (rule.keywordRegex.containsMatchIn(text)) {
                confidence = maxOf(confidence, 0.85)
            }
            if (confidence > 0.0) {
                matches.add(rule.id to confidence)
            }
        }

        // Disambiguate Devanagari script between Hindi, Marathi, Bhojpuri
        val hasHindi = matches.any { it.first == "hindi" }
        val hasMarathi = matches.any { it.first == "marathi" }
        val hasBhojpuri = matches.any { it.first == "bhojpuri" }
        if (hasHindi && (hasMarathi || hasBhojpuri)) {
            matches.removeAll { it.first == "hindi" }
        }

        // Disambiguate Arabic script between Urdu and Arabic
        val hasUrdu = matches.any { it.first == "urdu" }
        val hasArabic = matches.any { it.first == "arabic" }
        if (hasUrdu && hasArabic) {
            val urduExplicit = LANGUAGE_RULES.first { it.id == "urdu" }.let { r ->
                r.keywordRegex.containsMatchIn(text) || (r.artistHints?.containsMatchIn(artistBlob) == true)
            }
            val arabicExplicit = LANGUAGE_RULES.first { it.id == "arabic" }.let { r ->
                r.keywordRegex.containsMatchIn(text) || (r.artistHints?.containsMatchIn(artistBlob) == true)
            }
            if (urduExplicit && !arabicExplicit) matches.removeAll { it.first == "arabic" }
            else if (arabicExplicit && !urduExplicit) matches.removeAll { it.first == "urdu" }
        }

        // Fallback: if purely Latin script with no regional indicators and recognizable English words
        if (matches.isEmpty() && LATIN_ENGLISH_HINT_REGEX.containsMatchIn(text)) {
            matches.add("english" to 0.6)
        }

        return matches
    }

    fun detectStyles(text: String): List<TasteStyleOption> {
        if (text.isBlank()) return emptyList()
        return STYLE_RULES.mapNotNull { rule ->
            if (rule.pattern.containsMatchIn(text)) rule.option else null
        }
    }

    private fun buildPersonalizedQueries(
        topLanguages: List<String>,
        topStyles: List<TasteStyleOption>,
        topArtists: List<String>
    ): List<String> {
        val queries = LinkedHashSet<String>()
        val primaryLangLabel = topLanguages.firstOrNull()?.let { LANGUAGE_LABEL_MAP[it] }.orEmpty()
        val secondaryLangLabel = topLanguages.getOrNull(1)?.let { LANGUAGE_LABEL_MAP[it] }.orEmpty()
        val primaryStyle = topStyles.firstOrNull()
        val primaryArtist = topArtists.firstOrNull().orEmpty()
        val secondaryArtist = topArtists.getOrNull(1).orEmpty()

        // 1. Primary language + dominant style (most targeted combo)
        if (primaryLangLabel.isNotEmpty() && primaryStyle != null) {
            queries.add("$primaryLangLabel ${primaryStyle.searchTerms}")
        }
        // 2. Top artist neighborhood + language
        if (primaryArtist.isNotEmpty()) {
            val langSuffix = if (primaryLangLabel.isNotEmpty()) " $primaryLangLabel" else ""
            queries.add("$primaryArtist$langSuffix hit songs mix")
        }
        // 3. Secondary artist or secondary language + style
        if (secondaryArtist.isNotEmpty()) {
            queries.add("$secondaryArtist best songs audio")
        }
        if (secondaryLangLabel.isNotEmpty()) {
            val styleSuffix = primaryStyle?.searchTerms ?: "trending hit songs"
            queries.add("$secondaryLangLabel $styleSuffix")
        }
        // 4. Pure language trending fallback if only language was detected
        if (primaryLangLabel.isNotEmpty() && queries.size < 2) {
            queries.add("$primaryLangLabel top hit songs audio")
        }
        // 5. Pure style fallback if only style was detected
        if (primaryStyle != null && queries.isEmpty()) {
            queries.add(primaryStyle.searchTerms)
        }

        return queries.take(4).toList()
    }

    private fun buildSummarySubtitle(
        explicitLanguages: List<String>,
        topLanguages: List<String>,
        topStyles: List<TasteStyleOption>,
        topArtists: List<String>
    ): String? {
        val parts = mutableListOf<String>()
        val langLimit = if (explicitLanguages.isNotEmpty()) explicitLanguages.size else 2
        val langLabels = (explicitLanguages.ifEmpty { topLanguages.take(2) })
            .mapNotNull { LANGUAGE_LABEL_MAP[it.trim().lowercase()] }
            .distinct()
            .take(langLimit)

        if (langLabels.isNotEmpty()) {
            parts.add(langLabels.joinToString(" & "))
        }
        topStyles.firstOrNull()?.let { parts.add(it.label) }
        if (parts.size < 2) {
            topArtists.firstOrNull()?.let { parts.add(it) }
        }
        return when {
            parts.isEmpty() -> null
            explicitLanguages.isNotEmpty() -> "Most viewed · ${parts.joinToString(" · ")}"
            else -> "For you · ${parts.joinToString(" · ")}"
        }
    }

    private fun buildTrackText(track: QueueTrack): String = buildString {
        append(track.title).append(' ')
        append(track.artist).append(' ')
        track.album?.name?.let { append(it).append(' ') }
        track.artists.forEach { append(it.name).append(' ') }
    }

    private fun buildItemText(item: MusicSearchItem): String = buildString {
        append(item.title).append(' ')
        append(item.subtitle).append(' ')
        item.album?.name?.let { append(it).append(' ') }
        item.artists.forEach { append(it.name).append(' ') }
    }

    private fun extractArtistNames(track: QueueTrack): List<String> {
        val raw = mutableListOf<String>()
        track.artists.forEach { if (it.name.isNotBlank()) raw.add(it.name) }
        if (raw.isEmpty() && track.artist.isNotBlank()) {
            raw.addAll(splitArtists(track.artist))
        }
        return raw.flatMap(::splitArtists).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
    }

    private fun extractArtistNames(item: MusicSearchItem): List<String> {
        val raw = mutableListOf<String>()
        item.artists.forEach { if (it.name.isNotBlank()) raw.add(it.name) }
        if (raw.isEmpty() && item.subtitle.isNotBlank()) {
            val firstSegment = item.subtitle.substringBefore("•").substringBefore("·").trim()
            if (firstSegment.isNotBlank()) raw.addAll(splitArtists(firstSegment))
        }
        return raw.flatMap(::splitArtists).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
    }

    fun parseViewCount(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val normalized = raw
            .replace(THOUSANDS_COMMA_REGEX, "")
            .trim()
        val match = VIEW_COUNT_NUMBER_REGEX.find(normalized) ?: return 0L
        val number = match.groupValues[1].toDoubleOrNull() ?: return 0L
        val suffix = match.groupValues[2].uppercase()
        val multiplier = when (suffix) {
            "B" -> 1_000_000_000.0
            "M" -> 1_000_000.0
            "K" -> 1_000.0
            else -> 1.0
        }
        return (number * multiplier).toLong().coerceAtLeast(0L)
    }

    fun extractItemViewCount(item: MusicSearchItem): Long {
        val direct = parseViewCount(item.views)
        if (direct > 0L) return direct
        if (SUBTITLE_VIEWS_HINT_REGEX.containsMatchIn(item.subtitle)) {
            val fromSub = parseViewCount(item.subtitle)
            if (fromSub > 0L) return fromSub
        }
        return 0L
    }

    private fun splitArtists(raw: String): List<String> =
        raw.split(ARTIST_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 }

    private val ARTIST_SPLIT_REGEX = Regex("[,&×]|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bx\\b", RegexOption.IGNORE_CASE)
    private val THOUSANDS_COMMA_REGEX = Regex(",(?=\\d{3}\\b)")
    private val VIEW_COUNT_NUMBER_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*([BMK])?(?=\\s*(?:views?|plays?|listeners?|\\+|$))", RegexOption.IGNORE_CASE)
    private val SUBTITLE_VIEWS_HINT_REGEX = Regex("views?|plays?|listeners?", RegexOption.IGNORE_CASE)
    private val LATIN_ENGLISH_HINT_REGEX = Regex(
        "\\b(the|love|night|heart|baby|you|me|my|your|we|never|always|forever|feel|time|life|dream|dance|stay|away|back|down|light|dark|fire|star|stars|world|home|alone|again|still|broken)\\b",
        RegexOption.IGNORE_CASE
    )
}
