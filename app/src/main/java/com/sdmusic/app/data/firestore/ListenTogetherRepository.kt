package com.sdmusic.app.data.firestore

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import com.sdmusic.app.R
import com.sdmusic.app.data.model.QueueTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ListenTogetherRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun roomsCollection() = db.collection("listen_together_rooms")

    private fun requireUid(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to use Listen Together.")

    fun observeRoom(roomCode: String): Flow<ListenTogetherRoomDoc?> = flow {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        require(ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) {
            "Room code must be 8 characters."
        }
        val uid = requireUid()
        val docRef = roomsCollection().document(cleanCode)
        val path = docRef.path
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        null
                    } else {
                        snapshot.toObject(
                            ListenTogetherRoomDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createRoom(
        displayName: String,
        initialTrack: QueueTrack?,
        playing: Boolean,
        positionMs: Long,
        playbackSpeed: Float
    ): Result<ListenTogetherRoomDoc> {
        var docPath = "listen_together_rooms"
        return try {
            val uid = requireUid()
            val cleanName = ListenTogetherRoomDoc.normalizeDisplayName(displayName)
            require(cleanName.isNotBlank()) { "Please enter your display name." }

            var createdCode: String? = null
            var createdPayload: Map<String, Any>? = null
            repeat(4) {
                val candidateCode = ListenTogetherRoomDoc.generateRoomCode()
                val docRef = roomsCollection().document(candidateCode)
                docPath = docRef.path
                val payload = ListenTogetherRoomDoc.toCreateMap(
                    roomCode = candidateCode,
                    hostUid = uid,
                    hostName = cleanName,
                    initialTrack = initialTrack,
                    playing = playing,
                    positionMs = positionMs,
                    playbackSpeed = playbackSpeed
                )
                val inserted = db.runTransaction { tx ->
                    val existing = tx.get(docRef)
                    if (existing.exists()) {
                        false
                    } else {
                        tx.set(docRef, payload)
                        true
                    }
                }.await()
                if (inserted) {
                    createdCode = candidateCode
                    createdPayload = payload
                    return@repeat
                }
            }
            val finalCode = createdCode
                ?: throw IllegalStateException("Could not allocate a unique room code. Please try again.")
            val snapshot = roomsCollection().document(finalCode).get().await()
            val room = snapshot.toObject(
                ListenTogetherRoomDoc::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: ListenTogetherRoomDoc(
                id = finalCode,
                roomCode = finalCode,
                hostUid = uid,
                hostName = cleanName,
                status = "active",
                playing = playing && initialTrack != null,
                positionMs = positionMs.coerceAtLeast(0L),
                syncEpochMs = (createdPayload?.get("syncEpochMs") as? Number)?.toLong() ?: System.currentTimeMillis(),
                playbackSpeed = playbackSpeed.toDouble(),
                syncSeq = 1L,
                lastAction = "create",
                trackVideoId = initialTrack?.videoId,
                trackTitle = initialTrack?.title,
                trackArtist = initialTrack?.artist,
                trackThumbnail = initialTrack?.thumbnail,
                trackDuration = initialTrack?.duration,
                trackDurationSeconds = initialTrack?.durationSeconds?.toLong(),
                participantUids = listOf(uid),
                participants = listOf(
                    ListenTogetherParticipant(
                        uid = uid,
                        displayName = cleanName,
                        role = "admin",
                        joinedAtMs = System.currentTimeMillis()
                    ).toFirestoreMap()
                )
            )
            Result.success(room)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinRoom(
        roomCode: String,
        displayName: String
    ): Result<ListenTogetherRoomDoc> {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        var docPath = "listen_together_rooms/$cleanCode"
        return try {
            val uid = requireUid()
            require(ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) {
                "Enter a valid 8-character room code."
            }
            val cleanName = ListenTogetherRoomDoc.normalizeDisplayName(displayName)
            require(cleanName.isNotBlank()) { "Please enter your display name." }

            val docRef = roomsCollection().document(cleanCode)
            docPath = docRef.path

            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (!snap.exists()) {
                    throw IllegalStateException("Room $cleanCode was not found.")
                }
                val room = snap.toObject(
                    ListenTogetherRoomDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: throw IllegalStateException("Unable to read room $cleanCode.")

                if (room.status != "active") {
                    throw IllegalStateException("This room has already ended.")
                }

                val currentMembers = room.parsedParticipants()
                    .distinctBy { it.uid }
                    .toMutableList()
                val isHost = room.hostUid == uid
                val existingIndex = currentMembers.indexOfFirst { it.uid == uid }
                if (existingIndex >= 0) {
                    val prev = currentMembers[existingIndex]
                    currentMembers[existingIndex] = prev.copy(
                        displayName = cleanName,
                        role = if (isHost) "admin" else "guest",
                        syncPaused = false
                    )
                } else {
                    val distinctUids = (currentMembers.map { it.uid } + room.participantUids).distinct()
                    if (currentMembers.size >= ListenTogetherRoomDoc.MAX_PARTICIPANTS ||
                        distinctUids.size >= ListenTogetherRoomDoc.MAX_PARTICIPANTS
                    ) {
                        throw IllegalStateException("Room is full (max ${ListenTogetherRoomDoc.MAX_PARTICIPANTS} listeners).")
                    }
                    currentMembers.add(
                        ListenTogetherParticipant(
                            uid = uid,
                            displayName = cleanName,
                            role = if (isHost) "admin" else "guest",
                            joinedAtMs = System.currentTimeMillis(),
                            syncPaused = false
                        )
                    )
                }

                val newUids = currentMembers.map { it.uid }
                val updateMap = mutableMapOf<String, Any>(
                    "participantUids" to newUids,
                    "participants" to currentMembers.map { it.toFirestoreMap() },
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (isHost) {
                    updateMap["hostName"] = cleanName
                }
                tx.update(docRef, updateMap)
            }.await()

            val updatedSnap = docRef.get().await()
            val room = updatedSnap.toObject(
                ListenTogetherRoomDoc::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: throw IllegalStateException("Joined room, but state unavailable.")
            Result.success(room)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncHostPlayback(
        roomCode: String,
        track: QueueTrack?,
        playing: Boolean,
        positionMs: Long,
        playbackSpeed: Float,
        syncSeq: Long,
        action: String
    ): Result<Unit> {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        val docPath = "listen_together_rooms/$cleanCode"
        return try {
            val uid = requireUid()
            require(ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) { "Invalid room code." }
            val docRef = roomsCollection().document(cleanCode)
            val payload = ListenTogetherRoomDoc.toHostSyncMap(
                track = track,
                playing = playing,
                positionMs = positionMs,
                playbackSpeed = playbackSpeed,
                syncSeq = syncSeq,
                action = action
            )
            // Verify signed-in uid still matches before updating
            if (auth.currentUser?.uid == uid) {
                docRef.update(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun leaveRoom(roomCode: String): Result<Unit> {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        val docPath = "listen_together_rooms/$cleanCode"
        return try {
            val uid = requireUid()
            if (!ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) return Result.success(Unit)
            val docRef = roomsCollection().document(cleanCode)
            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (!snap.exists()) return@runTransaction
                val room = snap.toObject(
                    ListenTogetherRoomDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: return@runTransaction
                if (room.status != "active") return@runTransaction
                if (room.hostUid == uid) {
                    tx.update(docRef, ListenTogetherRoomDoc.toCloseRoomMap())
                } else {
                    val remaining = room.parsedParticipants().filterNot { it.uid == uid }
                    val ensured = if (remaining.any { it.uid == room.hostUid }) {
                        remaining
                    } else {
                        listOf(
                            ListenTogetherParticipant(
                                uid = room.hostUid,
                                displayName = room.hostName.ifBlank { "Host" },
                                role = "admin",
                                joinedAtMs = room.syncEpochMs
                            )
                        ) + remaining
                    }
                    tx.update(
                        docRef,
                        mapOf(
                            "participantUids" to ensured.map { it.uid }.distinct(),
                            "participants" to ensured.map { it.toFirestoreMap() },
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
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

    suspend fun closeRoom(roomCode: String): Result<Unit> {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        val docPath = "listen_together_rooms/$cleanCode"
        return try {
            requireUid()
            if (!ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) return Result.success(Unit)
            roomsCollection().document(cleanCode)
                .update(ListenTogetherRoomDoc.toCloseRoomMap())
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeParticipant(roomCode: String, targetUid: String): Result<Unit> {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        val cleanTargetUid = targetUid.trim()
        val docPath = "listen_together_rooms/$cleanCode"
        return try {
            val uid = requireUid()
            if (!ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) {
                return Result.failure(IllegalArgumentException("Invalid room code."))
            }
            if (cleanTargetUid.isBlank()) {
                return Result.failure(IllegalArgumentException("Invalid listener."))
            }
            val docRef = roomsCollection().document(cleanCode)
            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (!snap.exists()) return@runTransaction
                val room = snap.toObject(
                    ListenTogetherRoomDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: return@runTransaction
                if (room.status != "active") return@runTransaction
                if (room.hostUid != uid) {
                    throw IllegalStateException("Only the host can remove listeners.")
                }
                if (cleanTargetUid == room.hostUid) {
                    throw IllegalStateException("The host cannot be removed.")
                }
                val remaining = room.parsedParticipants().filterNot { it.uid == cleanTargetUid }
                val ensured = if (remaining.any { it.uid == room.hostUid }) {
                    remaining
                } else {
                    listOf(
                        ListenTogetherParticipant(
                            uid = room.hostUid,
                            displayName = room.hostName.ifBlank { "Host" },
                            role = "admin",
                            joinedAtMs = room.syncEpochMs
                        )
                    ) + remaining
                }
                tx.update(
                    docRef,
                    mapOf(
                        "participantUids" to ensured.map { it.uid }.distinct(),
                        "participants" to ensured.map { it.toFirestoreMap() },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun transferHost(roomCode: String, newHostUid: String): Result<Unit> {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        val cleanTargetUid = newHostUid.trim()
        val docPath = "listen_together_rooms/$cleanCode"
        return try {
            val uid = requireUid()
            if (!ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) {
                return Result.failure(IllegalArgumentException("Invalid room code."))
            }
            if (cleanTargetUid.isBlank()) {
                return Result.failure(IllegalArgumentException("Invalid listener."))
            }
            val docRef = roomsCollection().document(cleanCode)
            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (!snap.exists()) {
                    throw IllegalStateException("This room no longer exists.")
                }
                val room = snap.toObject(
                    ListenTogetherRoomDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: throw IllegalStateException("Could not read room details.")
                if (room.status != "active") {
                    throw IllegalStateException("This room is closed.")
                }
                if (room.hostUid != uid) {
                    throw IllegalStateException("Only the host can transfer host privileges.")
                }
                if (cleanTargetUid == room.hostUid) {
                    return@runTransaction
                }
                val currentMembers = room.parsedParticipants()
                val target = currentMembers.firstOrNull { it.uid == cleanTargetUid }
                    ?: throw IllegalStateException("That listener is no longer in the room.")
                val promoted = target.copy(role = "admin", syncPaused = false)
                val others = currentMembers
                    .filterNot { it.uid == cleanTargetUid }
                    .map { member ->
                        member.copy(
                            role = "guest",
                            syncPaused = if (member.uid == room.hostUid) false else member.syncPaused
                        )
                    }
                val reordered = listOf(promoted) + others
                tx.update(
                    docRef,
                    mapOf(
                        "hostUid" to promoted.uid,
                        "hostName" to promoted.displayName.trim().ifBlank { "Host" }.take(40),
                        "participantUids" to reordered.map { it.uid }.distinct(),
                        "participants" to reordered.map { it.toFirestoreMap() },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateParticipantSyncPaused(
        roomCode: String,
        syncPaused: Boolean
    ): Result<Unit> {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        val docPath = "listen_together_rooms/$cleanCode"
        return try {
            val uid = requireUid()
            if (!ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) {
                return Result.failure(IllegalArgumentException("Invalid room code."))
            }
            val docRef = roomsCollection().document(cleanCode)
            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (!snap.exists()) return@runTransaction
                val room = snap.toObject(
                    ListenTogetherRoomDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: return@runTransaction
                if (room.status != "active" || room.hostUid == uid) return@runTransaction
                val currentMembers = room.parsedParticipants().toMutableList()
                val idx = currentMembers.indexOfFirst { it.uid == uid }
                if (idx < 0) return@runTransaction
                val prev = currentMembers[idx]
                if (prev.syncPaused == syncPaused) return@runTransaction
                currentMembers[idx] = prev.copy(syncPaused = syncPaused)
                val ensured = if (currentMembers.any { it.uid == room.hostUid }) {
                    currentMembers
                } else {
                    listOf(
                        ListenTogetherParticipant(
                            uid = room.hostUid,
                            displayName = room.hostName.ifBlank { "Host" },
                            role = "admin",
                            joinedAtMs = room.syncEpochMs,
                            syncPaused = false
                        )
                    ) + currentMembers
                }
                tx.update(
                    docRef,
                    mapOf(
                        "participantUids" to ensured.map { it.uid }.distinct(),
                        "participants" to ensured.map { it.toFirestoreMap() },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }
}
