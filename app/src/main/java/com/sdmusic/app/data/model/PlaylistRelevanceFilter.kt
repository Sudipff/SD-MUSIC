package com.sdmusic.app.data.model

import java.util.Locale

enum class PlaylistMood {
    SAD,
    DEVOTIONAL,
    ROMANTIC,
    WORKOUT,
    PARTY,
    CHILL,
    FOCUS,
    SLEEP,
    RAP_HIPHOP
}

enum class PlaylistLanguage(val label: String) {
    HINDI("hindi"),
    BENGALI("bengali"),
    ENGLISH("english"),
    PUNJABI("punjabi"),
    TAMIL("tamil"),
    TELUGU("telugu")
}

data class PlaylistIntent(
    val title: String,
    val moods: Set<PlaylistMood> = emptySet(),
    val languages: Set<PlaylistLanguage> = emptySet()
) {
    val hasConstraints: Boolean
        get() = moods.isNotEmpty() || languages.isNotEmpty()
}

/**
 * Pure Kotlin helper for:
 * 1) Ranking official/curated focused playlists ahead of vague mixed playlists.
 * 2) Optionally filtering out clearly mismatched mood/language songs inside a playlist
 *    (when the user enables "Strict playlist match" in Settings, default OFF).
 * 3) Keeping Endless Queue refills aligned with the active playlist's mood/language.
 */
object PlaylistRelevanceFilter {

    private val OFFICIAL_CURATED_AUTHORS = listOf(
        "youtube music",
        "vevo",
        "topic",
        "t-series",
        "t series",
        "saregama",
        "sony music",
        "zee music",
        "svf",
        "hoichoi",
        "yrf",
        "yash raj",
        "tips official",
        "tips music",
        "shemaroo",
        "verified",
        "aditya music",
        "think music",
        "speed records",
        "ishtar",
        "eros now",
        "universal music",
        "warner music",
        "atlantic records",
        "columbia records",
        "republic records",
        "spotify",
        "apple music",
        "billboard",
        "times music",
        "ultra",
        "angel digital",
        "eskay movies",
        "bengali music",
        "hindi music",
        "bhakti sagar",
        "t-series bhakti",
        "shemaroo bhakti"
    )

    private val VAGUE_MIX_TITLE_PATTERNS = listOf(
        "all in one",
        "all songs mix",
        "mixed songs",
        "random mix",
        "random songs",
        "everything mix",
        "best of everything",
        "all mix",
        "mix tape all",
        "my random",
        "all type",
        "nonstop mix",
        "jukebox mix",
        "mashup mix",
        "multi language",
        "all languages",
        "hindi bengali",
        "bengali hindi",
        "random playlist",
        "fan made"
    )

    private val MOOD_KEYWORDS: Map<PlaylistMood, List<String>> = mapOf(
        PlaylistMood.SAD to listOf(
            "sad", "heartbreak", "heartbroken", "broken heart", "breakup", "break up", "dard",
            "bewafa", "judai", "tanha", "akela", "rona", "aansu", "biraha", "biroho", "koster",
            "koster gaan", "biraher gaan", "dukher gaan", "mon kharap", "dukher", "ekla",
            "bedona", "emotional", "melancholy", "crying", "lonely", "miss you", "yaad", "dukho",
            "sad version", "বিচ্ছেদ", "কষ্টের", "দুঃখের", "বিরহ", "মন খারাপ", "একলা",
            "दर्द", "जुदाई", "बेवफा", "तन्हा", "आंसू", "सैड"
        ),
        PlaylistMood.DEVOTIONAL to listOf(
            "devotional", "bhajan", "aarti", "arti", "mantra", "chalisa", "stotram", "kirtan",
            "bhakti", "shiva", "shiv", "mahadev", "krishna", "radha", "hanuman", "durga",
            "kali", "ganesh", "ganesha", "rama", "ram ", "sita", "vishnu", "narayan",
            "sai baba", "baul", "shyamasangeet", "shyama sangeet", "rabindra sangeet",
            "nazrul geeti", "spiritual", "gospel", "worship", "islamic", "naat", "nasheed",
            "qawwali", "hamd", "quran", "waz", "gojol", "allah", "ramadan", "dua",
            "ভজন", "আরতি", "কীর্তন", "ভক্তি", "শ্যামা সঙ্গীত", "শিব", "কৃষ্ণ", "দুর্গা",
            "কালী", "গজল", "ইসলামিক", "ভক্তিমূলক", "भजन", "आरती", "मंत्र", "चालीसा",
            "भक्ति", "शिव", "महादेव", "कृष्ण", "हनुमान", "दुर्गा", "राम"
        ),
        PlaylistMood.ROMANTIC to listOf(
            "romantic", "romance", "love song", "love songs", "pyaar", "pyar", "ishq",
            "mohabbat", "prem", "premer gaan", "bhalobasha", "valobasha", "bhalobashar",
            "couple", "valentine", "crush", "sweet love", "প্রেমের", "ভালোবাসার", "রোমান্টিক",
            "प्यार", "इश्क", "मोहब्बत", "रोमांटिक"
        ),
        PlaylistMood.WORKOUT to listOf(
            "workout", "work out", "gym", "fitness", "cardio", "running", "beast mode",
            "pump", "training", "lifting", "bodybuilding", "hiit", "pre workout"
        ),
        PlaylistMood.PARTY to listOf(
            "party", "dance", "club", "club mix", "dj", "dj remix", "remix", "banger", "edm",
            "item song", "item number", "shaadi", "wedding dance", "bhangra", "nach", "dhamaka",
            "basanti", "turn up", "festival", "rave", "house music", "bass boosted"
        ),
        PlaylistMood.CHILL to listOf(
            "chill", "lofi", "lo-fi", "relax", "calm", "mellow", "acoustic", "unplugged",
            "slowed", "reverb", "soft songs", "evening vibe", "late night", "coffee"
        ),
        PlaylistMood.FOCUS to listOf(
            "focus", "study", "concentration", "coding", "deep work", "instrumental",
            "ambient", "piano", "reading", "productivity"
        ),
        PlaylistMood.SLEEP to listOf(
            "sleep", "bedtime", "lullaby", "deep sleep", "night calm", "insomnia",
            "white noise", "healing sleep", "sleeping"
        ),
        PlaylistMood.RAP_HIPHOP to listOf(
            "rap", "hip hop", "hip-hop", "drill", "trap", "cypher", "freestyle",
            "gully", "bars", "desi hip hop", "dhh"
        )
    )

