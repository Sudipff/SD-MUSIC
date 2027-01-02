package com.sdmusic.app.data.library

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import com.sdmusic.app.core.security.LocalDataCipher
import com.sdmusic.app.data.auth.AuthSession
import com.sdmusic.app.data.library.local.OfflineDownloadsDatabase
import com.sdmusic.app.data.library.local.OfflineTrackDao
import com.sdmusic.app.data.library.local.toEntity
import com.sdmusic.app.data.library.local.toOfflineTrack
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

@Immutable
data class UserLibraryState(
    val likedTracks: List<QueueTrack> = emptyList(),
    val likedIds: Set<String> = emptySet(),
    val dislikedTracks: List<QueueTrack> = emptyList(),
    val dislikedIds: Set<String> = emptySet(),
    val playlists: List<UserPlaylist> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val listeningEvents: List<ListeningEvent> = emptyList(),
    val offlineTracks: List<OfflineTrack> = emptyList(),
    val offlineIds: Set<String> = emptySet(),
    val deletedLyricsVideoIds: Set<String> = emptySet(),
    val unplayableVideoIds: Set<String> = emptySet(),
    val isSyncing: Boolean = false,
    val lastSyncedAtMs: Long? = null,
    val syncStatusText: String = "Local only",
    val syncError: String? = null
)

@Immutable
data class GuestLibraryMigrationData(
    val likedTracks: List<QueueTrack>,
    val dislikedTracks: List<QueueTrack>,
    val playlists: List<UserPlaylist>,
    val history: List<HistoryEntry>,
    val deletedLyricsVideoIds: Set<String>
) {
    val isEmpty: Boolean
        get() = likedTracks.isEmpty() &&
            dislikedTracks.isEmpty() &&
            playlists.isEmpty() &&
            history.isEmpty() &&
            deletedLyricsVideoIds.isEmpty()
}

@Immutable
data class PlaylistTrackAddition(
    val added: Boolean,
    val playlist: UserPlaylist? = null,
    val position: Int = 0
)

/**
 * Local-first JSON repository for Likes, Dislikes, Custom Playlists, Listening History,
 * Deleted Lyrics markers, and Offline Downloads, paired with per-account Firebase Firestore sync.
 */
