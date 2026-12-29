package com.sdmusic.app.data.firestore

import android.content.Context
import androidx.annotation.Keep
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.Source
import com.sdmusic.app.R
import com.sdmusic.app.data.personalization.AnonymizedTasteVector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class CollaborativeProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val topArtists: List<String> = emptyList(),
    val topLanguages: List<String> = emptyList(),
    val topStyles: List<String> = emptyList(),
    val topVideoIds: List<String> = emptyList(),
    val likedVideoIds: List<String> = emptyList(),
    val updatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toVector(): AnonymizedTasteVector? {
        val resolvedUid = userId.ifBlank { id }.trim()
        if (resolvedUid.isEmpty()) return null
        return AnonymizedTasteVector(
            userId = resolvedUid,
            topArtists = topArtists.filter { it.isNotBlank() }.take(12),
            topLanguages = topLanguages.filter { it.isNotBlank() }.take(6),
            topStyles = topStyles.filter { it.isNotBlank() }.take(6),
            topVideoIds = topVideoIds.filter { it.isNotBlank() }.take(25),
            likedVideoIds = likedVideoIds.filter { it.isNotBlank() }.take(25),
            updatedAtMs = updatedAtMs
        )
    }

    companion object {
        const val COLLECTION = "collaborative_profiles"

        fun toCreateMap(vector: AnonymizedTasteVector): Map<String, Any> = mapOf(
            "userId" to vector.userId,
            "topArtists" to vector.topArtists.take(12),
            "topLanguages" to vector.topLanguages.take(6),
            "topStyles" to vector.topStyles.take(6),
            "topVideoIds" to vector.topVideoIds.take(25),
            "likedVideoIds" to vector.likedVideoIds.take(25),
            "updatedAtMs" to vector.updatedAtMs.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun toUpdateMap(vector: AnonymizedTasteVector): Map<String, Any> = mapOf(
            "topArtists" to vector.topArtists.take(12),
            "topLanguages" to vector.topLanguages.take(6),
            "topStyles" to vector.topStyles.take(6),
            "topVideoIds" to vector.topVideoIds.take(25),
            "likedVideoIds" to vector.likedVideoIds.take(25),
            "updatedAtMs" to vector.updatedAtMs.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

/**
 * Publishes and reads zero-PII collaborative filtering taste vectors in Firestore.
 * Gracefully returns empty results when signed out or offline.
 */
class CollaborativeTasteRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun collection() = db.collection(CollaborativeProfileDoc.COLLECTION)

    private fun requireUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing collaborative profiles.")
        check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user collaborative write." }
        return uid
    }

    suspend fun publishOwnProfile(vector: AnonymizedTasteVector): Result<Unit> {
        val docPath = "${CollaborativeProfileDoc.COLLECTION}/${vector.userId}"
        var opType = OperationType.WRITE
        return try {
            val uid = requireUserId(vector.userId)
            if (!FirestoreTrackMapHelper.isValidDocId(uid)) {
                return Result.success(Unit)
            }
            val safeVector = vector.copy(userId = uid)
            val docRef = collection().document(uid)
            val existing = docRef.get().await()
            if (existing.exists()) {
                opType = OperationType.UPDATE
                try {
                    docRef.update(CollaborativeProfileDoc.toUpdateMap(safeVector)).await()
                } catch (e: FirebaseFirestoreException) {
                    val missingOnServer = when (e.code) {
                        FirebaseFirestoreException.Code.NOT_FOUND -> true
                        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                            runCatching { !docRef.get(Source.SERVER).await().exists() }.getOrDefault(false)
                        else -> false
                    }
                    if (missingOnServer) {
                        opType = OperationType.CREATE
                        docRef.set(CollaborativeProfileDoc.toCreateMap(safeVector)).await()
                    } else {
                        throw e
                    }
                }
            } else {
                opType = OperationType.CREATE
                docRef.set(CollaborativeProfileDoc.toCreateMap(safeVector)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, opType, docPath)
            Result.failure(e)
        }
    }

    suspend fun fetchPeerProfiles(currentUserId: String, limit: Long = 40L): Result<List<AnonymizedTasteVector>> {
        val path = CollaborativeProfileDoc.COLLECTION
        return try {
            val uid = auth.currentUser?.uid
            if (uid.isNullOrBlank() || uid != currentUserId) {
                return Result.success(emptyList())
            }
            val snapshot = collection()
                .orderBy("updatedAtMs", Query.Direction.DESCENDING)
                .limit(limit.coerceIn(1L, 60L))
                .get()
                .await()
            val peers = snapshot
                .toObjects(CollaborativeProfileDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .mapNotNull { it.toVector() }
                .filter { it.userId != uid }
            Result.success(peers)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }
}