    private val LANGUAGE_KEYWORDS: Map<PlaylistLanguage, List<String>> = mapOf(
        PlaylistLanguage.HINDI to listOf("hindi", "bollywood", "desi", "हिन्दी", "हिंदी"),
        PlaylistLanguage.BENGALI to listOf(
            "bengali", "bangla", "bangla gaan", "bangla natok", "dhallywood",
            "kolkata", "svf", "hoichoi", "বাংলা"
        ),
        PlaylistLanguage.ENGLISH to listOf("english", "hollywood", "uk top", "us top", "billboard"),
        PlaylistLanguage.PUNJABI to listOf("punjabi", "pollywood", "bhangra", "ਪੰਜਾਬੀ"),
        PlaylistLanguage.TAMIL to listOf("tamil", "kollywood", "தமிழ்"),
        PlaylistLanguage.TELUGU to listOf("telugu", "tollywood telugu", "తెలుగు")
    )

    // Conservative single-language artist hints to catch Romanized track metadata
    private val ARTIST_LANGUAGE_HINTS: Map<PlaylistLanguage, List<String>> = mapOf(
        PlaylistLanguage.BENGALI to listOf(
            "anupam roy", "rupam islam", "fossils", "nachiketa", "anjan dutt", "kabir suman",
            "subhamita", "lopamudra", "habib wahid", "tahsan", "minar rahman", "nagar baul",
            "ayub bachchu", "lrb", "artcell", "shironamhin", "arnob", "bappa mazumder",
            "pritom hasan", "tanveer evan", "somlata", "iman chakraborty", "srikanta acharya",
            "bhoomi", "cactus", "chandrabindoo", "moheener ghoraguli"
        ),
        PlaylistLanguage.PUNJABI to listOf(
            "karan aujla", "sidhu moose wala", "ap dhillon", "shubh", "ammy virk",
            "jass manak", "harrdy sandhu", "hardy sandhu", "gippy grewal", "babbu maan",
            "amrinder gill", "satinder sartaj", "gurdas maan"
        )
    )