@Suppress("UNUSED_PARAMETER")
class UserLibraryRepository(
    private val context: Context,
    httpClient: OkHttpClient = OkHttpClient(),
    offlineTrackDao: OfflineTrackDao? = null
) {
    private val storageMutex = Mutex()
    private val libraryDir: File by lazy { File(context.filesDir, "sd_library").apply { mkdirs() } }
    private val libraryFile: File by lazy { File(libraryDir, "library_v1.json") }
    private val analyticsEventsFile: File by lazy { File(libraryDir, "analytics_events_v1.json") }
    private val offlineDao: OfflineTrackDao by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        offlineTrackDao ?: OfflineDownloadsDatabase.getInstance(context).offlineTrackDao()
    }
    val offlineTracksFlow: Flow<List<OfflineTrack>> by lazy {
        kotlinx.coroutines.flow.flow {
            offlineDao.observeAll().collect { entities ->
                emit(entities.mapNotNull { resolveProtectedOfflineEntry(it.toOfflineTrack()) })
            }
        }
    }
    @Volatile
    private var cloudOwnerUid: String = ""
    @Volatile
    private var lastPersistedJson: String? = null
    @Volatile
    private var lastPersistedAnalyticsJson: String? = null

    private val _state = MutableStateFlow(UserLibraryState())
    val state: StateFlow<UserLibraryState> = _state.asStateFlow()

    companion object {
        const val MAX_HISTORY_ENTRIES = 100
        const val MAX_LISTENING_EVENTS = 3000
        private const val UNPLAYABLE_SCHEMA_VERSION = 2

        private const val FIRESTORE_DOC_OVERHEAD_BYTES = 32L
        private const val FIRESTORE_NAME_BASE_OVERHEAD_BYTES = 16L
        private const val FIRESTORE_TIMESTAMP_VALUE_BYTES = 8L
        private const val FIRESTORE_INT64_VALUE_BYTES = 8L
        private const val SETTINGS_PREFS_ESTIMATED_BYTES = 450L

        private fun utf8Length(text: String?): Long {
            if (text.isNullOrEmpty()) return 0L
            var count = 0L
            var i = 0
            val len = text.length
            while (i < len) {
                val c = text[i].code
                when {
                    c < 0x80 -> count += 1L
                    c < 0x800 -> count += 2L
                    c in 0xD800..0xDBFF && i + 1 < len && text[i + 1].code in 0xDC00..0xDFFF -> {
                        count += 4L
                        i++
                    }
                    else -> count += 3L
                }
                i++
            }
            return count
        }

        private fun firestoreStringFieldBytes(fieldName: String, value: String?): Long {
            if (value == null) return 0L
            return (utf8Length(fieldName) + 1L) + (utf8Length(value) + 1L)
        }

        private fun firestoreIntFieldBytes(fieldName: String): Long =
            (utf8Length(fieldName) + 1L) + FIRESTORE_INT64_VALUE_BYTES

        private fun firestoreDocNameBytes(vararg segments: String): Long {
            var total = FIRESTORE_NAME_BASE_OVERHEAD_BYTES
            for (seg in segments) {
                total += utf8Length(seg) + 1L
            }
            return total
        }

        private fun firestoreTrackDocBytes(
            uid: String,
            collection: String,
            track: QueueTrack,
            extraBytes: Long,
            playlistId: String? = null
        ): Long {
            val docPathBytes = if (playlistId != null) {
                firestoreDocNameBytes("users", uid, "playlists", playlistId, "tracks", track.videoId)
            } else {
                firestoreDocNameBytes("users", uid, collection, track.videoId)
            }
            var fields = 0L
            fields += firestoreStringFieldBytes("userId", uid)
            fields += firestoreStringFieldBytes("videoId", track.videoId)
            if (playlistId != null) {
                fields += firestoreStringFieldBytes("playlistId", playlistId)
            }
            fields += firestoreStringFieldBytes("title", track.title.take(300))
            fields += firestoreStringFieldBytes("artist", track.artist.take(300))
            fields += firestoreStringFieldBytes("thumbnail", track.thumbnail.take(1000))
            fields += firestoreStringFieldBytes("duration", track.duration?.take(32))
            if (track.durationSeconds != null) {
                fields += firestoreIntFieldBytes("durationSeconds")
            }
            fields += firestoreStringFieldBytes("albumName", track.album?.name?.take(200))
            fields += firestoreStringFieldBytes("albumBrowseId", track.album?.browseId?.take(128))
            fields += firestoreStringFieldBytes("artistBrowseId", track.artists.firstOrNull()?.browseId?.take(128))
            fields += (utf8Length("createdAt") + 1L + FIRESTORE_TIMESTAMP_VALUE_BYTES)
            fields += (utf8Length("updatedAt") + 1L + FIRESTORE_TIMESTAMP_VALUE_BYTES)
            return docPathBytes + fields + extraBytes + FIRESTORE_DOC_OVERHEAD_BYTES
        }

        fun estimateUserCloudUsageBytes(
            userId: String?,
            state: UserLibraryState
        ): Long {
            val uid = userId?.trim().orEmpty()
            if (uid.isEmpty()) return 0L

            var total = SETTINGS_PREFS_ESTIMATED_BYTES
            total += firestoreDocNameBytes("users", uid, "settings", "preferences")

            for (track in state.likedTracks) {
                total += firestoreTrackDocBytes(
                    uid = uid,
                    collection = "liked_tracks",
                    track = track,
                    extraBytes = firestoreIntFieldBytes("likedAtMs")
                )
            }
            for (track in state.dislikedTracks) {
                total += firestoreTrackDocBytes(
                    uid = uid,
                    collection = "disliked_tracks",
                    track = track,
                    extraBytes = firestoreIntFieldBytes("dislikedAtMs")
                )
            }
            for (playlist in state.playlists) {
                total += firestoreDocNameBytes("users", uid, "playlists", playlist.id) +
                    firestoreStringFieldBytes("userId", uid) +
                    firestoreStringFieldBytes("playlistId", playlist.id) +
                    firestoreStringFieldBytes("name", playlist.name.take(80)) +
                    firestoreIntFieldBytes("createdAtMs") +
                    firestoreIntFieldBytes("updatedAtMs") +
                    (utf8Length("createdAt") + 1L + FIRESTORE_TIMESTAMP_VALUE_BYTES) +
                    (utf8Length("updatedAt") + 1L + FIRESTORE_TIMESTAMP_VALUE_BYTES) +
                    FIRESTORE_DOC_OVERHEAD_BYTES

                val trackExtra = firestoreIntFieldBytes("position") + firestoreIntFieldBytes("addedAtMs")
                for (track in playlist.tracks) {
                    total += firestoreTrackDocBytes(
                        uid = uid,
                        collection = "playlists",
                        track = track,
                        extraBytes = trackExtra,
                        playlistId = playlist.id
                    )
                }
            }
            val historyExtra = firestoreIntFieldBytes("playedAtMs") +
                firestoreIntFieldBytes("playCount") +
                firestoreIntFieldBytes("totalPlayedMs")
            for (entry in state.history) {
                total += firestoreTrackDocBytes(
                    uid = uid,
                    collection = "listening_history",
                    track = entry.track,
                    extraBytes = historyExtra
                )
            }
            for (videoId in state.deletedLyricsVideoIds) {
                total += firestoreDocNameBytes("users", uid, "deleted_lyrics", videoId) +
                    firestoreStringFieldBytes("userId", uid) +
                    firestoreStringFieldBytes("videoId", videoId) +
                    firestoreIntFieldBytes("deletedAtMs") +
                    (utf8Length("createdAt") + 1L + FIRESTORE_TIMESTAMP_VALUE_BYTES) +
                    (utf8Length("updatedAt") + 1L + FIRESTORE_TIMESTAMP_VALUE_BYTES) +
                    FIRESTORE_DOC_OVERHEAD_BYTES
            }
            for (videoId in state.unplayableVideoIds) {
                total += firestoreDocNameBytes("users", uid, "track_audio_status", videoId) +
                    firestoreStringFieldBytes("userId", uid) +
                    firestoreStringFieldBytes("videoId", videoId) +
                    firestoreStringFieldBytes("status", "unplayable") +
                    firestoreIntFieldBytes("checkedAtMs") +
                    (utf8Length("createdAt") + 1L + FIRESTORE_TIMESTAMP_VALUE_BYTES) +
                    (utf8Length("updatedAt") + 1L + FIRESTORE_TIMESTAMP_VALUE_BYTES) +
                    FIRESTORE_DOC_OVERHEAD_BYTES
            }
            return total.coerceAtLeast(0L)
        }
    }

    private fun normalizeHistory(entries: List<HistoryEntry>): List<HistoryEntry> =
        entries
            .sortedByDescending { it.playedAtMs }
            .distinctBy { it.track.videoId }
            .take(MAX_HISTORY_ENTRIES)

    private fun mergeListeningEvents(
        primary: List<ListeningEvent>,
        secondary: List<ListeningEvent>
    ): List<ListeningEvent> {
        if (primary.isEmpty()) return secondary.sortedByDescending { it.timestampMs }.take(MAX_LISTENING_EVENTS)
        if (secondary.isEmpty()) return primary.sortedByDescending { it.timestampMs }.take(MAX_LISTENING_EVENTS)
        val byId = LinkedHashMap<String, ListeningEvent>(primary.size + secondary.size)
        for (ev in primary) {
            byId[ev.id] = ev
        }
        for (ev in secondary) {
            val prev = byId[ev.id]
            byId[ev.id] = if (prev == null) ev else if (ev.listenedMs > prev.listenedMs) ev else prev
        }
        return byId.values.sortedByDescending { it.timestampMs }.take(MAX_LISTENING_EVENTS)
    }

    private fun readAnalyticsEventsFileLocked(): List<ListeningEvent> {
        if (!analyticsEventsFile.exists()) return emptyList()
        return runCatching {
            val stored = analyticsEventsFile.readText()
            val raw = LocalDataCipher.decryptOrLegacyPlaintext(stored) ?: return emptyList()
            lastPersistedAnalyticsJson = raw
            val arr = JSONArray(raw)
            parseListeningEvents(arr)
        }.getOrElse { err ->
            Log.w("SdLibrary", "Failed to read local analytics events", err)
            emptyList()
        }
    }

    private fun writeAnalyticsEventsFileLocked(events: List<ListeningEvent>) {
        runCatching {
            val payload = encodeListeningEvents(events).toString()
            if (payload == lastPersistedAnalyticsJson && analyticsEventsFile.exists()) return
            val encryptedPayload = LocalDataCipher.encrypt(payload)
            val temp = File(libraryDir, "analytics_events_v1.tmp")
            temp.writeText(encryptedPayload)
            if (!temp.renameTo(analyticsEventsFile)) {
                analyticsEventsFile.writeText(encryptedPayload)
                temp.delete()
            }
            lastPersistedAnalyticsJson = payload
        }.onFailure { err ->
            Log.w("SdLibrary", "Failed to save local analytics events", err)
        }
    }

    suspend fun loadFromDisk() = withContext(Dispatchers.IO) {
        storageMutex.withLock {
            val dedicatedAnalytics = readAnalyticsEventsFileLocked()
            val dbOfflineEntries = runCatching {
                offlineDao.getAll().map { it.toOfflineTrack() }
            }.getOrDefault(emptyList())
            if (!libraryFile.exists()) {
                val resolvedOffline = resolveAndHealOfflineEntriesLocked(dbOfflineEntries, emptyList())
                if (dedicatedAnalytics.isNotEmpty() || resolvedOffline.isNotEmpty()) {
                    _state.update { cur ->
                        cur.copy(
                            listeningEvents = if (dedicatedAnalytics.isNotEmpty()) dedicatedAnalytics else cur.listeningEvents,
                            offlineTracks = resolvedOffline,
                            offlineIds = resolvedOffline.mapTo(HashSet()) { it.track.videoId }
                        )
                    }
                }
                return@withLock
            }
            runCatching {
                val storedText = libraryFile.readText()
                val rawText = LocalDataCipher.decryptOrLegacyPlaintext(storedText)
                    ?: run {
                        val resolvedOffline = resolveAndHealOfflineEntriesLocked(dbOfflineEntries, emptyList())
                        if (dedicatedAnalytics.isNotEmpty() || resolvedOffline.isNotEmpty()) {
                            _state.update { cur ->
                                cur.copy(
                                    listeningEvents = if (dedicatedAnalytics.isNotEmpty()) dedicatedAnalytics else cur.listeningEvents,
                                    offlineTracks = resolvedOffline,
                                    offlineIds = resolvedOffline.mapTo(HashSet()) { it.track.videoId }
                                )
                            }
                        }
                        return@withLock
                    }
                lastPersistedJson = rawText
                val root = JSONObject(rawText)
                val liked = parseTrackList(root.optJSONArray("likedTracks"))
                val disliked = parseTrackList(root.optJSONArray("dislikedTracks"))
                val playlists = parsePlaylists(root.optJSONArray("playlists"))
                val history = normalizeHistory(parseHistory(root.optJSONArray("history")))
                val embeddedEvents = parseListeningEvents(root.optJSONArray("listeningEvents"))
                val listeningEvents = mergeListeningEvents(dedicatedAnalytics, embeddedEvents)
                if (listeningEvents.isNotEmpty() && !analyticsEventsFile.exists()) {
                    writeAnalyticsEventsFileLocked(listeningEvents)
                }
                val jsonOfflineEntries = parseOfflineTracks(root.optJSONArray("offlineTracks"))
                val offline = resolveAndHealOfflineEntriesLocked(dbOfflineEntries, jsonOfflineEntries)
                val deletedLyrics = buildSet {
                    val arr = root.optJSONArray("deletedLyricsVideoIds")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val unplayableSchema = root.optInt("unplayableSchemaVersion", 1)
                val unplayableIds = if (unplayableSchema < UNPLAYABLE_SCHEMA_VERSION) {
                    // One-time recovery from legacy schema where 403/410/LOGIN_REQUIRED/background probes hid playable songs
                    emptySet()
                } else {
                    buildSet {
                        val arr = root.optJSONArray("unplayableVideoIds")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                            }
                        }
                    }
                }
                val lastSynced = root.optLong("lastSyncedAtMs", 0L).takeIf { it > 0L }
                cloudOwnerUid = root.optString("cloudOwnerUid", "")
                    .ifBlank { root.optString("likedOwnerUid", "") }
                    .trim()

                _state.value = UserLibraryState(
                    likedTracks = liked,
                    likedIds = liked.mapTo(HashSet()) { it.videoId },
                    dislikedTracks = disliked,
                    dislikedIds = disliked.mapTo(HashSet()) { it.videoId },
                    playlists = playlists,
                    history = history,
                    listeningEvents = listeningEvents,
                    offlineTracks = offline,
                    offlineIds = offline.mapTo(HashSet()) { it.track.videoId },
                    deletedLyricsVideoIds = deletedLyrics,
                    unplayableVideoIds = unplayableIds,
                    lastSyncedAtMs = lastSynced,
                    syncStatusText = if (lastSynced != null) "Synced with Cloud" else "Saved on device"
                )
            }.onFailure { err ->
                Log.w("SdLibrary", "Failed to read local library cache", err)
                if (dedicatedAnalytics.isNotEmpty()) {
                    _state.update { it.copy(listeningEvents = dedicatedAnalytics) }
                }
            }
        }
    }

    private suspend fun persistToDisk(snapshot: UserLibraryState, syncAnalyticsFile: Boolean = false) = withContext(Dispatchers.IO) {
        storageMutex.withLock {
            if (syncAnalyticsFile) {
                writeAnalyticsEventsFileLocked(snapshot.listeningEvents)
            }
            runCatching {
                val root = JSONObject().apply {
                    put("likedTracks", encodeTrackList(snapshot.likedTracks))
                    put("dislikedTracks", encodeTrackList(snapshot.dislikedTracks))
                    put("playlists", encodePlaylists(snapshot.playlists))
                    put("history", encodeHistory(snapshot.history))
                    put("listeningEvents", encodeListeningEvents(snapshot.listeningEvents))
                    put("offlineTracks", encodeOfflineTracks(snapshot.offlineTracks))
                    put("deletedLyricsVideoIds", JSONArray(snapshot.deletedLyricsVideoIds.toList()))
                    put("unplayableVideoIds", JSONArray(snapshot.unplayableVideoIds.toList()))
                    put("unplayableSchemaVersion", UNPLAYABLE_SCHEMA_VERSION)
                    put("lastSyncedAtMs", snapshot.lastSyncedAtMs ?: 0L)
                    put("cloudOwnerUid", cloudOwnerUid)
                    put("likedOwnerUid", cloudOwnerUid)
                }
                val payload = root.toString()
                if (payload == lastPersistedJson && libraryFile.exists()) return@withLock
                val encryptedPayload = LocalDataCipher.encrypt(payload)
                val temp = File(libraryDir, "library_v1.tmp")
                temp.writeText(encryptedPayload)
                if (!temp.renameTo(libraryFile)) {
                    libraryFile.writeText(encryptedPayload)
                    temp.delete()
                }
                lastPersistedJson = payload
            }.onFailure { err ->
                Log.w("SdLibrary", "Failed to save local library cache", err)
            }
        }
    }

    suspend fun toggleLike(track: QueueTrack, session: AuthSession?): Boolean {
        var added = false
        val updated = _state.updateAndGet { cur ->
            val exists = track.videoId in cur.likedIds
            added = !exists
            val nextLiked = if (exists) {
                cur.likedTracks.filterNot { it.videoId == track.videoId }
            } else {
                listOf(track) + cur.likedTracks.filterNot { it.videoId == track.videoId }
            }
            val nextDisliked = if (added) {
                cur.dislikedTracks.filterNot { it.videoId == track.videoId }
            } else cur.dislikedTracks
            cur.copy(
                likedTracks = nextLiked,
                likedIds = nextLiked.mapTo(HashSet()) { it.videoId },
                dislikedTracks = nextDisliked,
                dislikedIds = nextDisliked.mapTo(HashSet()) { it.videoId }
            )
        }
        persistToDisk(updated)
        return added
    }

    fun getGuestLikedTracksForMigration(): List<QueueTrack> =
        if (cloudOwnerUid.isBlank()) _state.value.likedTracks else emptyList()

    fun getGuestLibraryForMigration(): GuestLibraryMigrationData? {
        if (cloudOwnerUid.isNotBlank()) return null
        val cur = _state.value
        val migration = GuestLibraryMigrationData(
            likedTracks = cur.likedTracks,
            dislikedTracks = cur.dislikedTracks,
            playlists = cur.playlists,
            history = cur.history,
            deletedLyricsVideoIds = cur.deletedLyricsVideoIds
        )
        return if (migration.isEmpty) null else migration
    }

    suspend fun replaceLikedTracksFromFirebase(tracks: List<QueueTrack>, ownerUid: String) {
        cloudOwnerUid = ownerUid
        val likedIdSet = tracks.mapTo(HashSet()) { it.videoId }
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            val nextDisliked = cur.dislikedTracks.filterNot { it.videoId in likedIdSet }
            cur.copy(
                likedTracks = tracks,
                likedIds = likedIdSet,
                dislikedTracks = nextDisliked,
                dislikedIds = nextDisliked.mapTo(HashSet()) { it.videoId },
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Cloud",
                syncError = null
            )
        }
        persistToDisk(updated)
    }

    suspend fun replaceDislikedTracksFromFirebase(tracks: List<QueueTrack>, ownerUid: String) {
        cloudOwnerUid = ownerUid
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            val filtered = tracks.filterNot { it.videoId in cur.likedIds }
            cur.copy(
                dislikedTracks = filtered,
                dislikedIds = filtered.mapTo(HashSet()) { it.videoId },
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Cloud",
                syncError = null
            )
        }
        persistToDisk(updated)
    }

    suspend fun replacePlaylistsFromFirebase(playlists: List<UserPlaylist>, ownerUid: String) {
        cloudOwnerUid = ownerUid
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                playlists = playlists,
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Cloud",
                syncError = null
            )
        }
        persistToDisk(updated)
    }

    suspend fun replaceHistoryFromFirebase(history: List<HistoryEntry>, ownerUid: String) {
        cloudOwnerUid = ownerUid
        val normalizedHistory = normalizeHistory(history)
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            val existingPlayedMsById = cur.history.associate { it.track.videoId to it.totalPlayedMs }
            val merged = normalizedHistory.map { remote ->
                val localPlayed = existingPlayedMsById[remote.track.videoId] ?: 0L
                val bestPlayed = maxOf(remote.totalPlayedMs, localPlayed)
                if (bestPlayed != remote.totalPlayedMs) remote.copy(totalPlayedMs = bestPlayed) else remote
            }
            cur.copy(
                history = merged,
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Cloud",
                syncError = null
            )
        }
        persistToDisk(updated)
    }

    suspend fun replaceDeletedLyricsFromFirebase(deletedIds: Set<String>, ownerUid: String) {
        cloudOwnerUid = ownerUid
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                deletedLyricsVideoIds = deletedIds,
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Cloud",
                syncError = null
            )
        }
        persistToDisk(updated)
    }

    suspend fun applyTrackAudioStatusesFromFirebase(statusMap: Map<String, String>, ownerUid: String): Set<String> {
        cloudOwnerUid = ownerUid
        val now = System.currentTimeMillis()
        val unplayableFromCloud = statusMap.entries
            .filter { it.value.equals("unplayable", ignoreCase = true) }
            .mapTo(HashSet()) { it.key }
        val playableFromCloud = statusMap.entries
            .filter { it.value.equals("playable", ignoreCase = true) }
            .mapTo(HashSet()) { it.key }

        val updated = _state.updateAndGet { cur ->
            val merged = (cur.unplayableVideoIds - playableFromCloud) + unplayableFromCloud
            cur.copy(
                unplayableVideoIds = merged,
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Cloud",
                syncError = null
            )
        }
        persistToDisk(updated)
        return updated.unplayableVideoIds
    }

    suspend fun markTrackUnplayableLocal(videoId: String) {
        val clean = videoId.trim()
        if (clean.isEmpty() || clean in _state.value.unplayableVideoIds) return
        val updated = _state.updateAndGet { cur ->
            cur.copy(unplayableVideoIds = cur.unplayableVideoIds + clean)
        }
        persistToDisk(updated)
    }

    suspend fun markTrackPlayableLocal(videoId: String) {
        val clean = videoId.trim()
        if (clean.isEmpty() || clean !in _state.value.unplayableVideoIds) return
        val updated = _state.updateAndGet { cur ->
            cur.copy(unplayableVideoIds = cur.unplayableVideoIds - clean)
        }
        persistToDisk(updated)
    }

    suspend fun replaceAllAccountLibraryFromFirebase(
        likedTracks: List<QueueTrack>,
        dislikedTracks: List<QueueTrack>,
        playlists: List<UserPlaylist>,
        history: List<HistoryEntry>,
        deletedLyricsVideoIds: Set<String>,
        ownerUid: String
    ) {
        cloudOwnerUid = ownerUid
        val likedIdSet = likedTracks.mapTo(HashSet()) { it.videoId }
        val filteredDisliked = dislikedTracks.filterNot { it.videoId in likedIdSet }
        val normalizedHistory = normalizeHistory(history)
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                likedTracks = likedTracks,
                likedIds = likedIdSet,
                dislikedTracks = filteredDisliked,
                dislikedIds = filteredDisliked.mapTo(HashSet()) { it.videoId },
                playlists = playlists,
                history = normalizedHistory,
                deletedLyricsVideoIds = deletedLyricsVideoIds,
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Cloud",
                syncError = null
            )
        }
        persistToDisk(updated)
    }

    suspend fun clearAccountDataOnSignOut() {
        cloudOwnerUid = ""
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                likedTracks = emptyList(),
                likedIds = emptySet(),
                dislikedTracks = emptyList(),
                dislikedIds = emptySet(),
                playlists = emptyList(),
                history = emptyList(),
                deletedLyricsVideoIds = emptySet(),
                unplayableVideoIds = emptySet(),
                isSyncing = false,
                lastSyncedAtMs = null,
                syncStatusText = "Not signed in · Sign in to sync with Cloud",
                syncError = null
            )
        }
        persistToDisk(updated)
    }

    suspend fun clearLikedTracksOnSignOut() {
        clearAccountDataOnSignOut()
    }

    fun setCloudSyncStatus(isSyncing: Boolean, statusText: String? = null, syncError: String? = null) {
        _state.update { cur ->
            cur.copy(
                isSyncing = isSyncing,
                syncStatusText = statusText ?: cur.syncStatusText,
                syncError = syncError
            )
        }
    }

    suspend fun toggleDislike(track: QueueTrack, session: AuthSession?): Boolean {
        var added = false
        val updated = _state.updateAndGet { cur ->
            val exists = track.videoId in cur.dislikedIds
            added = !exists
            val nextDisliked = if (exists) {
                cur.dislikedTracks.filterNot { it.videoId == track.videoId }
            } else {
                listOf(track) + cur.dislikedTracks.filterNot { it.videoId == track.videoId }
            }
            val nextLiked = if (added) {
                cur.likedTracks.filterNot { it.videoId == track.videoId }
            } else cur.likedTracks
            cur.copy(
                likedTracks = nextLiked,
                likedIds = nextLiked.mapTo(HashSet()) { it.videoId },
                dislikedTracks = nextDisliked,
                dislikedIds = nextDisliked.mapTo(HashSet()) { it.videoId }
            )
        }
        persistToDisk(updated)
        return added
    }

    suspend fun createPlaylist(name: String, initialTrack: QueueTrack? = null, session: AuthSession?): UserPlaylist {
        val cleanName = name.trim().take(60).ifBlank { "My Playlist" }
        val now = System.currentTimeMillis()
        val playlist = UserPlaylist(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            createdAtMs = now,
            updatedAtMs = now,
            tracks = if (initialTrack != null) listOf(initialTrack) else emptyList()
        )
        val updated = _state.updateAndGet { cur ->
            cur.copy(playlists = listOf(playlist) + cur.playlists)
        }
        persistToDisk(updated)
        return playlist
    }

    data class SavedPlaylistResult(
        val playlist: UserPlaylist,
        val alreadyExisted: Boolean,
        val addedTracksCount: Int
    )

    suspend fun savePlaylist(
        name: String,
        tracks: List<QueueTrack>,
        session: AuthSession?
    ): SavedPlaylistResult {
        val cleanName = name.trim().take(60).ifBlank { "Saved Playlist" }
        val dedupedTracks = LinkedHashMap<String, QueueTrack>().apply {
            tracks.forEach { tr ->
                if (tr.videoId.isNotBlank() && !containsKey(tr.videoId)) {
                    put(tr.videoId, tr)
                }
            }
        }.values.toList()
        val now = System.currentTimeMillis()
        var existed = false
        var addedCount = dedupedTracks.size
        var savedPlaylist: UserPlaylist? = null

        val updated = _state.updateAndGet { cur ->
            val existingIdx = cur.playlists.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
            if (existingIdx >= 0) {
                existed = true
                val existing = cur.playlists[existingIdx]
                val existingIds = existing.tracks.mapTo(mutableSetOf()) { it.videoId }
                val newTracks = dedupedTracks.filter { it.videoId !in existingIds }
                addedCount = newTracks.size
                val merged = existing.copy(
                    tracks = existing.tracks + newTracks,
                    updatedAtMs = now
                )
                savedPlaylist = merged
                cur.copy(
                    playlists = cur.playlists.toMutableList().apply { set(existingIdx, merged) }
                )
            } else {
                val created = UserPlaylist(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    createdAtMs = now,
                    updatedAtMs = now,
                    tracks = dedupedTracks
                )
                savedPlaylist = created
                cur.copy(playlists = listOf(created) + cur.playlists)
            }
        }
        persistToDisk(updated)
        return SavedPlaylistResult(
            playlist = requireNotNull(savedPlaylist),
            alreadyExisted = existed,
            addedTracksCount = addedCount
        )
    }

    suspend fun renamePlaylist(playlistId: String, newName: String, session: AuthSession?) {
        val clean = newName.trim().take(60)
        if (clean.isBlank()) return
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                playlists = cur.playlists.map {
                    if (it.id == playlistId) it.copy(name = clean, updatedAtMs = now) else it
                }
            )
        }
        persistToDisk(updated)
    }

    suspend fun deletePlaylist(playlistId: String, session: AuthSession?) {
        val updated = _state.updateAndGet { cur ->
            cur.copy(playlists = cur.playlists.filterNot { it.id == playlistId })
        }
        persistToDisk(updated)
    }

    suspend fun addTrackToPlaylistWithMeta(playlistId: String, track: QueueTrack): PlaylistTrackAddition {
        var added = false
        val now = System.currentTimeMillis()
        var position = 0
        var targetPlaylist: UserPlaylist? = null
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                playlists = cur.playlists.map { pl ->
                    if (pl.id != playlistId) pl
                    else if (pl.tracks.any { it.videoId == track.videoId }) {
                        targetPlaylist = pl
                        pl
                    } else {
                        added = true
                        position = pl.tracks.size
                        val nextPl = pl.copy(tracks = pl.tracks + track, updatedAtMs = now)
                        targetPlaylist = nextPl
                        nextPl
                    }
                }
            )
        }
        if (added) {
            persistToDisk(updated)
        }
        return PlaylistTrackAddition(added = added, playlist = targetPlaylist, position = position)
    }

    suspend fun addTrackToPlaylist(playlistId: String, track: QueueTrack, session: AuthSession?): Boolean {
        return addTrackToPlaylistWithMeta(playlistId, track).added
    }

    suspend fun removeTrackFromPlaylist(playlistId: String, videoId: String, session: AuthSession?) {
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                playlists = cur.playlists.map { pl ->
                    if (pl.id == playlistId) {
                        pl.copy(tracks = pl.tracks.filterNot { it.videoId == videoId }, updatedAtMs = now)
                    } else pl
                }
            )
        }
        persistToDisk(updated)
    }

    suspend fun recordHistory(track: QueueTrack, session: AuthSession?): HistoryEntry {
        val now = System.currentTimeMillis()
        var createdEntry = HistoryEntry(track = track, playedAtMs = now, playCount = 1, totalPlayedMs = 0L)
        val updated = _state.updateAndGet { cur ->
            val existing = cur.history.firstOrNull { it.track.videoId == track.videoId }
            val nextCount = (existing?.playCount ?: 0) + 1
            val existingPlayedMs = existing?.totalPlayedMs ?: 0L
            val entry = HistoryEntry(
                track = track,
                playedAtMs = now,
                playCount = nextCount,
                totalPlayedMs = existingPlayedMs
            )
            createdEntry = entry
            val nextList = (listOf(entry) + cur.history.filterNot { it.track.videoId == track.videoId })
                .take(MAX_HISTORY_ENTRIES)
            val event = ListeningEvent(
                id = UUID.randomUUID().toString(),
                videoId = track.videoId,
                title = track.title,
                artist = track.artist,
                artists = track.artists,
                albumName = track.album?.name,
                albumBrowseId = track.album?.browseId,
                thumbnail = track.thumbnail,
                durationSeconds = track.durationSeconds,
                listenedMs = 0L,
                timestampMs = now
            )
            val nextEvents = (listOf(event) + cur.listeningEvents).take(MAX_LISTENING_EVENTS)
            cur.copy(history = nextList, listeningEvents = nextEvents)
        }
        persistToDisk(updated, syncAnalyticsFile = true)
        return createdEntry
    }

    suspend fun recordPlayDuration(videoId: String, deltaMs: Long): HistoryEntry? {
        if (videoId.isBlank() || deltaMs <= 0L) return null
        val clampedDelta = deltaMs.coerceAtMost(30 * 60 * 1000L)
        var updatedEntry: HistoryEntry? = null
        val updated = _state.updateAndGet { cur ->
            val idx = cur.history.indexOfFirst { it.track.videoId == videoId }
            if (idx < 0) return@updateAndGet cur
            val existing = cur.history[idx]
            val nextPlayed = (existing.totalPlayedMs + clampedDelta).coerceAtLeast(0L)
            val nextEntry = existing.copy(totalPlayedMs = nextPlayed)
            updatedEntry = nextEntry
            val nextList = cur.history.toMutableList().apply { set(idx, nextEntry) }
            val evIdx = cur.listeningEvents.indexOfFirst { it.videoId == videoId }
            val nextEvents = if (evIdx >= 0) {
                cur.listeningEvents.toMutableList().apply {
                    val ev = this[evIdx]
                    set(evIdx, ev.copy(listenedMs = (ev.listenedMs + clampedDelta).coerceAtMost(30 * 60 * 1000L)))
                }
            } else {
                val track = existing.track
                val synthesized = ListeningEvent(
                    id = UUID.randomUUID().toString(),
                    videoId = track.videoId,
                    title = track.title,
                    artist = track.artist,
                    artists = track.artists,
                    albumName = track.album?.name,
                    albumBrowseId = track.album?.browseId,
                    thumbnail = track.thumbnail,
                    durationSeconds = track.durationSeconds,
                    listenedMs = clampedDelta,
                    timestampMs = existing.playedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
                (listOf(synthesized) + cur.listeningEvents).take(MAX_LISTENING_EVENTS)
            }
            cur.copy(history = nextList, listeningEvents = nextEvents)
        }
        if (updatedEntry != null) {
            persistToDisk(updated, syncAnalyticsFile = true)
        }
        return updatedEntry
    }

    suspend fun clearHistory(session: AuthSession?) {
        val updated = _state.updateAndGet { it.copy(history = emptyList(), listeningEvents = emptyList()) }
        persistToDisk(updated, syncAnalyticsFile = true)
    }

    suspend fun markLyricsDeleted(videoId: String) {
        val updated = _state.updateAndGet { cur ->
            cur.copy(deletedLyricsVideoIds = cur.deletedLyricsVideoIds + videoId)
        }
        persistToDisk(updated)
    }

    suspend fun unmarkLyricsDeleted(videoId: String) {
        if (videoId !in _state.value.deletedLyricsVideoIds) return
        val updated = _state.updateAndGet { cur ->
            cur.copy(deletedLyricsVideoIds = cur.deletedLyricsVideoIds - videoId)
        }
        persistToDisk(updated)
    }

    suspend fun saveOfflineTrack(offline: OfflineTrack) {
        withContext(Dispatchers.IO) {
            runCatching {
                offlineDao.upsert(offline.toEntity(isManualDownload = !isInAutoSaveDirPath(offline.localPath)))
            }.onFailure { err ->
                Log.w("SdLibrary", "Failed to persist offline track in Room DB", err)
            }
        }
        val updated = _state.updateAndGet { cur ->
            val next = listOf(offline) + cur.offlineTracks.filterNot { it.track.videoId == offline.track.videoId }
            cur.copy(
                offlineTracks = next,
                offlineIds = next.mapTo(HashSet()) { it.track.videoId }
            )
        }
        persistToDisk(updated)
    }

    /**
     * Re-indexes downloaded tracks strictly from the persistent Room SQLite database + app-private
     * `filesDir` folders (called after legacy migration completes). Never wipes Room records just
     * because `cacheDir` was cleared by a Speed Boost / cleaner app.
     */
    suspend fun reindexOfflineTracksFromDb() = withContext(Dispatchers.IO) {
        val dbEntries = runCatching {
            offlineDao.getAll().map { it.toOfflineTrack() }
        }.getOrDefault(emptyList())
        if (dbEntries.isEmpty() && _state.value.offlineTracks.isEmpty()) return@withContext
        val resolved = resolveAndHealOfflineEntriesLocked(dbEntries, _state.value.offlineTracks)
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                offlineTracks = resolved,
                offlineIds = resolved.mapTo(HashSet()) { it.track.videoId }
            )
        }
        persistToDisk(updated)
    }

    suspend fun removeOfflineTrack(videoId: String) {
        val existing = _state.value.offlineTracks.firstOrNull { it.track.videoId == videoId }
        withContext(Dispatchers.IO) {
            runCatching {
                offlineDao.deleteById(videoId)
            }.onFailure { err ->
                Log.w("SdLibrary", "Failed to delete offline track from Room DB", err)
            }
            val safeId = videoId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            existing?.let { offline ->
                if (MediaStoreVault.isContentUri(offline.localPath)) {
                    MediaStoreVault.deleteContentUri(context, offline.localPath)
                } else {
                    runCatching { File(offline.localPath).delete() }
                }
            }
            MediaStoreVault.deleteVaultEntries(context, safeId)
            val cleanupDirs = buildSet {
                existing?.takeIf { !MediaStoreVault.isContentUri(it.localPath) }
                    ?.let { File(it.localPath).parentFile?.let(::add) }
                add(File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME))
                add(File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME))
                add(File(context.filesDir, OfflineDownloadManager.LEGACY_OFFLINE_DIR_NAME))
            }
            for (dir in cleanupDirs) {
                runCatching { File(dir, "$safeId.jpg").delete() }
                runCatching { File(dir, "$safeId.part").delete() }
            }
        }
        val updated = _state.updateAndGet { cur ->
            val next = cur.offlineTracks.filterNot { it.track.videoId == videoId }
            cur.copy(
                offlineTracks = next,
                offlineIds = next.mapTo(HashSet()) { it.track.videoId }
            )
        }
        persistToDisk(updated)
    }

    private suspend fun resolveAndHealOfflineEntriesLocked(
        dbEntries: List<OfflineTrack>,
        fallbackEntries: List<OfflineTrack>
    ): List<OfflineTrack> {
        val mergedById = LinkedHashMap<String, OfflineTrack>()
        for (entry in dbEntries) {
            val id = entry.track.videoId
            if (id.isNotBlank()) mergedById[id] = entry
        }
        for (entry in fallbackEntries) {
            val id = entry.track.videoId
            if (id.isBlank()) continue
            val existing = mergedById[id]
            if (existing == null || entry.downloadedAtMs > existing.downloadedAtMs) {
                mergedById[id] = entry
            }
        }

        val healedToPersist = mutableListOf<OfflineTrack>()
        val dbIds = dbEntries.mapTo(HashSet()) { it.track.videoId }
        val resolved = mergedById.values
            .sortedByDescending { it.downloadedAtMs }
            .mapNotNull { entry ->
                val fixed = resolveProtectedOfflineEntry(entry) ?: return@mapNotNull null
                if (entry.track.videoId !in dbIds || fixed.localPath != entry.localPath || fixed.sizeBytes != entry.sizeBytes) {
                    healedToPersist.add(fixed)
                }
                fixed
            }

        if (healedToPersist.isNotEmpty()) {
            runCatching {
                offlineDao.upsertAll(
                    healedToPersist.map { it.toEntity(isManualDownload = !isInAutoSaveDirPath(it.localPath)) }
                )
            }
        }
        return resolved
    }

    private fun resolveProtectedOfflineEntry(entry: OfflineTrack): OfflineTrack? {
        val safeId = entry.track.videoId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val protectedDirs = listOf(
            File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME),
            File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME)
        )
        val extensions = listOf(
            OfflineDownloadManager.PRIVATE_AUDIO_EXTENSION,
            "m4a", "mp3", "webm", "aac", "ogg", "opus", "audio", "flac", "wav", "mka", "amr"
        )
        for (dir in protectedDirs) {
            for (ext in extensions) {
                val candidate = File(dir, "$safeId.$ext")
                if (candidate.exists() && candidate.length() > 0L) {
                    return entry.copy(
                        localPath = candidate.absolutePath,
                        sizeBytes = candidate.length()
                    )
                }
            }
        }
        if (MediaStoreVault.isContentUri(entry.localPath)) {
            return entry.takeIf { MediaStoreVault.contentUriExists(context, it.localPath) }
        }
        if (entry.localPath.isNotBlank()) {
            val file = File(entry.localPath)
            if (file.exists()) {
                return entry
            }
        }
        return null
    }

    private fun isInAutoSaveDirPath(path: String): Boolean {
        if (path.isBlank() || MediaStoreVault.isContentUri(path)) return false
        val autoDir = File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME)
        val autoPath = runCatching { autoDir.canonicalPath }.getOrElse { autoDir.absolutePath }
        val filePath = runCatching { File(path).canonicalPath }.getOrElse { path }
        return filePath.startsWith(autoPath + File.separator)
    }

    private fun encodeTrack(t: QueueTrack): JSONObject = JSONObject().apply {
        put("videoId", t.videoId)
        put("title", t.title)
        put("artist", t.artist)
        put("thumbnail", t.thumbnail)
        put("duration", t.duration ?: "")
        put("durationSeconds", t.durationSeconds ?: 0)
        put("albumName", t.album?.name ?: "")
        put("albumBrowseId", t.album?.browseId ?: "")
        put("artists", JSONArray().apply {
            t.artists.forEach { a ->
                put(JSONObject().put("name", a.name).put("browseId", a.browseId ?: ""))
            }
        })
    }

    private fun parseTrack(obj: JSONObject): QueueTrack? {
        val vid = obj.optString("videoId").trim()
        if (vid.isEmpty()) return null
        val artistsArr = obj.optJSONArray("artists")
        val artists = mutableListOf<MusicArtistRef>()
        if (artistsArr != null) {
            for (i in 0 until artistsArr.length()) {
                val a = artistsArr.optJSONObject(i) ?: continue
                val n = a.optString("name").trim()
                if (n.isNotEmpty()) {
                    artists.add(MusicArtistRef(n, a.optString("browseId").trim().ifBlank { null }))
                }
            }
        }
        val albumName = obj.optString("albumName").trim()
        return QueueTrack(
            videoId = vid,
            title = obj.optString("title", "Untitled"),
            artist = obj.optString("artist", "Unknown Artist"),
            artists = artists,
            album = if (albumName.isNotEmpty()) {
                MusicAlbumRef(albumName, obj.optString("albumBrowseId").trim().ifBlank { null })
            } else null,
            thumbnail = obj.optString("thumbnail", ""),
            duration = obj.optString("duration").trim().ifBlank { null },
            durationSeconds = obj.optInt("durationSeconds", 0).takeIf { it > 0 }
        )
    }

    private fun encodeTrackList(list: List<QueueTrack>): JSONArray =
        JSONArray().apply { list.forEach { put(encodeTrack(it)) } }

    private fun parseTrackList(arr: JSONArray?): List<QueueTrack> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(::parseTrack)?.let(::add)
            }
        }
    }

    private fun encodePlaylists(list: List<UserPlaylist>): JSONArray = JSONArray().apply {
        list.forEach { pl ->
            put(
                JSONObject()
                    .put("id", pl.id)
                    .put("name", pl.name)
                    .put("createdAtMs", pl.createdAtMs)
                    .put("updatedAtMs", pl.updatedAtMs)
                    .put("tracks", encodeTrackList(pl.tracks))
            )
        }
    }

    private fun parsePlaylists(arr: JSONArray?): List<UserPlaylist> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isEmpty()) continue
                add(
                    UserPlaylist(
                        id = id,
                        name = obj.optString("name", "My Playlist"),
                        createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                        updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
                        tracks = parseTrackList(obj.optJSONArray("tracks"))
                    )
                )
            }
        }
    }

    private fun encodeHistory(list: List<HistoryEntry>): JSONArray = JSONArray().apply {
        list.forEach { h ->
            put(
                JSONObject()
                    .put("track", encodeTrack(h.track))
                    .put("playedAtMs", h.playedAtMs)
                    .put("playCount", h.playCount)
                    .put("totalPlayedMs", h.totalPlayedMs.coerceAtLeast(0L))
            )
        }
    }

    private fun parseHistory(arr: JSONArray?): List<HistoryEntry> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val track = obj.optJSONObject("track")?.let(::parseTrack) ?: continue
                add(
                    HistoryEntry(
                        track = track,
                        playedAtMs = obj.optLong("playedAtMs", System.currentTimeMillis()),
                        playCount = obj.optInt("playCount", 1).coerceAtLeast(1),
                        totalPlayedMs = obj.optLong("totalPlayedMs", 0L).coerceAtLeast(0L)
                    )
                )
            }
        }
    }

    private fun encodeListeningEvents(list: List<ListeningEvent>): JSONArray = JSONArray().apply {
        list.take(MAX_LISTENING_EVENTS).forEach { ev ->
            put(
                JSONObject()
                    .put("id", ev.id)
                    .put("videoId", ev.videoId)
                    .put("title", ev.title)
                    .put("artist", ev.artist)
                    .put("artists", JSONArray().apply {
                        ev.artists.forEach { a ->
                            put(JSONObject().put("name", a.name).put("browseId", a.browseId ?: ""))
                        }
                    })
                    .put("albumName", ev.albumName ?: "")
                    .put("albumBrowseId", ev.albumBrowseId ?: "")
                    .put("thumbnail", ev.thumbnail)
                    .put("durationSeconds", ev.durationSeconds ?: 0)
                    .put("listenedMs", ev.listenedMs.coerceAtLeast(0L))
                    .put("timestampMs", ev.timestampMs)
                    .put("genre", ev.genre ?: "")
                    .put("releaseYear", ev.releaseYear ?: 0)
            )
        }
    }

    private fun parseListeningEvents(arr: JSONArray?): List<ListeningEvent> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val vid = obj.optString("videoId").trim()
                if (vid.isEmpty()) continue
                val artistsArr = obj.optJSONArray("artists")
                val artists = mutableListOf<MusicArtistRef>()
                if (artistsArr != null) {
                    for (j in 0 until artistsArr.length()) {
                        val a = artistsArr.optJSONObject(j) ?: continue
                        val n = a.optString("name").trim()
                        if (n.isNotEmpty()) {
                            artists.add(MusicArtistRef(n, a.optString("browseId").trim().ifBlank { null }))
                        }
                    }
                }
                add(
                    ListeningEvent(
                        id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                        videoId = vid,
                        title = obj.optString("title", "Untitled"),
                        artist = obj.optString("artist", "Unknown Artist"),
                        artists = artists,
                        albumName = obj.optString("albumName").trim().ifBlank { null },
                        albumBrowseId = obj.optString("albumBrowseId").trim().ifBlank { null },
                        thumbnail = obj.optString("thumbnail", ""),
                        durationSeconds = obj.optInt("durationSeconds", 0).takeIf { it > 0 },
                        listenedMs = obj.optLong("listenedMs", 0L).coerceAtLeast(0L),
                        timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                        genre = obj.optString("genre").trim().ifBlank { null },
                        releaseYear = obj.optInt("releaseYear", 0).takeIf { it in 1950..2030 }
                    )
                )
            }
        }.sortedByDescending { it.timestampMs }.take(MAX_LISTENING_EVENTS)
    }

    private fun encodeOfflineTracks(list: List<OfflineTrack>): JSONArray = JSONArray().apply {
        list.forEach { o ->
            put(
                JSONObject()
                    .put("track", encodeTrack(o.track))
                    .put("localPath", o.localPath)
                    .put("sizeBytes", o.sizeBytes)
                    .put("downloadedAtMs", o.downloadedAtMs)
            )
        }
    }

    private fun parseOfflineTracks(arr: JSONArray?): List<OfflineTrack> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val track = obj.optJSONObject("track")?.let(::parseTrack) ?: continue
                val path = obj.optString("localPath").trim()
                if (path.isEmpty()) continue
                add(
                    OfflineTrack(
                        track = track,
                        localPath = path,
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        downloadedAtMs = obj.optLong("downloadedAtMs", System.currentTimeMillis())
                    )
                )
            }
        }
    }
}
