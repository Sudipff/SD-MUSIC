package com.sdmusic.app.data.firestore

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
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

class FirestoreLikedTracksRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun likedCollection(userId: String) =
        db.collection("users").document(userId).collection("liked_tracks")

    fun observeLikedTracks(userId: String): Flow<List<QueueTrack>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val path = "users/$uid/liked_tracks"
        emitAll(
            likedCollection(uid)
                .snapshots()
                .map { querySnapshot ->
                    querySnapshot
                        .toObjects(LikedTrackDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareByDescending<LikedTrackDoc> { it.likedAtMs }
                                .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                        )
                        .mapNotNull { it.toQueueTrack() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveLikedTrack(
        userId: String,
        track: QueueTrack,
        likedAtMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        var docPath = "users/$userId/liked_tracks/${track.videoId}"
        var opType = OperationType.WRITE
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(LikedTrackDoc.isValidDocId(track.videoId)) {
                "Track videoId is invalid for Firestore document ID."
            }
            val docRef = likedCollection(uid).document(track.videoId)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                opType = OperationType.UPDATE
                try {
                    docRef.update(LikedTrackDoc.toUpdateMap(track, likedAtMs)).await()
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
                        docRef.set(LikedTrackDoc.toCreateMap(uid, track, likedAtMs)).await()
                    } else {
                        throw e
                    }
                }
            } else {
                opType = OperationType.CREATE
                docRef.set(LikedTrackDoc.toCreateMap(uid, track, likedAtMs)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, opType, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeLikedTrack(userId: String, videoId: String): Result<Unit> {
        var docPath = "users/$userId/liked_tracks/$videoId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
            require(LikedTrackDoc.isValidDocId(videoId)) {
                "Track videoId is invalid for Firestore document ID."
            }
            val docRef = likedCollection(uid).document(videoId)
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

    suspend fun fetchLikedTracksOnce(userId: String): Result<List<QueueTrack>> {
        val path = "users/$userId/liked_tracks"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
            val snapshot = likedCollection(uid).get().await()
            val docs = snapshot
                .toObjects(LikedTrackDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedWith(
                    compareByDescending<LikedTrackDoc> { it.likedAtMs }
                        .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                )
            Result.success(docs.mapNotNull { it.toQueueTrack() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }
}
