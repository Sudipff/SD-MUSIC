package com.sdmusic.app.data.deeplink

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

sealed interface ExternalMusicLink {
    val rawUrl: String

    data class YouTubeTrack(
        val videoId: String,
        override val rawUrl: String
    ) : ExternalMusicLink

    data class SpotifyLink(
        val canonicalUrl: String,
        val entityType: String,
        val entityId: String,
        override val rawUrl: String
    ) : ExternalMusicLink

    data class GenericMusicUrl(
        val url: String,
        val host: String,
        override val rawUrl: String
    ) : ExternalMusicLink
}

data class ResolvedExternalMusicMetadata(
    val title: String,
    val artist: String = "",
    val thumbnail: String = "",
    val youtubeVideoId: String? = null,
    val durationText: String? = null,
    val platformLabel: String = ""
) {
    val searchQuery: String
        get() = listOf(title.trim(), artist.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
}

object ExternalMusicLinkParser {

    private val URL_EXTRACT_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val SPOTIFY_URI_REGEX = Regex("""^spotify:(track|album|playlist):([A-Za-z0-9]{10,32})$""", RegexOption.IGNORE_CASE)
    private val SPOTIFY_PATH_REGEX = Regex("""^/(?:intl-[a-z]{2}(?:-[a-z]{2})?/)?(?:embed/)?(track|album|playlist)/([A-Za-z0-9]{10,32})(?:/.*)?$""", RegexOption.IGNORE_CASE)
    private val OG_TITLE_REGEX = Regex("""<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val OG_TITLE_REV_REGEX = Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:title["']""", RegexOption.IGNORE_CASE)
    private val OG_DESC_REGEX = Regex("""<meta[^>]+property=["']og:description["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val OG_DESC_REV_REGEX = Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:description["']""", RegexOption.IGNORE_CASE)
    private val OG_IMAGE_REGEX = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val OG_IMAGE_REV_REGEX = Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:image["']""", RegexOption.IGNORE_CASE)
    private val HTML_TITLE_REGEX = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)

    private val SUPPORTED_GENERIC_HOSTS = setOf(
        "music.apple.com",
        "soundcloud.com",
        "www.soundcloud.com",
        "m.soundcloud.com",
        "on.soundcloud.com",
        "jiosaavn.com",
        "www.jiosaavn.com",
        "gaana.com",
        "www.gaana.com",
        "open.spotify.com",
        "spotify.link",
        "spotify.app.link",
        "wynk.in",
        "tidal.com",
        "deezer.com",
        "www.deezer.com",
        "deezer.page.link"
    )

    fun looksLikeUrl(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return false
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("spotify:", ignoreCase = true) ||
            trimmed.contains("music.youtube.com/", ignoreCase = true) ||
            trimmed.contains("youtube.com/watch", ignoreCase = true) ||
            trimmed.contains("youtu.be/", ignoreCase = true) ||
            trimmed.contains("open.spotify.com/", ignoreCase = true) ||
            trimmed.contains("spotify.link/", ignoreCase = true) ||
            trimmed.contains("music.apple.com/", ignoreCase = true)
    }

    fun extractFirstUrl(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val match = URL_EXTRACT_REGEX.find(trimmed)?.value?.trimEnd('.', ',', ';', ')', ']')
        if (match != null) return match
        if (SPOTIFY_URI_REGEX.matches(trimmed)) return trimmed
        val bareHost = trimmed.substringBefore(' ').trimEnd('.', ',', ';', ')', ']')
        if (bareHost.startsWith("music.youtube.com/", ignoreCase = true) ||
            bareHost.startsWith("www.youtube.com/", ignoreCase = true) ||
            bareHost.startsWith("youtube.com/", ignoreCase = true) ||
            bareHost.startsWith("youtu.be/", ignoreCase = true) ||
            bareHost.startsWith("open.spotify.com/", ignoreCase = true) ||
            bareHost.startsWith("spotify.link/", ignoreCase = true) ||
            bareHost.startsWith("spotify.app.link/", ignoreCase = true) ||
            bareHost.startsWith("music.apple.com/", ignoreCase = true)
        ) {
            return "https://$bareHost"
        }
        return null
    }

    fun parse(rawInput: String?): ExternalMusicLink? {
        val candidateUrl = extractFirstUrl(rawInput ?: return null) ?: return null
        SPOTIFY_URI_REGEX.matchEntire(candidateUrl)?.let { m ->
            val type = m.groupValues[1].lowercase()
            val id = m.groupValues[2]
            return ExternalMusicLink.SpotifyLink(
                canonicalUrl = "https://open.spotify.com/$type/$id",
                entityType = type,
                entityId = id,
                rawUrl = candidateUrl
            )
        }

        val uri = runCatching { URI(candidateUrl) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.trim() ?: return null
        val path = uri.rawPath.orEmpty()
        val params = parseQueryParams(uri.rawQuery)

        // YouTube / YouTube Music
        if (host == "youtu.be" || host == "www.youtu.be") {
            val id = path.trim('/').substringBefore('/').trim()
            if (YOUTUBE_ID_REGEX.matches(id)) {
                return ExternalMusicLink.YouTubeTrack(videoId = id, rawUrl = candidateUrl)
            }
        }
        if (host == "youtube.com" || host == "www.youtube.com" || host == "m.youtube.com" ||
            host == "music.youtube.com"
        ) {
            val queryId = params["v"]?.trim().orEmpty()
            if (YOUTUBE_ID_REGEX.matches(queryId)) {
                return ExternalMusicLink.YouTubeTrack(videoId = queryId, rawUrl = candidateUrl)
            }
            val segments = path.trim('/').split('/').filter { it.isNotBlank() }
            if (segments.size >= 2 && segments[0].lowercase() in setOf("shorts", "embed", "live", "v")) {
                val segId = segments[1].trim()
                if (YOUTUBE_ID_REGEX.matches(segId)) {
                    return ExternalMusicLink.YouTubeTrack(videoId = segId, rawUrl = candidateUrl)
                }
            }
        }

        // Spotify standard links
        if (host == "open.spotify.com") {
            val match = SPOTIFY_PATH_REGEX.matchEntire(path)
            if (match != null) {
                val type = match.groupValues[1].lowercase()
                val id = match.groupValues[2]
                return ExternalMusicLink.SpotifyLink(
                    canonicalUrl = "https://open.spotify.com/$type/$id",
                    entityType = type,
                    entityId = id,
                    rawUrl = candidateUrl
                )
            }
        }

        // Spotify short links & other known music platforms (https only)
        if (host in SUPPORTED_GENERIC_HOSTS) {
            val normalizedUrl = if (scheme == "http") {
                "https://" + candidateUrl.removePrefix("http://")
            } else {
                candidateUrl
            }
            return ExternalMusicLink.GenericMusicUrl(
                url = normalizedUrl,
                host = host,
                rawUrl = candidateUrl
            )
        }

        return null
    }

    fun isAllowedMetadataHost(host: String?): Boolean {
        val clean = host?.lowercase()?.trim() ?: return false
        return clean in SUPPORTED_GENERIC_HOSTS
    }

    fun parseOpenGraphMetadata(
        html: String,
        host: String = ""
    ): ResolvedExternalMusicMetadata? {
        if (html.isBlank()) return null
        val ogTitle = decodeHtmlEntities(
            (OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?: OG_TITLE_REV_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?: HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)).orEmpty()
        ).trim()
        val ogDesc = decodeHtmlEntities(
            (OG_DESC_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?: OG_DESC_REV_REGEX.find(html)?.groupValues?.getOrNull(1)).orEmpty()
        ).trim()
        val ogImage = decodeHtmlEntities(
            (OG_IMAGE_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?: OG_IMAGE_REV_REGEX.find(html)?.groupValues?.getOrNull(1)).orEmpty()
        ).trim()

        val cleanedTitle = cleanPlatformSuffix(ogTitle)
        if (cleanedTitle.isBlank()) return null

        val normHost = host.lowercase()
        var title = cleanedTitle
        var artist = ""

        when {
            normHost.contains("spotify") -> {
                // Spotify og:description is often "Artist · Song · Year" or "Song by Artist"
                val descParts = ogDesc.split('·').map { it.trim() }.filter { it.isNotBlank() }
                if (descParts.size >= 2 && !descParts[0].equals("Listen to", ignoreCase = true)) {
                    artist = descParts[0]
                } else if (cleanedTitle.contains(" - song and lyrics by ", ignoreCase = true)) {
                    val pair = cleanedTitle.split(Regex("\\s+-\\s+song and lyrics by\\s+", RegexOption.IGNORE_CASE), limit = 2)
                    title = pair[0].trim()
                    artist = pair.getOrNull(1)?.trim().orEmpty()
                } else if (cleanedTitle.contains(" - song by ", ignoreCase = true)) {
                    val pair = cleanedTitle.split(Regex("\\s+-\\s+song by\\s+", RegexOption.IGNORE_CASE), limit = 2)
                    title = pair[0].trim()
                    artist = pair.getOrNull(1)?.trim().orEmpty()
                }
            }
            normHost.contains("apple") -> {
                // Apple Music titles often look like "Song Name by Artist Name" or "Song - Single by Artist"
                val byMatch = Regex("^(.+?)\\s+by\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(cleanedTitle)
                if (byMatch != null) {
                    title = byMatch.groupValues[1]
                        .replace(Regex("\\s+-\\s+(Single|EP)$", RegexOption.IGNORE_CASE), "")
                        .trim()
                    artist = byMatch.groupValues[2].trim()
                }
            }
            normHost.contains("soundcloud") -> {
                val byMatch = Regex("^Stream\\s+(.+?)\\s+by\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(cleanedTitle)
                if (byMatch != null) {
                    title = byMatch.groupValues[1].trim()
                    artist = byMatch.groupValues[2].trim()
                }
            }
            normHost.contains("jiosaavn") || normHost.contains("gaana") -> {
                val dashParts = cleanedTitle.split(" - ", limit = 2).map { it.trim() }
                if (dashParts.size == 2) {
                    title = dashParts[0]
                    artist = dashParts[1]
                }
            }
        }

        val platformLabel = when {
            normHost.contains("spotify") -> "Spotify"
            normHost.contains("apple") -> "Apple Music"
            normHost.contains("soundcloud") -> "SoundCloud"
            normHost.contains("jiosaavn") -> "JioSaavn"
            normHost.contains("gaana") -> "Gaana"
            normHost.contains("youtube") || normHost.contains("youtu.be") -> "YouTube"
            else -> "Link"
        }

        return ResolvedExternalMusicMetadata(
            title = title,
            artist = artist,
            thumbnail = ogImage,
            platformLabel = platformLabel
        )
    }

    private fun cleanPlatformSuffix(raw: String): String {
        return raw
            .replace(Regex("\\s*[|\\-]\\s*Spotify\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+on\\s+Spotify\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*[|\\-]\\s*Apple Music\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+on\\s+Apple Music\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*[|\\-]\\s*YouTube Music\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*[|\\-]\\s*YouTube\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*[|\\-]\\s*SoundCloud\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*\\|\\s*Listen online for free on SoundCloud\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*[|\\-]\\s*JioSaavn\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*[|\\-]\\s*Gaana\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+Song Download.*$", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    private fun decodeHtmlEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        return raw
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&middot;", "·")
            .replace("&#183;", "·")
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
            .replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
                m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
            }
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) decodeQuery(pair.substring(0, idx)).lowercase() else decodeQuery(pair).lowercase()
            val value = if (idx >= 0) decodeQuery(pair.substring(idx + 1)) else ""
            if (key.isNotBlank()) result[key] = value
        }
        return result
    }

    private fun decodeQuery(value: String): String =
        runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)
}