    private val CONFLICTING_MOODS: Map<PlaylistMood, Set<PlaylistMood>> = mapOf(
        PlaylistMood.SAD to setOf(PlaylistMood.PARTY, PlaylistMood.WORKOUT, PlaylistMood.DEVOTIONAL, PlaylistMood.RAP_HIPHOP),
        PlaylistMood.DEVOTIONAL to setOf(PlaylistMood.PARTY, PlaylistMood.WORKOUT, PlaylistMood.RAP_HIPHOP, PlaylistMood.SAD, PlaylistMood.ROMANTIC),
        PlaylistMood.ROMANTIC to setOf(PlaylistMood.WORKOUT, PlaylistMood.DEVOTIONAL, PlaylistMood.RAP_HIPHOP, PlaylistMood.SAD, PlaylistMood.PARTY),
        PlaylistMood.WORKOUT to setOf(PlaylistMood.SAD, PlaylistMood.SLEEP, PlaylistMood.DEVOTIONAL, PlaylistMood.FOCUS),
        PlaylistMood.PARTY to setOf(PlaylistMood.SAD, PlaylistMood.SLEEP, PlaylistMood.DEVOTIONAL, PlaylistMood.FOCUS),
        PlaylistMood.CHILL to setOf(PlaylistMood.WORKOUT, PlaylistMood.PARTY, PlaylistMood.RAP_HIPHOP),
        PlaylistMood.FOCUS to setOf(PlaylistMood.PARTY, PlaylistMood.WORKOUT, PlaylistMood.RAP_HIPHOP),
        PlaylistMood.SLEEP to setOf(PlaylistMood.PARTY, PlaylistMood.WORKOUT, PlaylistMood.RAP_HIPHOP),
        PlaylistMood.RAP_HIPHOP to setOf(PlaylistMood.DEVOTIONAL, PlaylistMood.SLEEP, PlaylistMood.SAD)
    )

    fun detectIntent(
        title: String,
        author: String? = null,
        description: String? = null
    ): PlaylistIntent {
        val combined = normalizeForMatch(listOfNotNull(title, description?.take(140)).joinToString(" "))
        val titleNorm = normalizeForMatch(title)
        val moods = detectMoods(combined)
        val languages = detectLanguages(titleNorm).ifEmpty { detectLanguages(combined) }
        return PlaylistIntent(
            title = title.trim(),
            moods = moods,
            languages = languages
        )
    }

    fun matchesIntent(
        intent: PlaylistIntent,
        trackTitle: String,
        trackArtist: String
    ): Boolean {
        if (!intent.hasConstraints) return true
        val trackText = normalizeForMatch("$trackTitle $trackArtist")

        // 1) Script & explicit language conflict check
        if (intent.languages.isNotEmpty()) {
            val detectedScripts = detectScripts("$trackTitle $trackArtist")
            val allowedScripts = intent.languages.flatMapTo(mutableSetOf()) { scriptsFor(it) }
            if (detectedScripts.isNotEmpty() && allowedScripts.isNotEmpty() && detectedScripts.none { it in allowedScripts }) {
                return false
            }
            val explicitTrackLangs = detectLanguages(trackText) + detectArtistLanguageHints(normalizeForMatch(trackArtist))
            if (explicitTrackLangs.isNotEmpty() && explicitTrackLangs.none { it in intent.languages }) {
                return false
            }
        }

        // 2) Mood conflict check (only rejects clearly opposite tags; keeps ambiguous tracks)
        if (intent.moods.isNotEmpty()) {
            val trackMoods = detectMoods(trackText)
            if (trackMoods.isNotEmpty() && trackMoods.none { it in intent.moods }) {
                val conflicts = intent.moods.flatMapTo(mutableSetOf()) { CONFLICTING_MOODS[it].orEmpty() }
                if (trackMoods.any { it in conflicts }) {
                    return false
                }
            }
        }

        return true
    }

    fun filterTracks(
        details: MusicPlaylistDetails,
        tracks: List<MusicAlbumTrack>
    ): List<MusicAlbumTrack> {
        if (tracks.isEmpty()) return tracks
        val intent = detectIntent(details.title, details.author, details.description)
        if (!intent.hasConstraints) return tracks
        val filtered = tracks.filter { track ->
            val artistText = track.artists.joinToString(" ") { it.name }
            matchesIntent(intent, track.title, artistText)
        }
        return filtered.ifEmpty { tracks }
    }

    fun filterQueueTracks(
        intent: PlaylistIntent,
        tracks: List<QueueTrack>
    ): List<QueueTrack> {
        if (tracks.isEmpty() || !intent.hasConstraints) return tracks
        val filtered = tracks.filter { track ->
            matchesIntent(intent, track.title, track.artist)
        }
        return filtered.ifEmpty { tracks }
    }

    fun buildFallbackSearchQuery(intent: PlaylistIntent): String? {
        if (!intent.hasConstraints) return null
        val langPart = intent.languages.firstOrNull()?.label
        val moodPart = when (intent.moods.firstOrNull()) {
            PlaylistMood.SAD -> "sad songs"
            PlaylistMood.DEVOTIONAL -> "devotional bhajan"
            PlaylistMood.ROMANTIC -> "romantic songs"
            PlaylistMood.WORKOUT -> "workout gym songs"
            PlaylistMood.PARTY -> "party dance songs"
            PlaylistMood.CHILL -> "chill lofi songs"
            PlaylistMood.FOCUS -> "focus study instrumental"
            PlaylistMood.SLEEP -> "sleep relaxing music"
            PlaylistMood.RAP_HIPHOP -> "rap hip hop songs"
            null -> "songs"
        }
        return listOfNotNull(langPart, moodPart).joinToString(" ").trim().ifBlank { null }
    }

