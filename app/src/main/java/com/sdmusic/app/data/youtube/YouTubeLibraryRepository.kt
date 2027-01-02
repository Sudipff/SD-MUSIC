package com.sdmusic.app.data.youtube

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import androidx.compose.runtime.Immutable
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.QueueTrack
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@Immutable
data class YouTubePlaylistSummary(
    val id: String,
    val title: String,
    val thumbnail: String = "",
    val itemCount: Int = 0
)

@Immutable
data class YouTubeLibraryUiState(
    val isConnected: Boolean = false,
    val isLoading: Boolean = false,
    val playlists: List<YouTubePlaylistSummary> = emptyList(),
    val likedTracks: List<QueueTrack> = emptyList(),
    val selectedPlaylist: YouTubePlaylistSummary? = null,
    val selectedPlaylistTracks: List<QueueTrack> = emptyList(),
    val isLoadingTracks: Boolean = false,
    val errorMessage: String? = null
)

sealed class YouTubeAuthOutcome {
    data class Authorized(val accessToken: String) : YouTubeAuthOutcome()
    data class NeedsResolution(val intentSender: IntentSender) : YouTubeAuthOutcome()
    data class Failed(val message: String) : YouTubeAuthOutcome()
}

class YouTubeApiException(val statusCode: Int, message: String) : Exception(message)

