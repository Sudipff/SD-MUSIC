package com.sdmusic.app.data.firestore

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.snapshots
import com.sdmusic.app.R
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.data.prefs.MusicUserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

class FirestoreUserDataRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user operation." }
        return uid
    }

    private fun userRoot(uid: String) = db.collection("users").document(uid)
    private fun likedCollection(uid: String) = userRoot(uid).collection("liked_tracks")
    private fun dislikedCollection(uid: String) = userRoot(uid).collection("disliked_tracks")
    private fun playlistsCollection(uid: String) = userRoot(uid).collection("playlists")
    private fun playlistTracksCollection(uid: String, playlistId: String) =
        playlistsCollection(uid).document(playlistId).collection("tracks")
    private fun historyCollection(uid: String) = userRoot(uid).collection("listening_history")
    private fun deletedLyricsCollection(uid: String) = userRoot(uid).collection("deleted_lyrics")
    private fun preferencesDocRef(uid: String) = userRoot(uid).collection("settings").document("preferences")
    private fun trackAudioStatusCollection(uid: String) = userRoot(uid).collection("track_audio_status")
    private fun globalTrackHealthCollection() = db.collection(GlobalTrackHealthDoc.COLLECTION)
    private fun globalTrackVoteDoc(videoId: String, uid: String) =
        globalTrackHealthCollection()
            .document(videoId)
            .collection(GlobalTrackHealthDoc.VOTES_SUBCOLLECTION)
            .document(uid)

    // -------------------------------------------------------------------------
    // Disliked Tracks
    // -------------------------------------------------------------------------
    fun observeDislikedTracks(userId: String): Flow<List<QueueTrack>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/disliked_tracks"
        emitAll(
            dislikedCollection(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot
                        .toObjects(DislikedTrackDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareByDescending<DislikedTrackDoc> { it.dislikedAtMs }
                                .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                        )
                        .mapNotNull { it.toQueueTrack() }
                }
                .catch { error -> handleStreamError(error, OperationType.LIST, path, uid) }
        )
    }

    suspend fun saveDislikedTrack(
        userId: String,
        track: QueueTrack,
        dislikedAtMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        var docPath = "users/$userId/disliked_tracks/${track.videoId}"
        var opType = OperationType.WRITE
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(track.videoId)) {
                "Track videoId is invalid for Firestore document ID."
            }
            val docRef = dislikedCollection(uid).document(track.videoId)
            docPath = docRef.path
            opType = OperationType.UPDATE
            try {
                docRef.update(DislikedTrackDoc.toUpdateMap(track, dislikedAtMs)).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                    opType = OperationType.CREATE
                    docRef.set(DislikedTrackDoc.toCreateMap(uid, track, dislikedAtMs)).await()
                } else {
                    throw e
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, opType, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeDislikedTrack(userId: String, videoId: String): Result<Unit> {
        var docPath = "users/$userId/disliked_tracks/$videoId"
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(videoId)) {
                "Track videoId is invalid for Firestore document ID."
            }
            val docRef = dislikedCollection(uid).document(videoId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Playlists & Playlist Tracks
    // -------------------------------------------------------------------------
    fun observePlaylists(userId: String): Flow<List<UserPlaylist>> = callbackFlow {
        val uid = requireUserId(userId)
        val path = "users/$uid/playlists"
        val playlistDocs = ConcurrentHashMap<String, UserPlaylistDoc>()
        val tracksByPlaylist = ConcurrentHashMap<String, List<QueueTrack>>()
        val loadedTrackPlaylists = ConcurrentHashMap.newKeySet<String>()
        val trackRegistrations = ConcurrentHashMap<String, ListenerRegistration>()

        var emitDebounceJob: Job? = null
        var forceEmitJob: Job? = null
        fun emitAssembledNow() {
            val assembled = playlistDocs.entries
                .mapNotNull { (plId, doc) ->
                    doc.toUserPlaylist(tracksByPlaylist[plId].orEmpty())
                }
                .sortedByDescending { it.updatedAtMs }
            trySend(assembled)
        }
        fun scheduleEmitAssembled() {
            emitDebounceJob?.cancel()
            val allTracksLoaded = playlistDocs.keys.all { it in loadedTrackPlaylists }
            if (allTracksLoaded) {
                forceEmitJob?.cancel()
                forceEmitJob = null
                emitDebounceJob = launch {
                    delay(100L)
                    emitAssembledNow()
                }
            } else if (forceEmitJob == null || forceEmitJob?.isActive != true) {
                forceEmitJob = launch {
                    delay(1500L)
                    emitAssembledNow()
                }
            }
        }

        val playlistsReg = playlistsCollection(uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                if (auth.currentUser?.uid == uid) {
                    handleFirestoreError(error, OperationType.LIST, path)
                }
                close(error)
                return@addSnapshotListener
            }
            if (snapshot == null) return@addSnapshotListener

            val docs = snapshot.toObjects(
                UserPlaylistDoc::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val currentIds = HashSet<String>(docs.size)
            docs.forEach { doc ->
                val pid = doc.playlistId.ifBlank { doc.id }.trim()
                if (FirestoreTrackMapHelper.isValidDocId(pid)) {
                    currentIds.add(pid)
                    playlistDocs[pid] = doc
                }
            }

            // Detach listeners for deleted playlists
            val removedIds = playlistDocs.keys.filter { it !in currentIds }
            removedIds.forEach { oldId ->
                playlistDocs.remove(oldId)
                tracksByPlaylist.remove(oldId)
                loadedTrackPlaylists.remove(oldId)
                trackRegistrations.remove(oldId)?.remove()
            }

            // Attach listeners for newly discovered playlists
            currentIds.forEach { pid ->
                if (!trackRegistrations.containsKey(pid)) {
                    val tracksPath = "$path/$pid/tracks"
                    val reg = playlistTracksCollection(uid, pid).addSnapshotListener { trSnap, trErr ->
                        if (trErr != null) {
                            if (auth.currentUser?.uid == uid) {
                                handleFirestoreError(trErr, OperationType.LIST, tracksPath)
                            }
                            loadedTrackPlaylists.add(pid)
                            scheduleEmitAssembled()
                            return@addSnapshotListener
                        }
                        if (trSnap != null) {
                            val sortedTracks = trSnap
                                .toObjects(
                                    PlaylistTrackDoc::class.java,
                                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                                )
                                .sortedWith(
                                    compareBy<PlaylistTrackDoc> { it.position }
                                        .thenBy { it.addedAtMs }
                                )
                                .mapNotNull { it.toQueueTrack() }
                            tracksByPlaylist[pid] = sortedTracks
                            loadedTrackPlaylists.add(pid)
                            scheduleEmitAssembled()
                        }
                    }
                    trackRegistrations[pid] = reg
                }
            }

            scheduleEmitAssembled()
        }

        awaitClose {
            emitDebounceJob?.cancel()
            forceEmitJob?.cancel()
            playlistsReg.remove()
            trackRegistrations.values.forEach { it.remove() }
            trackRegistrations.clear()
        }
    }

    suspend fun savePlaylistFull(userId: String, playlist: UserPlaylist): Result<Unit> {
        var docPath = "users/$userId/playlists/${playlist.id}"
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(playlist.id)) {
                "Playlist ID is invalid for Firestore."
            }
            val plRef = playlistsCollection(uid).document(playlist.id)
            docPath = plRef.path
            val (existingPl, existingTracksSnap) = coroutineScope {
                val plDef = async { plRef.get().await() }
                val tracksDef = async { playlistTracksCollection(uid, playlist.id).get().await() }
                plDef.await() to tracksDef.await()
            }
            val writeOps = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()
            if (existingPl.exists()) {
                writeOps.add { batch ->
                    batch.update(
                        plRef,
                        UserPlaylistDoc.toUpdateMap(name = playlist.name, updatedAtMs = playlist.updatedAtMs)
                    )
                }
            } else {
                writeOps.add { batch ->
                    batch.set(
                        plRef,
                        UserPlaylistDoc.toCreateMap(
                            userId = uid,
                            playlistId = playlist.id,
                            name = playlist.name,
                            createdAtMs = playlist.createdAtMs,
                            updatedAtMs = playlist.updatedAtMs
                        )
                    )
                }
            }

            val existingTrackIds = existingTracksSnap.documents.map { it.id }.toSet()

            playlist.tracks.forEachIndexed { idx, track ->
                if (FirestoreTrackMapHelper.isValidDocId(track.videoId)) {
                    val trRef = playlistTracksCollection(uid, playlist.id).document(track.videoId)
                    if (track.videoId in existingTrackIds) {
                        writeOps.add { batch ->
                            batch.update(trRef, PlaylistTrackDoc.toUpdateMap(track, idx, playlist.updatedAtMs))
                        }
                    } else {
                        writeOps.add { batch ->
                            batch.set(
                                trRef,
                                PlaylistTrackDoc.toCreateMap(
                                    userId = uid,
                                    playlistId = playlist.id,
                                    track = track,
                                    position = idx,
                                    addedAtMs = playlist.updatedAtMs
                                )
                            )
                        }
                    }
                }
            }
            writeOps.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { op -> op(batch) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun renamePlaylist(
        userId: String,
        playlistId: String,
        newName: String,
        updatedAtMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val docPath = "users/$userId/playlists/$playlistId"
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(playlistId)) {
                "Playlist ID is invalid."
            }
            val cleanName = newName.trim().take(80)
            require(cleanName.isNotEmpty()) { "Playlist name cannot be empty." }
            playlistsCollection(uid)
                .document(playlistId)
                .update(UserPlaylistDoc.toUpdateMap(name = cleanName, updatedAtMs = updatedAtMs))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePlaylist(userId: String, playlistId: String): Result<Unit> {
        val docPath = "users/$userId/playlists/$playlistId"
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(playlistId)) {
                "Playlist ID is invalid."
            }
            val tracksSnap = playlistTracksCollection(uid, playlistId).get().await()
            val refsToDelete = tracksSnap.documents.map { it.reference } +
                playlistsCollection(uid).document(playlistId)
            refsToDelete.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addTrackToPlaylist(
        userId: String,
        playlist: UserPlaylist,
        track: QueueTrack,
        position: Int,
        updatedAtMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val docPath = "users/$userId/playlists/${playlist.id}/tracks/${track.videoId}"
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(playlist.id)) { "Invalid playlistId" }
            require(FirestoreTrackMapHelper.isValidDocId(track.videoId)) { "Invalid videoId" }

            val plRef = playlistsCollection(uid).document(playlist.id)
            val trRef = playlistTracksCollection(uid, playlist.id).document(track.videoId)
            val (existingPl, existingTr) = coroutineScope {
                val plDef = async { plRef.get().await() }
                val trDef = async { trRef.get().await() }
                plDef.await() to trDef.await()
            }

            val batch = db.batch()
            if (existingPl.exists()) {
                batch.update(plRef, UserPlaylistDoc.toUpdateMap(updatedAtMs = updatedAtMs))
            } else {
                batch.set(
                    plRef,
                    UserPlaylistDoc.toCreateMap(
                        userId = uid,
                        playlistId = playlist.id,
                        name = playlist.name,
                        createdAtMs = playlist.createdAtMs,
                        updatedAtMs = updatedAtMs
                    )
                )
            }
            if (existingTr.exists()) {
                batch.update(trRef, PlaylistTrackDoc.toUpdateMap(track, position, updatedAtMs))
            } else {
                batch.set(
                    trRef,
                    PlaylistTrackDoc.toCreateMap(uid, playlist.id, track, position, updatedAtMs)
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeTrackFromPlaylist(
        userId: String,
        playlistId: String,
        videoId: String,
        updatedAtMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val docPath = "users/$userId/playlists/$playlistId/tracks/$videoId"
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(playlistId)) { "Invalid playlistId" }
            require(FirestoreTrackMapHelper.isValidDocId(videoId)) { "Invalid videoId" }

            val plRef = playlistsCollection(uid).document(playlistId)
            val trRef = playlistTracksCollection(uid, playlistId).document(videoId)
            val existingPl = plRef.get().await()
            if (existingPl.exists()) {
                try {
                    val batch = db.batch()
                    batch.delete(trRef)
                    batch.update(plRef, UserPlaylistDoc.toUpdateMap(updatedAtMs = updatedAtMs))
                    batch.commit().await()
                } catch (e: FirebaseFirestoreException) {
                    val missingOnServer = when (e.code) {
                        FirebaseFirestoreException.Code.NOT_FOUND -> true
                        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                            runCatching { !plRef.get(com.google.firebase.firestore.Source.SERVER).await().exists() }
                                .getOrDefault(false)
                        else -> false
                    }
                    if (missingOnServer) {
                        trRef.delete().await()
                    } else {
                        throw e
                    }
                }
            } else {
                trRef.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Listening History
    // -------------------------------------------------------------------------
    fun observeHistory(userId: String): Flow<List<HistoryEntry>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/listening_history"
        emitAll(
            historyCollection(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot
                        .toObjects(HistoryTrackDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .mapNotNull { it.toHistoryEntry() }
                        .sortedByDescending { it.playedAtMs }
                        .take(UserLibraryRepository.MAX_HISTORY_ENTRIES)
                }
                .catch { error -> handleStreamError(error, OperationType.LIST, path, uid) }
        )
    }

    suspend fun saveHistoryEntry(
        userId: String,
        entry: HistoryEntry
    ): Result<Unit> {
        var docPath = "users/$userId/listening_history/${entry.track.videoId}"
        var opType = OperationType.WRITE
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(entry.track.videoId)) {
                "Invalid track videoId"
            }
            val docRef = historyCollection(uid).document(entry.track.videoId)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                opType = OperationType.UPDATE
                try {
                    docRef.update(
                        HistoryTrackDoc.toUpdateMap(entry.track, entry.playedAtMs, entry.playCount, entry.totalPlayedMs)
                    ).await()
                } catch (e: FirebaseFirestoreException) {
                    val missingOnServer = when (e.code) {
                        FirebaseFirestoreException.Code.NOT_FOUND -> true
                        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                            runCatching { !docRef.get(com.google.firebase.firestore.Source.SERVER).await().exists() }
                                .getOrDefault(false)
                        else -> false
                    }
                    if (missingOnServer) {
                        opType = OperationType.CREATE
                        docRef.set(
                            HistoryTrackDoc.toCreateMap(uid, entry.track, entry.playedAtMs, entry.playCount, entry.totalPlayedMs)
                        ).await()
                    } else {
                        throw e
                    }
                }
            } else {
                opType = OperationType.CREATE
                docRef.set(
                    HistoryTrackDoc.toCreateMap(uid, entry.track, entry.playedAtMs, entry.playCount, entry.totalPlayedMs)
                ).await()
            }
            pruneOverflowHistoryEntries(uid)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, opType, docPath)
            Result.failure(e)
        }
    }

    private suspend fun pruneOverflowHistoryEntries(uid: String) {
        try {
            val snap = historyCollection(uid).get().await()
            if (snap.documents.size <= UserLibraryRepository.MAX_HISTORY_ENTRIES) return
            val overflowDocs = snap.documents
                .sortedByDescending { doc ->
                    (doc.getLong("playedAtMs") ?: 0L).takeIf { it > 0L }
                        ?: (doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L)
                }
                .drop(UserLibraryRepository.MAX_HISTORY_ENTRIES)
            if (overflowDocs.isEmpty()) return
            overflowDocs.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$uid/listening_history")
        }
    }

    suspend fun clearHistory(userId: String): Result<Unit> {
        val path = "users/$userId/listening_history"
        return try {
            val uid = requireUserId(userId)
            val snap = historyCollection(uid).get().await()
            if (snap.documents.isNotEmpty()) {
                snap.documents.chunked(400).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Deleted Lyrics
    // -------------------------------------------------------------------------
    fun observeDeletedLyricsIds(userId: String): Flow<Set<String>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/deleted_lyrics"
        emitAll(
            deletedLyricsCollection(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot
                        .toObjects(DeletedLyricsDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .mapNotNull { doc -> doc.resolvedVideoId().takeIf { it.isNotEmpty() } }
                        .toSet()
                }
                .catch { error -> handleStreamError(error, OperationType.LIST, path, uid) }
        )
    }

    suspend fun markLyricsDeleted(
        userId: String,
        videoId: String,
        deletedAtMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        var docPath = "users/$userId/deleted_lyrics/$videoId"
        var opType = OperationType.WRITE
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(videoId)) { "Invalid videoId" }
            val docRef = deletedLyricsCollection(uid).document(videoId)
            docPath = docRef.path
            opType = OperationType.UPDATE
            try {
                docRef.update(DeletedLyricsDoc.toUpdateMap(deletedAtMs)).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                    opType = OperationType.CREATE
                    docRef.set(DeletedLyricsDoc.toCreateMap(uid, videoId, deletedAtMs)).await()
                } else {
                    throw e
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, opType, docPath)
            Result.failure(e)
        }
    }

    suspend fun unmarkLyricsDeleted(userId: String, videoId: String): Result<Unit> {
        var docPath = "users/$userId/deleted_lyrics/$videoId"
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(videoId)) { "Invalid videoId" }
            val docRef = deletedLyricsCollection(uid).document(videoId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // User Settings & Profile Preferences
    // -------------------------------------------------------------------------
    fun observePreferences(userId: String): Flow<CloudUserSettings?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/settings/preferences"
        emitAll(
            preferencesDocRef(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        null
                    } else {
                        val doc = snapshot.toObject(
                            UserPreferencesDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                        doc?.let {
                            CloudUserSettings(
                                prefs = it.toMusicUserPreferences(),
                                displayName = it.displayName?.trim()?.takeIf { n -> n.isNotBlank() },
                                updatedAtMs = it.preferencesUpdatedAtMs,
                                hasStrictPlaylistMatch = snapshot.contains("strictPlaylistMatch"),
                                hasKeepPlaybackWhenAppClosed = snapshot.contains("keepPlaybackWhenAppClosed"),
                                hasSkipSilenceEnabled = snapshot.contains("skipSilenceEnabled"),
                                presentFields = snapshot.data?.keys?.toSet()
                            )
                        }
                    }
                }
                .catch { error -> handleStreamError(error, OperationType.GET, path, uid) }
        )
    }

    private suspend fun writePreferencesWithLegacyFallback(
        docRef: com.google.firebase.firestore.DocumentReference,
        payload: Map<String, Any>,
        isUpdate: Boolean
    ) {
        val attempts = buildList {
            add(payload)
            if (payload.containsKey("skipSilenceEnabled")) {
                add(payload - "skipSilenceEnabled")
            }
            if (payload.containsKey("strictPlaylistMatch")) {
                add(payload - "strictPlaylistMatch")
                if (payload.containsKey("skipSilenceEnabled")) {
                    add(payload - "skipSilenceEnabled" - "strictPlaylistMatch")
                }
            }
            if (payload.containsKey("keepPlaybackWhenAppClosed")) {
                add(payload - "keepPlaybackWhenAppClosed")
                if (payload.containsKey("skipSilenceEnabled")) {
                    add(payload - "skipSilenceEnabled" - "keepPlaybackWhenAppClosed")
                }
            }
            if (payload.containsKey("strictPlaylistMatch") || payload.containsKey("keepPlaybackWhenAppClosed")) {
                add(payload - "strictPlaylistMatch" - "keepPlaybackWhenAppClosed")
                if (payload.containsKey("skipSilenceEnabled")) {
                    add(payload - "skipSilenceEnabled" - "strictPlaylistMatch" - "keepPlaybackWhenAppClosed")
                }
            }
        }.distinct()

        var lastPermissionError: FirebaseFirestoreException? = null
        for (attempt in attempts) {
            try {
                if (isUpdate) {
                    docRef.update(attempt).await()
                } else {
                    docRef.set(attempt).await()
                }
                return
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    lastPermissionError = e
                    continue
                }
                throw e
            }
        }
        throw lastPermissionError ?: IllegalStateException("Failed to save preferences.")
    }

    suspend fun savePreferences(
        userId: String,
        prefs: MusicUserPreferences,
        displayName: String?,
        updatedAtMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        var docPath = "users/$userId/settings/preferences"
        var opType = OperationType.WRITE
        return try {
            val uid = requireUserId(userId)
            val docRef = preferencesDocRef(uid)
            docPath = docRef.path
            opType = OperationType.UPDATE
            try {
                val updateMap = UserPreferencesDoc.toUpdateMap(prefs, displayName, updatedAtMs)
                writePreferencesWithLegacyFallback(docRef, updateMap, isUpdate = true)
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                    opType = OperationType.CREATE
                    val createMap = UserPreferencesDoc.toCreateMap(uid, prefs, displayName, updatedAtMs)
                    writePreferencesWithLegacyFallback(docRef, createMap, isUpdate = false)
                } else {
                    throw e
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, opType, docPath)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Full One-Shot Fetch for Manual Cloud Sync
    // -------------------------------------------------------------------------
    suspend fun fetchAllAccountDataOnce(userId: String): Result<CloudAccountSnapshot> {
        val rootPath = "users/$userId"
        return try {
            val uid = requireUserId(userId)

            coroutineScope {
                val likedDef = async { likedCollection(uid).get().await() }
                val dislikedDef = async { dislikedCollection(uid).get().await() }
                val playlistsDef = async { playlistsCollection(uid).get().await() }
                val historyDef = async { historyCollection(uid).get().await() }
                val deletedDef = async { deletedLyricsCollection(uid).get().await() }
                val prefsDef = async { preferencesDocRef(uid).get().await() }
                val statusDef = async { trackAudioStatusCollection(uid).get().await() }

                val liked = likedDef.await()
                    .toObjects(LikedTrackDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedWith(
                        compareByDescending<LikedTrackDoc> { it.likedAtMs }
                            .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                    )
                    .mapNotNull { it.toQueueTrack() }

                val disliked = dislikedDef.await()
                    .toObjects(DislikedTrackDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedWith(
                        compareByDescending<DislikedTrackDoc> { it.dislikedAtMs }
                            .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                    )
                    .mapNotNull { it.toQueueTrack() }

                val playlistDocs = playlistsDef.await().toObjects(
                    UserPlaylistDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                val playlists = playlistDocs.mapNotNull { plDoc ->
                    val pid = plDoc.playlistId.ifBlank { plDoc.id }.trim()
                    if (!FirestoreTrackMapHelper.isValidDocId(pid)) return@mapNotNull null
                    async {
                        val tracksSnap = playlistTracksCollection(uid, pid).get().await()
                        val tracks = tracksSnap
                            .toObjects(PlaylistTrackDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedWith(compareBy<PlaylistTrackDoc> { it.position }.thenBy { it.addedAtMs })
                            .mapNotNull { it.toQueueTrack() }
                        plDoc.toUserPlaylist(tracks)
                    }
                }.awaitAll()
                    .filterNotNull()
                    .sortedByDescending { it.updatedAtMs }

                val history = historyDef.await()
                    .toObjects(HistoryTrackDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .mapNotNull { it.toHistoryEntry() }
                    .sortedByDescending { it.playedAtMs }
                    .take(UserLibraryRepository.MAX_HISTORY_ENTRIES)

                val deletedLyrics = deletedDef.await()
                    .toObjects(DeletedLyricsDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .mapNotNull { it.resolvedVideoId().takeIf { id -> id.isNotEmpty() } }
                    .toSet()

                val prefsSnap = prefsDef.await()
                val settings = if (prefsSnap.exists()) {
                    prefsSnap.toObject(
                        UserPreferencesDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )?.let {
                        CloudUserSettings(
                            prefs = it.toMusicUserPreferences(),
                            displayName = it.displayName?.trim()?.takeIf { n -> n.isNotBlank() },
                            updatedAtMs = it.preferencesUpdatedAtMs,
                            hasStrictPlaylistMatch = prefsSnap.contains("strictPlaylistMatch"),
                            hasKeepPlaybackWhenAppClosed = prefsSnap.contains("keepPlaybackWhenAppClosed"),
                            hasSkipSilenceEnabled = prefsSnap.contains("skipSilenceEnabled"),
                            presentFields = prefsSnap.data?.keys?.toSet()
                        )
                    }
                } else {
                    null
                }

                val unplayableIds = statusDef.await()
                    .toObjects(TrackAudioStatusDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .filter { it.normalizedEffectiveStatus() == TrackAudioStatusDoc.STATUS_UNPLAYABLE }
                    .mapNotNull { it.resolvedVideoId().takeIf { id -> id.isNotEmpty() } }
                    .toSet()

                Result.success(
                    CloudAccountSnapshot(
                        likedTracks = liked,
                        dislikedTracks = disliked,
                        playlists = playlists,
                        history = history,
                        deletedLyricsVideoIds = deletedLyrics,
                        settings = settings,
                        unplayableVideoIds = unplayableIds
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, rootPath)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Track Audio URL Status (Unplayable Check & Auto-Update)
    // -------------------------------------------------------------------------
    fun observeTrackAudioStatuses(userId: String): Flow<Map<String, String>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/track_audio_status"
        emitAll(
            trackAudioStatusCollection(uid)
                .snapshots()
                .map { snapshot ->
                    val map = HashMap<String, String>()
                    snapshot
                        .toObjects(TrackAudioStatusDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .forEach { doc ->
                            val vid = doc.resolvedVideoId()
                            if (vid.isNotEmpty()) {
                                map[vid] = doc.normalizedEffectiveStatus()
                            }
                        }
                    map
                }
                .catch { error -> handleStreamError(error, OperationType.LIST, path, uid) }
        )
    }

    suspend fun checkTrackAudioStatus(userId: String, videoId: String): Result<String?> {
        var docPath = "users/$userId/track_audio_status/$videoId"
        return try {
            val uid = requireUserId(userId)
            if (!FirestoreTrackMapHelper.isValidDocId(videoId)) {
                return Result.success(null)
            }
            val docRef = trackAudioStatusCollection(uid).document(videoId)
            docPath = docRef.path
            val snap = docRef.get().await()
            if (!snap.exists()) {
                Result.success(null)
            } else {
                val doc = snap.toObject(
                    TrackAudioStatusDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                Result.success(doc?.normalizedEffectiveStatus())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun markTrackAudioStatus(
        userId: String,
        track: QueueTrack,
        status: String,
        audioUrl: String? = null,
        reason: String? = null,
        errorCode: String? = null,
        checkedAtMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        var docPath = "users/$userId/track_audio_status/${track.videoId}"
        var opType = OperationType.WRITE
        return try {
            val uid = requireUserId(userId)
            require(FirestoreTrackMapHelper.isValidDocId(track.videoId)) {
                "Track videoId is invalid for Firestore document ID."
            }
            val docRef = trackAudioStatusCollection(uid).document(track.videoId)
            docPath = docRef.path
            opType = OperationType.UPDATE
            try {
                docRef.update(
                    TrackAudioStatusDoc.toUpdateMap(
                        status = status,
                        audioUrl = audioUrl,
                        reason = reason,
                        errorCode = errorCode,
                        title = track.title,
                        artist = track.artist,
                        checkedAtMs = checkedAtMs
                    )
                ).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                    opType = OperationType.CREATE
                    docRef.set(
                        TrackAudioStatusDoc.toCreateMap(
                            userId = uid,
                            videoId = track.videoId,
                            status = status,
                            audioUrl = audioUrl,
                            reason = reason,
                            errorCode = errorCode,
                            title = track.title,
                            artist = track.artist,
                            checkedAtMs = checkedAtMs
                        )
                    ).await()
                } else {
                    throw e
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, opType, docPath)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Global Crowdsourced Track Health (Threshold >= 3 Distinct Users)
    // -------------------------------------------------------------------------
    fun observeGlobalBlockedTrackIds(userId: String): Flow<Set<String>> = flow {
        val uid = requireUserId(userId)
        val path = GlobalTrackHealthDoc.COLLECTION
        emitAll(
            globalTrackHealthCollection()
                .whereEqualTo("globallyBlocked", true)
                .snapshots()
                .map { snapshot ->
                    val nowMs = System.currentTimeMillis()
                    snapshot
                        .toObjects(GlobalTrackHealthDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .asSequence()
                        .filter { it.isActivelyBlocked(nowMs) }
                        .mapNotNull { it.resolvedVideoId().takeIf(String::isNotEmpty) }
                        .toSet()
                }
                .catch { error -> handleStreamError(error, OperationType.LIST, path, uid) }
        )
    }

    suspend fun recordGlobalUnplayableVote(
        userId: String,
        videoId: String,
        title: String? = null,
        artist: String? = null,
        errorCode: String,
        reason: String?,
        reportedAtMs: Long = System.currentTimeMillis()
    ): Result<Boolean> {
        val cleanId = videoId.trim()
        var docPath = "${GlobalTrackHealthDoc.COLLECTION}/$cleanId"
        return try {
            val uid = requireUserId(userId)
            val normalizedCode = GlobalTrackHealthDoc.normalizeErrorCode(errorCode)
                ?: return Result.success(false)
            if (!FirestoreTrackMapHelper.isValidDocId(cleanId)) {
                return Result.success(false)
            }
            val safeReason = reason?.trim()?.takeIf { it.isNotBlank() }?.take(300)
                ?: "All audio sources failed."
            val summaryRef = globalTrackHealthCollection().document(cleanId)
            val voteRef = globalTrackVoteDoc(cleanId, uid)
            docPath = summaryRef.path

            val becameBlocked = db.runTransaction { tx ->
                val snap = tx.get(summaryRef)
                val existingVote = tx.get(voteRef)
                if (!snap.exists()) {
                    tx.set(
                        summaryRef,
                        GlobalTrackHealthDoc.toCreateMap(
                            reporterUid = uid,
                            videoId = cleanId,
                            title = title,
                            artist = artist,
                            errorCode = normalizedCode,
                            reason = safeReason
                        )
                    )
                    if (!existingVote.exists()) {
                        tx.set(
                            voteRef,
                            GlobalTrackHealthVoteDoc.toCreateMap(
                                userId = uid,
                                videoId = cleanId,
                                errorCode = normalizedCode,
                                reason = safeReason,
                                votedAtMs = reportedAtMs
                            )
                        )
                    }
                    false
                } else {
                    val doc = snap.toObject(
                        GlobalTrackHealthDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    val existingUids = doc?.reporterUids?.distinct().orEmpty()
                    if (uid in existingUids || existingUids.size >= GlobalTrackHealthDoc.MAX_REPORTER_UIDS) {
                        doc?.globallyBlocked == true
                    } else {
                        val nextUids = existingUids + uid
                        val willBlock = nextUids.size >= GlobalTrackHealthDoc.BLOCK_THRESHOLD
                        val existingBlockedAt = doc?.blockedAtMs ?: 0L
                        val nextBlockedAt = when {
                            willBlock && existingBlockedAt > 0L -> existingBlockedAt
                            willBlock -> reportedAtMs.coerceAtLeast(1L)
                            else -> existingBlockedAt
                        }
                        tx.update(
                            summaryRef,
                            GlobalTrackHealthDoc.toUpdateMap(
                                reporterUids = nextUids,
                                blockedAtMs = nextBlockedAt,
                                title = title,
                                artist = artist,
                                errorCode = normalizedCode,
                                reason = safeReason
                            )
                        )
                        if (!existingVote.exists()) {
                            tx.set(
                                voteRef,
                                GlobalTrackHealthVoteDoc.toCreateMap(
                                    userId = uid,
                                    videoId = cleanId,
                                    errorCode = normalizedCode,
                                    reason = safeReason,
                                    votedAtMs = reportedAtMs
                                )
                            )
                        }
                        willBlock
                    }
                }
            }.await()
            Result.success(becameBlocked)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun retractOwnGlobalUnplayableVote(
        userId: String,
        videoId: String
    ): Result<Unit> {
        val cleanId = videoId.trim()
        var docPath = "${GlobalTrackHealthDoc.COLLECTION}/$cleanId"
        return try {
            val uid = requireUserId(userId)
            if (!FirestoreTrackMapHelper.isValidDocId(cleanId)) {
                return Result.success(Unit)
            }
            val summaryRef = globalTrackHealthCollection().document(cleanId)
            val voteRef = globalTrackVoteDoc(cleanId, uid)
            docPath = summaryRef.path

            db.runTransaction { tx ->
                val snap = tx.get(summaryRef)
                val existingVote = tx.get(voteRef)
                if (snap.exists()) {
                    val doc = snap.toObject(
                        GlobalTrackHealthDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    val existingUids = doc?.reporterUids?.distinct().orEmpty()
                    if (uid in existingUids) {
                        val remaining = existingUids.filterNot { it == uid }
                        tx.update(
                            summaryRef,
                            GlobalTrackHealthDoc.toRetractUpdateMap(
                                remainingUids = remaining,
                                existingBlockedAtMs = doc?.blockedAtMs ?: 0L
                            )
                        )
                    }
                }
                if (existingVote.exists()) {
                    tx.delete(voteRef)
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    private fun handleStreamError(
        error: Throwable,
        operationType: OperationType,
        path: String,
        uid: String
    ): Nothing {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }
}
