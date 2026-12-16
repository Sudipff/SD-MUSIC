package com.sdmusic.app.data.library

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.data.auth.AuthSession
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.UUID

@Immutable
data class UserLibraryState(
    val likedTracks: List<QueueTrack> = emptyList(),
    val likedIds: Set<String> = emptySet(),
    val dislikedTracks: List<QueueTrack> = emptyList(),
    val dislikedIds: Set<String> = emptySet(),
    val playlists: List<UserPlaylist> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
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
class UserLibraryRepository(
    private val context: Context,
    private val httpClient: OkHttpClient
) {
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val publishableKey: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val storageMutex = Mutex()
    private val libraryDir: File by lazy { File(context.filesDir, "sd_library").apply { mkdirs() } }
    private val libraryFile: File by lazy { File(libraryDir, "library_v1.json") }
    @Volatile
    private var cloudOwnerUid: String = ""

    private val _state = MutableStateFlow(UserLibraryState())
    val state: StateFlow<UserLibraryState> = _state.asStateFlow()

    suspend fun loadFromDisk() = withContext(Dispatchers.IO) {
        storageMutex.withLock {
            if (!libraryFile.exists()) return@withLock
            runCatching {
                val root = JSONObject(libraryFile.readText())
                val liked = parseTrackList(root.optJSONArray("likedTracks"))
                val disliked = parseTrackList(root.optJSONArray("dislikedTracks"))
                val playlists = parsePlaylists(root.optJSONArray("playlists"))
                val history = parseHistory(root.optJSONArray("history"))
                val offline = parseOfflineTracks(root.optJSONArray("offlineTracks"))
                    .filter { File(it.localPath).exists() }
                val deletedLyrics = buildSet {
                    val arr = root.optJSONArray("deletedLyricsVideoIds")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val unplayableIds = buildSet {
                    val arr = root.optJSONArray("unplayableVideoIds")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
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
                    offlineTracks = offline,
                    offlineIds = offline.mapTo(HashSet()) { it.track.videoId },
                    deletedLyricsVideoIds = deletedLyrics,
                    unplayableVideoIds = unplayableIds,
                    lastSyncedAtMs = lastSynced,
                    syncStatusText = if (lastSynced != null) "Synced with Firebase" else "Saved on device"
                )
            }.onFailure { err ->
                Log.w("SdLibrary", "Failed to read local library cache", err)
            }
        }
    }

    private suspend fun persistToDisk(snapshot: UserLibraryState) = withContext(Dispatchers.IO) {
        storageMutex.withLock {
            runCatching {
                val root = JSONObject().apply {
                    put("likedTracks", encodeTrackList(snapshot.likedTracks))
                    put("dislikedTracks", encodeTrackList(snapshot.dislikedTracks))
                    put("playlists", encodePlaylists(snapshot.playlists))
                    put("history", encodeHistory(snapshot.history))
                    put("offlineTracks", encodeOfflineTracks(snapshot.offlineTracks))
                    put("deletedLyricsVideoIds", JSONArray(snapshot.deletedLyricsVideoIds.toList()))
                    put("unplayableVideoIds", JSONArray(snapshot.unplayableVideoIds.toList()))
                    put("lastSyncedAtMs", snapshot.lastSyncedAtMs ?: 0L)
                    put("cloudOwnerUid", cloudOwnerUid)
                    put("likedOwnerUid", cloudOwnerUid)
                }
                val temp = File(libraryDir, "library_v1.tmp")
                temp.writeText(root.toString())
                if (!temp.renameTo(libraryFile)) {
                    libraryFile.writeText(root.toString())
                    temp.delete()
                }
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
        if (session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    if (added) {
                        upsertRow(activeSession, "sd_liked_tracks", trackRowJson(activeSession.user.id, track))
                        deleteByVideoId(activeSession, "sd_disliked_tracks", track.videoId)
                    } else {
                        deleteByVideoId(activeSession, "sd_liked_tracks", track.videoId)
                    }
                }
            }
        }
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
                syncStatusText = "Synced with Firebase",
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
                syncStatusText = "Synced with Firebase",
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
                syncStatusText = "Synced with Firebase",
                syncError = null
            )
        }
        persistToDisk(updated)
    }

    suspend fun replaceHistoryFromFirebase(history: List<HistoryEntry>, ownerUid: String) {
        cloudOwnerUid = ownerUid
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                history = history,
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Firebase",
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
                syncStatusText = "Synced with Firebase",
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
                syncStatusText = "Synced with Firebase",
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
        val now = System.currentTimeMillis()
        val updated = _state.updateAndGet { cur ->
            cur.copy(
                likedTracks = likedTracks,
                likedIds = likedIdSet,
                dislikedTracks = filteredDisliked,
                dislikedIds = filteredDisliked.mapTo(HashSet()) { it.videoId },
                playlists = playlists,
                history = history,
                deletedLyricsVideoIds = deletedLyricsVideoIds,
                isSyncing = false,
                lastSyncedAtMs = now,
                syncStatusText = "Synced with Firebase",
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
                syncStatusText = "Not signed in · Sign in to sync with Firebase",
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
        if (session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    if (added) {
                        upsertRow(activeSession, "sd_disliked_tracks", trackRowJson(activeSession.user.id, track))
                        deleteByVideoId(activeSession, "sd_liked_tracks", track.videoId)
                    } else {
                        deleteByVideoId(activeSession, "sd_disliked_tracks", track.videoId)
                    }
                }
            }
        }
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
        if (session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    upsertRow(
                        activeSession,
                        "sd_playlists",
                        JSONObject()
                            .put("id", playlist.id)
                            .put("user_id", activeSession.user.id)
                            .put("name", playlist.name)
                            .put("created_at_ms", playlist.createdAtMs)
                            .put("updated_at_ms", playlist.updatedAtMs)
                    )
                    if (initialTrack != null) {
                        upsertRow(
                            activeSession,
                            "sd_playlist_tracks",
                            playlistTrackRowJson(activeSession.user.id, playlist.id, initialTrack, 0)
                        )
                    }
                }
            }
        }
        return playlist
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
        if (session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    val pl = updated.playlists.firstOrNull { it.id == playlistId } ?: return@runCatching
                    upsertRow(
                        activeSession,
                        "sd_playlists",
                        JSONObject()
                            .put("id", pl.id)
                            .put("user_id", activeSession.user.id)
                            .put("name", pl.name)
                            .put("created_at_ms", pl.createdAtMs)
                            .put("updated_at_ms", pl.updatedAtMs)
                    )
                }
            }
        }
    }

    suspend fun deletePlaylist(playlistId: String, session: AuthSession?) {
        val updated = _state.updateAndGet { cur ->
            cur.copy(playlists = cur.playlists.filterNot { it.id == playlistId })
        }
        persistToDisk(updated)
        if (session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    executeRest(
                        session = activeSession,
                        path = "/rest/v1/sd_playlists?id=eq.${encode(playlistId)}&user_id=eq.${encode(activeSession.user.id)}",
                        method = "DELETE"
                    )
                }
            }
        }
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
        val result = addTrackToPlaylistWithMeta(playlistId, track)
        if (result.added && session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    upsertRow(
                        activeSession,
                        "sd_playlist_tracks",
                        playlistTrackRowJson(activeSession.user.id, playlistId, track, result.position)
                    )
                }
            }
        }
        return result.added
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
        if (session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    executeRest(
                        session = activeSession,
                        path = "/rest/v1/sd_playlist_tracks?playlist_id=eq.${encode(playlistId)}&video_id=eq.${encode(videoId)}&user_id=eq.${encode(activeSession.user.id)}",
                        method = "DELETE"
                    )
                }
            }
        }
    }

    suspend fun recordHistory(track: QueueTrack, session: AuthSession?): HistoryEntry {
        val now = System.currentTimeMillis()
        var createdEntry = HistoryEntry(track = track, playedAtMs = now, playCount = 1)
        val updated = _state.updateAndGet { cur ->
            val existing = cur.history.firstOrNull { it.track.videoId == track.videoId }
            val nextCount = (existing?.playCount ?: 0) + 1
            val entry = HistoryEntry(track = track, playedAtMs = now, playCount = nextCount)
            createdEntry = entry
            val nextList = (listOf(entry) + cur.history.filterNot { it.track.videoId == track.videoId }).take(120)
            cur.copy(history = nextList)
        }
        persistToDisk(updated)
        if (session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    upsertRow(
                        activeSession,
                        "sd_listening_history",
                        trackRowJson(activeSession.user.id, track)
                            .put("played_at_ms", createdEntry.playedAtMs)
                            .put("play_count", createdEntry.playCount)
                    )
                }
            }
        }
        return createdEntry
    }

    suspend fun clearHistory(session: AuthSession?) {
        val updated = _state.updateAndGet { it.copy(history = emptyList()) }
        persistToDisk(updated)
        if (session.canSyncWithSupabase()) {
            val activeSession = session!!
            withContext(Dispatchers.IO) {
                runCatching {
                    executeRest(
                        session = activeSession,
                        path = "/rest/v1/sd_listening_history?user_id=eq.${encode(activeSession.user.id)}",
                        method = "DELETE"
                    )
                }
            }
        }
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
        val updated = _state.updateAndGet { cur ->
            val next = listOf(offline) + cur.offlineTracks.filterNot { it.track.videoId == offline.track.videoId }
            cur.copy(
                offlineTracks = next,
                offlineIds = next.mapTo(HashSet()) { it.track.videoId }
            )
        }
        persistToDisk(updated)
    }

    suspend fun removeOfflineTrack(videoId: String) {
        val existing = _state.value.offlineTracks.firstOrNull { it.track.videoId == videoId }
        if (existing != null) {
            withContext(Dispatchers.IO) { runCatching { File(existing.localPath).delete() } }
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

    /**
     * Two-way merge sync between local device library and Supabase PostgreSQL tables.
     */
    private fun AuthSession?.canSyncWithSupabase(): Boolean =
        this != null && accessToken.isNotBlank()

    suspend fun syncWithSupabase(session: AuthSession?): Result<String> = withContext(Dispatchers.IO) {
        if (session == null) {
            _state.update {
                it.copy(
                    isSyncing = false,
                    syncStatusText = "Not signed in · Sign in to sync with cloud",
                    syncError = null
                )
            }
            return@withContext Result.failure(IllegalStateException("Sign in to sync your library."))
        }
        if (session.accessToken.isBlank()) {
            val local = _state.value
            val summary = "Signed in with Google · Saved on device (${local.likedTracks.size} likes, ${local.playlists.size} playlists)"
            _state.update {
                it.copy(
                    isSyncing = false,
                    syncStatusText = "Saved on device",
                    syncError = null
                )
            }
            return@withContext Result.success(summary)
        }
        if (supabaseUrl.isBlank() || publishableKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Supabase is not configured."))
        }

        _state.update { it.copy(isSyncing = true, syncError = null, syncStatusText = "Syncing with cloud...") }
        try {
            val uid = session.user.id
            val local = _state.value

            // 1. Push local likes, dislikes, playlists, history
            if (local.likedTracks.isNotEmpty()) {
                val arr = JSONArray()
                local.likedTracks.forEach { arr.put(trackRowJson(uid, it)) }
                upsertBatch(session, "sd_liked_tracks", arr)
            }
            if (local.dislikedTracks.isNotEmpty()) {
                val arr = JSONArray()
                local.dislikedTracks.forEach { arr.put(trackRowJson(uid, it)) }
                upsertBatch(session, "sd_disliked_tracks", arr)
            }
            if (local.playlists.isNotEmpty()) {
                val plArr = JSONArray()
                val ptArr = JSONArray()
                local.playlists.forEach { pl ->
                    plArr.put(
                        JSONObject()
                            .put("id", pl.id)
                            .put("user_id", uid)
                            .put("name", pl.name)
                            .put("created_at_ms", pl.createdAtMs)
                            .put("updated_at_ms", pl.updatedAtMs)
                    )
                    pl.tracks.forEachIndexed { idx, track ->
                        ptArr.put(playlistTrackRowJson(uid, pl.id, track, idx))
                    }
                }
                upsertBatch(session, "sd_playlists", plArr)
                if (ptArr.length() > 0) upsertBatch(session, "sd_playlist_tracks", ptArr)
            }
            if (local.history.isNotEmpty()) {
                val hArr = JSONArray()
                local.history.take(80).forEach { entry ->
                    hArr.put(
                        trackRowJson(uid, entry.track)
                            .put("played_at_ms", entry.playedAtMs)
                            .put("play_count", entry.playCount)
                    )
                }
                upsertBatch(session, "sd_listening_history", hArr)
            }

            // 2. Pull cloud records and merge
            val remoteLiked = fetchJsonArray(session, "/rest/v1/sd_liked_tracks?user_id=eq.${encode(uid)}&order=updated_at.desc")
                .let(::parseCloudTracks)
            val remoteDisliked = fetchJsonArray(session, "/rest/v1/sd_disliked_tracks?user_id=eq.${encode(uid)}&order=updated_at.desc")
                .let(::parseCloudTracks)
            val remotePlaylistsJson = fetchJsonArray(session, "/rest/v1/sd_playlists?user_id=eq.${encode(uid)}&order=updated_at_ms.desc")
            val remotePlaylistTracksJson = fetchJsonArray(session, "/rest/v1/sd_playlist_tracks?user_id=eq.${encode(uid)}&order=position.asc")
            val remoteHistoryJson = fetchJsonArray(session, "/rest/v1/sd_listening_history?user_id=eq.${encode(uid)}&order=played_at_ms.desc&limit=120")

            val mergedLiked = mergeTracks(local.likedTracks, remoteLiked)
            val mergedDisliked = mergeTracks(local.dislikedTracks, remoteDisliked)
                .filterNot { d -> mergedLiked.any { it.videoId == d.videoId } }

            val remoteTracksByPl = HashMap<String, MutableList<QueueTrack>>()
            for (i in 0 until remotePlaylistTracksJson.length()) {
                val obj = remotePlaylistTracksJson.optJSONObject(i) ?: continue
                val pid = obj.optString("playlist_id")
                val track = parseCloudTrack(obj) ?: continue
                if (pid.isNotBlank()) {
                    remoteTracksByPl.getOrPut(pid) { mutableListOf() }.add(track)
                }
            }
            val remotePlaylists = mutableListOf<UserPlaylist>()
            for (i in 0 until remotePlaylistsJson.length()) {
                val obj = remotePlaylistsJson.optJSONObject(i) ?: continue
                val pid = obj.optString("id")
                if (pid.isBlank()) continue
                remotePlaylists.add(
                    UserPlaylist(
                        id = pid,
                        name = obj.optString("name", "Playlist"),
                        createdAtMs = obj.optLong("created_at_ms", System.currentTimeMillis()),
                        updatedAtMs = obj.optLong("updated_at_ms", System.currentTimeMillis()),
                        tracks = remoteTracksByPl[pid].orEmpty()
                    )
                )
            }
            val mergedPlaylists = mergePlaylists(local.playlists, remotePlaylists)

            val remoteHistory = mutableListOf<HistoryEntry>()
            for (i in 0 until remoteHistoryJson.length()) {
                val obj = remoteHistoryJson.optJSONObject(i) ?: continue
                val track = parseCloudTrack(obj) ?: continue
                remoteHistory.add(
                    HistoryEntry(
                        track = track,
                        playedAtMs = obj.optLong("played_at_ms", System.currentTimeMillis()),
                        playCount = obj.optInt("play_count", 1).coerceAtLeast(1)
                    )
                )
            }
            val mergedHistory = mergeHistory(local.history, remoteHistory)

            val now = System.currentTimeMillis()
            val summary = "Synced · ${mergedLiked.size} likes, ${mergedPlaylists.size} playlists"
            val updated = _state.updateAndGet { cur ->
                cur.copy(
                    likedTracks = mergedLiked,
                    likedIds = mergedLiked.mapTo(HashSet()) { it.videoId },
                    dislikedTracks = mergedDisliked,
                    dislikedIds = mergedDisliked.mapTo(HashSet()) { it.videoId },
                    playlists = mergedPlaylists,
                    history = mergedHistory,
                    isSyncing = false,
                    lastSyncedAtMs = now,
                    syncStatusText = summary,
                    syncError = null
                )
            }
            persistToDisk(updated)
            Result.success(summary)
        } catch (e: Exception) {
            val msg = e.message?.take(120) ?: "Cloud sync unavailable (run Supabase SQL tables first)"
            _state.update {
                it.copy(
                    isSyncing = false,
                    syncStatusText = "Saved locally · Cloud sync pending",
                    syncError = msg
                )
            }
            Result.failure(e)
        }
    }

    private fun mergeTracks(local: List<QueueTrack>, remote: List<QueueTrack>): List<QueueTrack> {
        val seen = LinkedHashMap<String, QueueTrack>()
        local.forEach { seen[it.videoId] = it }
        remote.forEach { seen.putIfAbsent(it.videoId, it) }
        return seen.values.toList()
    }

    private fun mergePlaylists(local: List<UserPlaylist>, remote: List<UserPlaylist>): List<UserPlaylist> {
        val map = LinkedHashMap<String, UserPlaylist>()
        local.forEach { map[it.id] = it }
        remote.forEach { r ->
            val existing = map[r.id]
            if (existing == null) {
                map[r.id] = r
            } else {
                val mergedTracks = mergeTracks(existing.tracks, r.tracks)
                map[r.id] = if (r.updatedAtMs > existing.updatedAtMs) {
                    r.copy(tracks = mergedTracks)
                } else {
                    existing.copy(tracks = mergedTracks)
                }
            }
        }
        return map.values.sortedByDescending { it.updatedAtMs }
    }

    private fun mergeHistory(local: List<HistoryEntry>, remote: List<HistoryEntry>): List<HistoryEntry> {
        val map = LinkedHashMap<String, HistoryEntry>()
        (local + remote).forEach { entry ->
            val existing = map[entry.track.videoId]
            if (existing == null || entry.playedAtMs > existing.playedAtMs) {
                map[entry.track.videoId] = entry.copy(
                    playCount = maxOf(entry.playCount, existing?.playCount ?: 1)
                )
            }
        }
        return map.values.sortedByDescending { it.playedAtMs }.take(120)
    }

    private fun trackRowJson(userId: String, track: QueueTrack): JSONObject = JSONObject().apply {
        put("user_id", userId)
        put("video_id", track.videoId)
        put("title", track.title)
        put("artist", track.artist)
        put("thumbnail", track.thumbnail)
        put("duration", track.duration ?: "")
        put("duration_seconds", track.durationSeconds ?: 0)
        put("album_name", track.album?.name ?: "")
        put("album_browse_id", track.album?.browseId ?: "")
        put("artist_browse_id", track.artists.firstOrNull()?.browseId ?: "")
    }

    private fun playlistTrackRowJson(userId: String, playlistId: String, track: QueueTrack, position: Int): JSONObject =
        trackRowJson(userId, track)
            .put("playlist_id", playlistId)
            .put("position", position)

    private fun upsertRow(session: AuthSession, table: String, row: JSONObject) {
        val conflict = when (table) {
            "sd_playlists" -> "id"
            "sd_playlist_tracks" -> "playlist_id,video_id"
            else -> "user_id,video_id"
        }
        executeRest(
            session = session,
            path = "/rest/v1/$table?on_conflict=$conflict",
            method = "POST",
            body = row.toString(),
            prefer = "resolution=merge-duplicates,return=minimal"
        )
    }

    private fun upsertBatch(session: AuthSession, table: String, rows: JSONArray) {
        val conflict = when (table) {
            "sd_playlists" -> "id"
            "sd_playlist_tracks" -> "playlist_id,video_id"
            else -> "user_id,video_id"
        }
        executeRest(
            session = session,
            path = "/rest/v1/$table?on_conflict=$conflict",
            method = "POST",
            body = rows.toString(),
            prefer = "resolution=merge-duplicates,return=minimal"
        )
    }

    private fun deleteByVideoId(session: AuthSession, table: String, videoId: String) {
        executeRest(
            session = session,
            path = "/rest/v1/$table?user_id=eq.${encode(session.user.id)}&video_id=eq.${encode(videoId)}",
            method = "DELETE"
        )
    }

    private fun fetchJsonArray(session: AuthSession, path: String): JSONArray {
        val raw = executeRest(session = session, path = path, method = "GET")
        return if (raw.trim().startsWith("[")) JSONArray(raw) else JSONArray()
    }

    private fun executeRest(
        session: AuthSession,
        path: String,
        method: String,
        body: String? = null,
        prefer: String? = null
    ): String {
        val builder = Request.Builder()
            .url("$supabaseUrl$path")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Accept", "application/json")
        if (!prefer.isNullOrBlank()) {
            builder.header("Prefer", prefer)
        }
        when (method.uppercase()) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            else -> builder.method(method.uppercase(), (body ?: "{}").toRequestBody(jsonMediaType))
        }
        httpClient.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Supabase HTTP ${resp.code}: ${text.take(140)}")
            }
            return text
        }
    }

    private fun parseCloudTracks(arr: JSONArray): List<QueueTrack> {
        val out = mutableListOf<QueueTrack>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            parseCloudTrack(obj)?.let(out::add)
        }
        return out
    }

    private fun parseCloudTrack(obj: JSONObject): QueueTrack? {
        val vid = obj.optString("video_id").trim()
        if (vid.isEmpty()) return null
        val artistName = obj.optString("artist", "Unknown Artist").ifBlank { "Unknown Artist" }
        val artistId = obj.optString("artist_browse_id").trim().ifBlank { null }
        val albumName = obj.optString("album_name").trim()
        val albumId = obj.optString("album_browse_id").trim().ifBlank { null }
        return QueueTrack(
            videoId = vid,
            title = obj.optString("title", "Untitled").ifBlank { "Untitled" },
            artist = artistName,
            artists = listOf(MusicArtistRef(name = artistName, browseId = artistId)),
            album = if (albumName.isNotEmpty()) MusicAlbumRef(name = albumName, browseId = albumId) else null,
            thumbnail = obj.optString("thumbnail", ""),
            duration = obj.optString("duration").trim().ifBlank { null },
            durationSeconds = obj.optInt("duration_seconds", 0).takeIf { it > 0 }
        )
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
                        playCount = obj.optInt("playCount", 1).coerceAtLeast(1)
                    )
                )
            }
        }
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

    private fun encode(raw: String): String = URLEncoder.encode(raw, "UTF-8")
}
