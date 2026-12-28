package com.sdmusic.app.data.deeplink

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

sealed interface SdMusicDeepLink {
    data class Track(
        val videoId: String,
        val titleHint: String? = null,
        val artistHint: String? = null
    ) : SdMusicDeepLink

    data class ListenTogether(
        val roomCode: String
    ) : SdMusicDeepLink

    data class Album(
        val browseId: String,
        val titleHint: String? = null
    ) : SdMusicDeepLink

    data class Artist(
        val browseId: String,
        val nameHint: String? = null
    ) : SdMusicDeepLink

    data class Playlist(
        val playlistId: String,
        val titleHint: String? = null
    ) : SdMusicDeepLink
}

object DeepLinkParser {
    const val SCHEME = "sdmusic"
    const val HOST_TRACK = "track"
    const val HOST_SONG = "song"
    const val HOST_WATCH = "watch"
    const val HOST_LISTEN = "listen"
    const val HOST_ALBUM = "album"
    const val HOST_ARTIST = "artist"
    const val HOST_PLAYLIST = "playlist"

    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{3,128}$")
    private val ROOM_CODE_REGEX = Regex("^[A-Z0-9]{8}$")

    fun buildTrackLink(
        videoId: String,
        title: String? = null,
        artist: String? = null
    ): String {
        val cleanId = videoId.trim()
        val params = buildList {
            title?.trim()?.takeIf { it.isNotBlank() }?.take(120)?.let {
                add("title=${encodeQuery(it)}")
            }
            artist?.trim()?.takeIf { it.isNotBlank() }?.take(120)?.let {
                add("artist=${encodeQuery(it)}")
            }
        }
        return if (params.isEmpty()) {
            "$SCHEME://$HOST_TRACK/$cleanId"
        } else {
            "$SCHEME://$HOST_TRACK/$cleanId?${params.joinToString("&")}"
        }
    }

    fun buildListenTogetherLink(roomCode: String): String =
        "$SCHEME://$HOST_LISTEN/${roomCode.trim().uppercase()}"

    fun buildAlbumLink(browseId: String, title: String? = null): String {
        val cleanId = browseId.trim()
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }?.take(120)
        return if (cleanTitle == null) {
            "$SCHEME://$HOST_ALBUM/$cleanId"
        } else {
            "$SCHEME://$HOST_ALBUM/$cleanId?title=${encodeQuery(cleanTitle)}"
        }
    }

    fun buildArtistLink(browseId: String, name: String? = null): String {
        val cleanId = browseId.trim()
        val cleanName = name?.trim()?.takeIf { it.isNotBlank() }?.take(120)
        return if (cleanName == null) {
            "$SCHEME://$HOST_ARTIST/$cleanId"
        } else {
            "$SCHEME://$HOST_ARTIST/$cleanId?name=${encodeQuery(cleanName)}"
        }
    }

    fun buildPlaylistLink(playlistId: String, title: String? = null): String {
        val cleanId = playlistId.trim()
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }?.take(120)
        return if (cleanTitle == null) {
            "$SCHEME://$HOST_PLAYLIST/$cleanId"
        } else {
            "$SCHEME://$HOST_PLAYLIST/$cleanId?title=${encodeQuery(cleanTitle)}"
        }
    }

    fun parse(rawUri: String?): SdMusicDeepLink? {
        val trimmed = rawUri?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > 2048) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != SCHEME) return null

        val host = uri.host?.lowercase()?.trim().orEmpty()
        val pathSegment = uri.rawPath
            ?.trim('/')
            ?.substringBefore('/')
            ?.takeIf { it.isNotBlank() }
            ?.let(::decodeQuery)
        val params = parseQueryParams(uri.rawQuery)

        return when (host) {
            HOST_TRACK, HOST_SONG, HOST_WATCH -> {
                val candidate = (pathSegment ?: params["v"] ?: params["id"])?.trim().orEmpty()
                if (!SAFE_ID_REGEX.matches(candidate)) return null
                SdMusicDeepLink.Track(
                    videoId = candidate,
                    titleHint = params["title"]?.trim()?.takeIf { it.isNotBlank() }?.take(120),
                    artistHint = params["artist"]?.trim()?.takeIf { it.isNotBlank() }?.take(120)
                )
            }

            HOST_LISTEN -> {
                val candidate = (pathSegment ?: params["code"])?.trim()?.uppercase().orEmpty()
                if (!ROOM_CODE_REGEX.matches(candidate)) return null
                SdMusicDeepLink.ListenTogether(roomCode = candidate)
            }

            HOST_ALBUM -> {
                val candidate = (pathSegment ?: params["id"])?.trim().orEmpty()
                if (!SAFE_ID_REGEX.matches(candidate)) return null
                SdMusicDeepLink.Album(
                    browseId = candidate,
                    titleHint = params["title"]?.trim()?.takeIf { it.isNotBlank() }?.take(120)
                )
            }

            HOST_ARTIST -> {
                val candidate = (pathSegment ?: params["id"])?.trim().orEmpty()
                if (!SAFE_ID_REGEX.matches(candidate)) return null
                SdMusicDeepLink.Artist(
                    browseId = candidate,
                    nameHint = (params["name"] ?: params["title"])?.trim()?.takeIf { it.isNotBlank() }?.take(120)
                )
            }

            HOST_PLAYLIST -> {
                val candidate = (pathSegment ?: params["id"] ?: params["list"])?.trim().orEmpty()
                if (!SAFE_ID_REGEX.matches(candidate)) return null
                SdMusicDeepLink.Playlist(
                    playlistId = candidate,
                    titleHint = params["title"]?.trim()?.takeIf { it.isNotBlank() }?.take(120)
                )
            }

            else -> null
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
            if (key.isNotBlank()) {
                result[key] = value
            }
        }
        return result
    }

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun decodeQuery(value: String): String =
        runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)
}