    /**
     * Higher score = official/curated playlist or focused single-category playlist.
     * Lower score = vague mixed user playlist.
     */
    fun scorePlaylistAuthority(item: MusicSearchItem): Int {
        val subtitleNorm = normalizeForMatch(item.subtitle)
        val titleNorm = normalizeForMatch(item.title)
        val artistsNorm = normalizeForMatch(item.artists.joinToString(" ") { it.name })
        val authorBlob = "$subtitleNorm $artistsNorm"
        var score = 0

        if (OFFICIAL_CURATED_AUTHORS.any { authorBlob.contains(it) }) {
            score += 40
        }
        if (authorBlob.contains("official")) {
            score += 12
        }

        val intent = detectIntent(item.title, item.subtitle)
        if (intent.languages.size == 1) score += 10
        if (intent.languages.size > 1) score -= 14
        if (intent.moods.size == 1) score += 12
        if (intent.moods.size > 2) score -= 12

        if (VAGUE_MIX_TITLE_PATTERNS.any { titleNorm.contains(it) }) {
            score -= 26
        }

        return score
    }

    private fun detectArtistLanguageHints(normalizedArtist: String): Set<PlaylistLanguage> {
        if (normalizedArtist.isBlank()) return emptySet()
        val found = mutableSetOf<PlaylistLanguage>()
        for ((lang, artists) in ARTIST_LANGUAGE_HINTS) {
            if (artists.any { containsKeyword(normalizedArtist, it) }) {
                found.add(lang)
            }
        }
        return found
    }

    private fun detectMoods(normalizedText: String): Set<PlaylistMood> {
        val found = mutableSetOf<PlaylistMood>()
        for ((mood, keywords) in MOOD_KEYWORDS) {
            if (keywords.any { containsKeyword(normalizedText, it) }) {
                found.add(mood)
            }
        }
        return found
    }

    private fun detectLanguages(normalizedText: String): Set<PlaylistLanguage> {
        val found = mutableSetOf<PlaylistLanguage>()
        for ((lang, keywords) in LANGUAGE_KEYWORDS) {
            if (keywords.any { containsKeyword(normalizedText, it) }) {
                found.add(lang)
            }
        }
        return found
    }

    private fun containsKeyword(text: String, keyword: String): Boolean {
        val kw = keyword.trim().lowercase(Locale.ROOT)
        if (kw.isEmpty()) return false
        val isAsciiWord = kw.all { it.isLetterOrDigit() && it.code < 128 }
        return if (isAsciiWord && kw.length <= 4) {
            Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(text)
        } else {
            text.contains(kw)
        }
    }

    private fun normalizeForMatch(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace(Regex("[\\-_./|()\\[\\],:]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private enum class ScriptFamily {
        BENGALI,
        DEVANAGARI,
        GURMUKHI,
        TAMIL,
        TELUGU
    }

    private fun detectScripts(raw: String): Set<ScriptFamily> {
        val found = mutableSetOf<ScriptFamily>()
        for (ch in raw) {
            when (ch.code) {
                in 0x0980..0x09FF -> found.add(ScriptFamily.BENGALI)
                in 0x0900..0x097F -> found.add(ScriptFamily.DEVANAGARI)
                in 0x0A00..0x0A7F -> found.add(ScriptFamily.GURMUKHI)
                in 0x0B80..0x0BFF -> found.add(ScriptFamily.TAMIL)
                in 0x0C00..0x0C7F -> found.add(ScriptFamily.TELUGU)
            }
        }
        return found
    }

    private fun scriptsFor(language: PlaylistLanguage): Set<ScriptFamily> = when (language) {
        PlaylistLanguage.HINDI -> setOf(ScriptFamily.DEVANAGARI)
        PlaylistLanguage.BENGALI -> setOf(ScriptFamily.BENGALI)
        PlaylistLanguage.PUNJABI -> setOf(ScriptFamily.GURMUKHI)
        PlaylistLanguage.TAMIL -> setOf(ScriptFamily.TAMIL)
        PlaylistLanguage.TELUGU -> setOf(ScriptFamily.TELUGU)
        PlaylistLanguage.ENGLISH -> emptySet()
    }
}
