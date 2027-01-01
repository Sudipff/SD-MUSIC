package com.sdmusic.app.player

import android.content.Context
import android.util.Log
import com.sdmusic.app.core.security.LocalDataCipher
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.network.MusicApiClient
import org.json.JSONArray
import org.json.JSONObject

data class PersistedPlaybackSession(
    val queue: List<QueueTrack>,
    val currentTrackIndex: Int,
    val activeTrack: QueueTrack,
    val positionMs: Long,
    val durationMs: Long,
    val shuffleEnabled: Boolean,
    val repeatMode: RepeatMode,
    val savedAtMs: Long = System.currentTimeMillis(),
    val activeParentId: String? = null,
    val activeParentTitle: String? = null,
    val wasPlaying: Boolean = false
)

/**
 * Lightweight local store for persisting and restoring the active playback queue,
 * track metadata, shuffle/repeat modes, and exact playback position across app exits.
 */
class PlaybackSessionStore(private val context: Context) {

    private val prefs by lazy {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val diskWriteLock = Any()

    @Volatile
    private var inMemoryCache: PersistedPlaybackSession? = null

    @Volatile
    private var cacheInitialized: Boolean = false

    @Volatile
    private var cachedPlaybackOrder: Pair<RepeatMode, Boolean>? = null

    fun savePlaybackOrder(
        repeatMode: RepeatMode,
        shuffleEnabled: Boolean,
        commitImmediately: Boolean = true
    ) {
        val pair = repeatMode to shuffleEnabled
        cachedPlaybackOrder = pair
        if (commitImmediately) {
            synchronized(diskWriteLock) {
                runCatching {
                    prefs.edit()
                        .putString(KEY_ORDER_REPEAT_MODE, LocalDataCipher.encrypt(repeatMode.name))
                        .putString(KEY_ORDER_SHUFFLE_ENABLED, LocalDataCipher.encrypt(shuffleEnabled.toString()))
                        .commit()
                }.onFailure { err ->
                    Log.w(TAG, "Failed to persist playback order mode", err)
                }
            }
        } else {
            ioExecutor.execute {
                synchronized(diskWriteLock) {
                    runCatching {
                        prefs.edit()
                            .putString(KEY_ORDER_REPEAT_MODE, LocalDataCipher.encrypt(repeatMode.name))
                            .putString(KEY_ORDER_SHUFFLE_ENABLED, LocalDataCipher.encrypt(shuffleEnabled.toString()))
                            .apply()
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to persist playback order mode", err)
                    }
                }
            }
        }
    }

    fun loadPlaybackOrder(): Pair<RepeatMode, Boolean> {
        cachedPlaybackOrder?.let { return it }
        val resolved = if (prefs.contains(KEY_ORDER_REPEAT_MODE) || prefs.contains(KEY_ORDER_SHUFFLE_ENABLED)) {
            val rawRepeat = prefs.all[KEY_ORDER_REPEAT_MODE] as? String
            val repeatName = LocalDataCipher.decryptOrLegacyPlaintext(rawRepeat) ?: RepeatMode.OFF.name
            val repeatMode = RepeatMode.entries.firstOrNull { it.name == repeatName } ?: RepeatMode.OFF
            val shuffleRaw = prefs.all[KEY_ORDER_SHUFFLE_ENABLED]
            val shuffleEnabled = when (shuffleRaw) {
                is Boolean -> shuffleRaw
                is String -> LocalDataCipher.decryptOrLegacyPlaintext(shuffleRaw)?.toBooleanStrictOrNull() ?: false
                else -> false
            }
            repeatMode to shuffleEnabled
        } else {
            val legacy = load()
            if (legacy != null) legacy.repeatMode to legacy.shuffleEnabled
            else RepeatMode.OFF to false
        }
        cachedPlaybackOrder = resolved
        return resolved
    }

    fun save(session: PersistedPlaybackSession, commitImmediately: Boolean = false) {
        if (!MusicApiClient.isValidVideoId(session.activeTrack.videoId)) return
        val (boundedQueue, boundedIndex) = boundQueueWindow(
            queue = session.queue,
            currentTrackIndex = session.currentTrackIndex,
            activeTrack = session.activeTrack
        )
        val normalized = session.copy(
            queue = boundedQueue,
            currentTrackIndex = boundedIndex,
            positionMs = session.positionMs.coerceAtLeast(0L),
            durationMs = session.durationMs.coerceAtLeast(0L)
        )
        inMemoryCache = normalized
        cacheInitialized = true
        if (commitImmediately) {
            writeSessionToPrefs(normalized, commit = true)
        } else {
            ioExecutor.execute {
                writeSessionToPrefs(normalized, commit = false)
            }
        }
    }

    private fun writeSessionToPrefs(session: PersistedPlaybackSession, commit: Boolean) {
        synchronized(diskWriteLock) {
            runCatching {
                val root = JSONObject().apply {
                    put("version", SCHEMA_VERSION)
                    put("savedAtMs", session.savedAtMs)
                    put("currentTrackIndex", session.currentTrackIndex)
                    put("positionMs", session.positionMs)
                    put("durationMs", session.durationMs)
                    put("shuffleEnabled", session.shuffleEnabled)
                    put("repeatMode", session.repeatMode.name)
                    put("wasPlaying", session.wasPlaying)
                    session.activeParentId?.takeIf(String::isNotBlank)?.let { put("activeParentId", it) }
                    session.activeParentTitle?.takeIf(String::isNotBlank)?.let { put("activeParentTitle", it) }
                    put("activeTrack", encodeTrack(session.activeTrack))
                    put("queue", JSONArray().apply {
                        session.queue.forEach { put(encodeTrack(it)) }
                    })
                }
                val encryptedPayload = LocalDataCipher.encrypt(root.toString())
                val editor = prefs.edit().putString(KEY_SESSION_JSON, encryptedPayload)
                if (commit) {
                    editor.commit()
                } else {
                    editor.apply()
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed to persist playback session", err)
            }
        }
    }

    fun load(): PersistedPlaybackSession? {
        if (cacheInitialized) return inMemoryCache
        val storedRaw = prefs.getString(KEY_SESSION_JSON, null)?.takeIf { it.isNotBlank() }
        if (storedRaw == null) {
            cacheInitialized = true
            return null
        }
        val raw = LocalDataCipher.decryptOrLegacyPlaintext(storedRaw)?.takeIf { it.isNotBlank() }
        if (raw == null) {
            cacheInitialized = true
            return null
        }
        val parsed = runCatching {
            val root = JSONObject(raw)
            val activeObj = root.optJSONObject("activeTrack") ?: return null
            val activeTrack = parseTrack(activeObj) ?: return null
            val rawQueue = parseTrackList(root.optJSONArray("queue"))
            val queue = if (rawQueue.isNotEmpty()) rawQueue else listOf(activeTrack)
            val rawIndex = root.optInt("currentTrackIndex", -1)
            val resolvedIndex = when {
                rawIndex in queue.indices && queue[rawIndex].videoId == activeTrack.videoId -> rawIndex
                else -> queue.indexOfFirst { it.videoId == activeTrack.videoId }.takeIf { it >= 0 } ?: 0
            }
            val finalQueue = if (queue[resolvedIndex].videoId == activeTrack.videoId) {
                queue
            } else {
                listOf(activeTrack) + queue
            }
            val repeatName = root.optString("repeatMode", RepeatMode.OFF.name)
            val repeatMode = RepeatMode.entries.firstOrNull { it.name == repeatName } ?: RepeatMode.OFF
            PersistedPlaybackSession(
                queue = finalQueue,
                currentTrackIndex = resolvedIndex,
                activeTrack = activeTrack,
                positionMs = root.optLong("positionMs", 0L).coerceAtLeast(0L),
                durationMs = root.optLong("durationMs", 0L).coerceAtLeast(0L),
                shuffleEnabled = root.optBoolean("shuffleEnabled", false),
                repeatMode = repeatMode,
                savedAtMs = root.optLong("savedAtMs", System.currentTimeMillis()),
                activeParentId = root.optString("activeParentId", "").takeIf(String::isNotBlank),
                activeParentTitle = root.optString("activeParentTitle", "").takeIf(String::isNotBlank),
                wasPlaying = root.optBoolean("wasPlaying", false)
            )
        }.onFailure { err ->
            Log.w(TAG, "Failed to restore playback session", err)
        }.getOrNull()
        inMemoryCache = parsed
        cacheInitialized = true
        return parsed
    }

    fun clear(commitImmediately: Boolean = false) {
        inMemoryCache = null
        cacheInitialized = true
        if (commitImmediately) {
            synchronized(diskWriteLock) {
                prefs.edit().remove(KEY_SESSION_JSON).commit()
            }
        } else {
            ioExecutor.execute {
                synchronized(diskWriteLock) {
                    prefs.edit().remove(KEY_SESSION_JSON).apply()
                }
            }
        }
    }

    private fun boundQueueWindow(
        queue: List<QueueTrack>,
        currentTrackIndex: Int,
        activeTrack: QueueTrack
    ): Pair<List<QueueTrack>, Int> {
        if (queue.isEmpty()) return listOf(activeTrack) to 0
        val idx = currentTrackIndex.takeIf { it in queue.indices && queue[it].videoId == activeTrack.videoId }
            ?: queue.indexOfFirst { it.videoId == activeTrack.videoId }
        if (idx < 0) {
            val combined = (listOf(activeTrack) + queue).take(MAX_PERSISTED_QUEUE_SIZE)
            return combined to 0
        }
        if (queue.size <= MAX_PERSISTED_QUEUE_SIZE) return queue to idx
        val half = MAX_PERSISTED_QUEUE_SIZE / 2
        val start = (idx - half).coerceIn(0, (queue.size - MAX_PERSISTED_QUEUE_SIZE).coerceAtLeast(0))
        val endExclusive = (start + MAX_PERSISTED_QUEUE_SIZE).coerceAtMost(queue.size)
        return queue.subList(start, endExclusive) to (idx - start)
    }

    private fun encodeTrack(track: QueueTrack): JSONObject = JSONObject().apply {
        put("videoId", track.videoId)
        put("title", track.title)
        put("artist", track.artist)
        put("thumbnail", track.thumbnail)
        track.duration?.let { put("duration", it) }
        track.durationSeconds?.let { put("durationSeconds", it) }
        track.album?.let { alb ->
            put("album", JSONObject().apply {
                put("name", alb.name)
                alb.browseId?.let { put("browseId", it) }
            })
        }
        if (track.artists.isNotEmpty()) {
            put("artists", JSONArray().apply {
                track.artists.forEach { artist ->
                    put(JSONObject().apply {
                        put("name", artist.name)
                        artist.browseId?.let { put("browseId", it) }
                    })
                }
            })
        }
    }

    private fun parseTrackList(arr: JSONArray?): List<QueueTrack> {
        if (arr == null) return emptyList()
        val out = ArrayList<QueueTrack>(arr.length())
        for (i in 0 until arr.length()) {
            parseTrack(arr.optJSONObject(i))?.let(out::add)
        }
        return out
    }

    private fun parseTrack(obj: JSONObject?): QueueTrack? {
        if (obj == null) return null
        val videoId = obj.optString("videoId", "").trim()
        if (!MusicApiClient.isValidVideoId(videoId)) return null
        val artistsArr = obj.optJSONArray("artists")
        val artists = if (artistsArr != null) {
            buildList {
                for (i in 0 until artistsArr.length()) {
                    val a = artistsArr.optJSONObject(i) ?: continue
                    val name = a.optString("name", "").trim()
                    if (name.isNotEmpty()) {
                        add(MusicArtistRef(name = name, browseId = a.optString("browseId", "").ifBlank { null }))
                    }
                }
            }
        } else {
            emptyList()
        }
        val albumObj = obj.optJSONObject("album")
        val album = albumObj?.optString("name", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { albName ->
            MusicAlbumRef(name = albName, browseId = albumObj.optString("browseId", "").ifBlank { null })
        }
        val durationSec = if (obj.has("durationSeconds") && !obj.isNull("durationSeconds")) {
            obj.optInt("durationSeconds", -1).takeIf { it >= 0 }
        } else null
        return QueueTrack(
            videoId = videoId,
            title = obj.optString("title", "").ifBlank { "Unknown Track" },
            artist = obj.optString("artist", "").ifBlank { "Unknown Artist" },
            artists = artists,
            album = album,
            thumbnail = obj.optString("thumbnail", ""),
            duration = obj.optString("duration", "").ifBlank { null },
            durationSeconds = durationSec
        )
    }

    companion object {
        private const val TAG = "PlaybackSessionStore"
        private const val PREFS_NAME = "sd_music_playback_session_v1"
        private const val KEY_SESSION_JSON = "session_v1"
        private const val KEY_ORDER_REPEAT_MODE = "playback_order_repeat_mode_v1"
        private const val KEY_ORDER_SHUFFLE_ENABLED = "playback_order_shuffle_enabled_v1"
        private const val SCHEMA_VERSION = 1
        private const val MAX_PERSISTED_QUEUE_SIZE = 100
    }
}