class YouTubeLibraryRepository(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    suspend fun authorizeYouTubeReadOnly(context: Context): YouTubeAuthOutcome {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(YOUTUBE_READONLY_SCOPE)))
                .build()
            val result = Identity.getAuthorizationClient(context)
                .authorize(request)
                .await()
            val pendingIntent = result.pendingIntent
            val accessToken = result.accessToken
            when {
                result.hasResolution() && pendingIntent != null -> {
                    YouTubeAuthOutcome.NeedsResolution(pendingIntent.intentSender)
                }
                !accessToken.isNullOrBlank() -> {
                    YouTubeAuthOutcome.Authorized(accessToken)
                }
                else -> {
                    YouTubeAuthOutcome.Failed("Google did not return a YouTube access token.")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            YouTubeAuthOutcome.Failed(
                e.localizedMessage?.takeIf(String::isNotBlank)
                    ?: "Could not start YouTube authorization."
            )
        }
    }

    fun extractAccessTokenFromIntent(context: Context, intent: Intent?): String? {
        if (intent == null) return null
        return runCatching {
            Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(intent)
                .accessToken
                ?.takeIf(String::isNotBlank)
        }.getOrNull()
    }

    suspend fun fetchMyPlaylists(accessToken: String): List<YouTubePlaylistSummary> =
        withContext(Dispatchers.IO) {
            val url = "$YOUTUBE_API_BASE/playlists?part=snippet,contentDetails&mine=true&maxResults=25"
            parsePlaylistsResponse(executeGetJson(url, accessToken))
        }

    suspend fun fetchPlaylistTracks(accessToken: String, playlistId: String): List<QueueTrack> =
        withContext(Dispatchers.IO) {
            val encodedId = URLEncoder.encode(playlistId, "UTF-8")
            val allTracks = mutableListOf<QueueTrack>()
            val seenVideoIds = HashSet<String>()
            val seenPageTokens = HashSet<String>()
            var pageToken: String? = null
            var pagesFetched = 0

            while (pagesFetched < 50) {
                val tokenParam = pageToken?.let { "&pageToken=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
                val url =
                    "$YOUTUBE_API_BASE/playlistItems?part=snippet,contentDetails&playlistId=$encodedId&maxResults=50$tokenParam"
                val root = executeGetJson(url, accessToken)
                pagesFetched++
                val pageTracks = parsePlaylistItemsResponse(root)
                pageTracks.forEach { track ->
                    if (seenVideoIds.add(track.videoId)) {
                        allTracks.add(track)
                    }
                }
                val nextToken = root.optString("nextPageToken", "").trim().takeIf { it.isNotEmpty() }
                if (nextToken == null || !seenPageTokens.add(nextToken)) {
                    break
                }
                pageToken = nextToken
            }
            allTracks
        }

    suspend fun fetchLikedTracks(accessToken: String): List<QueueTrack> =
        withContext(Dispatchers.IO) {
            val url =
                "$YOUTUBE_API_BASE/videos?part=snippet,contentDetails&myRating=like&maxResults=50"
            parseLikedVideosResponse(executeGetJson(url, accessToken))
        }

    private fun executeGetJson(url: String, accessToken: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = when (response.code) {
                    401 -> "YouTube session expired. Please reconnect your Google account."
                    403 -> "YouTube Data API access denied. Ensure YouTube Data API v3 is enabled and your account has access."
                    else -> "YouTube request failed (HTTP ${response.code})."
                }
                throw YouTubeApiException(response.code, message)
            }
            return JSONObject(rawBody.ifBlank { "{}" })
        }
    }

    companion object {
        const val YOUTUBE_READONLY_SCOPE = "https://www.googleapis.com/auth/youtube.readonly"
        private const val YOUTUBE_API_BASE = "https://www.googleapis.com/youtube/v3"

        private val ISO_DURATION_REGEX = Regex("^PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?$")

        internal fun parsePlaylistsResponse(root: JSONObject): List<YouTubePlaylistSummary> {
            val items = root.optJSONArray("items") ?: return emptyList()
            val out = ArrayList<YouTubePlaylistSummary>(items.length())
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) continue
                val snippet = obj.optJSONObject("snippet")
                val title = snippet?.optString("title", "").orEmpty().trim().ifBlank { "Untitled Playlist" }
                val thumb = extractBestThumbnail(snippet?.optJSONObject("thumbnails"))
                val count = obj.optJSONObject("contentDetails")?.optInt("itemCount", 0) ?: 0
                out.add(
                    YouTubePlaylistSummary(
                        id = id,
                        title = title,
                        thumbnail = thumb,
                        itemCount = count.coerceAtLeast(0)
                    )
                )
            }
            return out
        }

        internal fun parsePlaylistItemsResponse(root: JSONObject): List<QueueTrack> {
            val items = root.optJSONArray("items") ?: return emptyList()
            val out = ArrayList<QueueTrack>(items.length())
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val snippet = obj.optJSONObject("snippet") ?: continue
                val title = snippet.optString("title", "").trim()
                if (title.isEmpty() || title.equals("Deleted video", true) || title.equals("Private video", true)) {
                    continue
                }
                val videoId = obj.optJSONObject("contentDetails")?.optString("videoId", "").orEmpty()
                    .ifBlank { snippet.optJSONObject("resourceId")?.optString("videoId", "").orEmpty() }
                    .trim()
                if (videoId.isEmpty()) continue
                val rawArtist = snippet.optString("videoOwnerChannelTitle", "").trim()
                    .ifBlank { snippet.optString("channelTitle", "").trim() }
                val artist = cleanTopicSuffix(rawArtist).ifBlank { "YouTube Music" }
                val thumb = extractBestThumbnail(snippet.optJSONObject("thumbnails"))
                out.add(
                    QueueTrack(
                        videoId = videoId,
                        title = title,
                        artist = artist,
                        artists = listOf(MusicArtistRef(artist)),
                        thumbnail = thumb
                    )
                )
            }
            return out
        }

        internal fun parseLikedVideosResponse(root: JSONObject): List<QueueTrack> {
            val items = root.optJSONArray("items") ?: return emptyList()
            val out = ArrayList<QueueTrack>(items.length())
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val videoId = obj.optString("id", "").trim()
                if (videoId.isEmpty()) continue
                val snippet = obj.optJSONObject("snippet") ?: continue
                val title = snippet.optString("title", "").trim()
                if (title.isEmpty()) continue
                val artist = cleanTopicSuffix(snippet.optString("channelTitle", "").trim())
                    .ifBlank { "YouTube Music" }
                val thumb = extractBestThumbnail(snippet.optJSONObject("thumbnails"))
                val durationIso = obj.optJSONObject("contentDetails")?.optString("duration", "").orEmpty()
                val durationSeconds = parseIso8601DurationSeconds(durationIso)
                out.add(
                    QueueTrack(
                        videoId = videoId,
                        title = title,
                        artist = artist,
                        artists = listOf(MusicArtistRef(artist)),
                        thumbnail = thumb,
                        duration = durationSeconds?.let(::formatSeconds),
                        durationSeconds = durationSeconds
                    )
                )
            }
            return out
        }

        internal fun parseIso8601DurationSeconds(raw: String): Int? {
            val match = ISO_DURATION_REGEX.matchEntire(raw.trim()) ?: return null
            val hours = match.groupValues[1].toIntOrNull() ?: 0
            val minutes = match.groupValues[2].toIntOrNull() ?: 0
            val seconds = match.groupValues[3].toIntOrNull() ?: 0
            val total = hours * 3600 + minutes * 60 + seconds
            return total.takeIf { it > 0 }
        }

        private fun formatSeconds(sec: Int): String {
            val h = sec / 3600
            val m = (sec % 3600) / 60
            val s = sec % 60
            return if (h > 0) {
                "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
            } else {
                "$m:${s.toString().padStart(2, '0')}"
            }
        }

        private fun cleanTopicSuffix(raw: String): String =
            raw.replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "").trim()

        private fun extractBestThumbnail(thumbs: JSONObject?): String {
            if (thumbs == null) return ""
            val keys = listOf("high", "medium", "standard", "default")
            for (k in keys) {
                val url = thumbs.optJSONObject(k)?.optString("url", "").orEmpty().trim()
                if (url.isNotEmpty()) return url
            }
            return ""
        }
    }
}
