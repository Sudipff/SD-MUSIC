package com.sdmusic.app.data.firestore

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.sdmusic.app.data.model.QueueTrack

enum class ListenTogetherRole(val wireValue: String) {
    NONE("none"),
    ADMIN("admin"),
    GUEST("guest")
}

@Keep
data class ListenTogetherParticipant(
    val uid: String = "",
    val displayName: String = "",
    val role: String = "guest",
    val joinedAtMs: Long = 0L,
    val syncPaused: Boolean = false
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "uid" to uid.trim().take(128),
        "displayName" to displayName.trim().ifBlank { "Listener" }.take(40),
        "role" to if (role == "admin") "admin" else "guest",
        "joinedAtMs" to joinedAtMs.coerceAtLeast(0L),
        "syncPaused" to (if (role == "admin") false else syncPaused)
    )

    companion object {
        fun fromRawMap(raw: Map<*, *>): ListenTogetherParticipant? {
            val uid = (raw["uid"] as? String)?.trim().orEmpty()
            if (uid.isEmpty()) return null
            val displayName = (raw["displayName"] as? String)?.trim().orEmpty().ifBlank { "Listener" }
            val role = (raw["role"] as? String)?.trim()?.lowercase().orEmpty()
            val joinedAtMs = (raw["joinedAtMs"] as? Number)?.toLong() ?: 0L
            val syncPaused = (raw["syncPaused"] as? Boolean) ?: false
            return ListenTogetherParticipant(
                uid = uid,
                displayName = displayName,
                role = if (role == "admin") "admin" else "guest",
                joinedAtMs = joinedAtMs.coerceAtLeast(0L),
                syncPaused = if (role == "admin") false else syncPaused
            )
        }
    }
}

enum class GuestSyncCorrectionMode {
    NONE,
    MICRO_SPEED,
    HARD_SEEK
}

data class GuestSyncCorrection(
    val mode: GuestSyncCorrectionMode,
    val targetPositionMs: Long,
    val effectiveSpeed: Float,
    val driftMs: Long
)

data class ListenTogetherPlaybackSnapshot(
    val track: QueueTrack?,
    val playing: Boolean,
    val positionMs: Long,
    val syncEpochMs: Long,
    val playbackSpeed: Double,
    val syncSeq: Long,
    val lastAction: String
) {
    fun estimateLivePositionMs(nowEpochMs: Long = System.currentTimeMillis()): Long {
        if (!playing) return positionMs.coerceAtLeast(0L)
        val deltaMs = (nowEpochMs - syncEpochMs).coerceIn(0L, 60_000L)
        val speed = playbackSpeed.coerceIn(0.25, 3.0)
        return (positionMs + (deltaMs * speed).toLong()).coerceAtLeast(0L)
    }

    fun estimateLivePositionMsWithClockOffset(
        nowEpochMs: Long = System.currentTimeMillis(),
        guestMinusHostClockMs: Long = 0L
    ): Long = estimateLivePositionMs(nowEpochMs - guestMinusHostClockMs)

    fun computeGuestSyncCorrection(
        localPositionMs: Long,
        targetPositionMs: Long,
        baseSpeed: Float,
        fromExplicitSeekOrReady: Boolean
    ): GuestSyncCorrection {
        val safeBaseSpeed = baseSpeed.coerceIn(0.5f, 2.0f)
        val signedDriftMs = localPositionMs - targetPositionMs
        val absDriftMs = kotlin.math.abs(signedDriftMs)
        if (!playing) {
            return if (absDriftMs > PAUSED_SEEK_DRIFT_THRESHOLD_MS) {
                GuestSyncCorrection(
                    mode = GuestSyncCorrectionMode.HARD_SEEK,
                    targetPositionMs = targetPositionMs.coerceAtLeast(0L),
                    effectiveSpeed = safeBaseSpeed,
                    driftMs = signedDriftMs
                )
            } else {
                GuestSyncCorrection(
                    mode = GuestSyncCorrectionMode.NONE,
                    targetPositionMs = targetPositionMs.coerceAtLeast(0L),
                    effectiveSpeed = safeBaseSpeed,
                    driftMs = signedDriftMs
                )
            }
        }
        return when {
            (fromExplicitSeekOrReady && absDriftMs > READY_OR_SEEK_HARD_THRESHOLD_MS) ||
                absDriftMs > PLAYING_HARD_SEEK_THRESHOLD_MS -> GuestSyncCorrection(
                mode = GuestSyncCorrectionMode.HARD_SEEK,
                targetPositionMs = targetPositionMs.coerceAtLeast(0L),
                effectiveSpeed = safeBaseSpeed,
                driftMs = signedDriftMs
            )
            absDriftMs > MICRO_SPEED_DRIFT_THRESHOLD_MS -> {
                val factor = if (signedDriftMs < 0L) 1.06f else 0.94f
                GuestSyncCorrection(
                    mode = GuestSyncCorrectionMode.MICRO_SPEED,
                    targetPositionMs = targetPositionMs.coerceAtLeast(0L),
                    effectiveSpeed = (safeBaseSpeed * factor).coerceIn(0.5f, 2.0f),
                    driftMs = signedDriftMs
                )
            }
            else -> GuestSyncCorrection(
                mode = GuestSyncCorrectionMode.NONE,
                targetPositionMs = targetPositionMs.coerceAtLeast(0L),
                effectiveSpeed = safeBaseSpeed,
                driftMs = signedDriftMs
            )
        }
    }

    companion object {
        internal const val PAUSED_SEEK_DRIFT_THRESHOLD_MS = 300L
        internal const val READY_OR_SEEK_HARD_THRESHOLD_MS = 240L
        internal const val PLAYING_HARD_SEEK_THRESHOLD_MS = 750L
        internal const val MICRO_SPEED_DRIFT_THRESHOLD_MS = 100L
        private const val TYPICAL_ONE_WAY_SYNC_LATENCY_MS = 80L
        private const val NORMAL_DELIVERY_MAX_MS = 450L
        private const val MAX_CLOCK_SKEW_CLAMP_MS = 30_000L

        fun updateObservedClockOffsetMs(
            previousMinSampleMs: Long?,
            syncEpochMs: Long,
            localArrivalMs: Long
        ): Pair<Long?, Long> {
            val sampleMs = localArrivalMs - syncEpochMs
            if (sampleMs !in -MAX_CLOCK_SKEW_CLAMP_MS..MAX_CLOCK_SKEW_CLAMP_MS) {
                val prevEff = previousMinSampleMs?.let { effectiveOffsetFromSample(it) } ?: 0L
                return previousMinSampleMs to prevEff
            }
            val nextMin = if (previousMinSampleMs == null) sampleMs else minOf(previousMinSampleMs, sampleMs)
            return nextMin to effectiveOffsetFromSample(nextMin)
        }

        private fun effectiveOffsetFromSample(minSampleMs: Long): Long {
            return if (minSampleMs < 0L || minSampleMs > NORMAL_DELIVERY_MAX_MS) {
                (minSampleMs - TYPICAL_ONE_WAY_SYNC_LATENCY_MS).coerceIn(
                    -MAX_CLOCK_SKEW_CLAMP_MS,
                    MAX_CLOCK_SKEW_CLAMP_MS
                )
            } else {
                0L
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class ListenTogetherRoomDoc(
    @DocumentId val id: String = "",
    val roomCode: String = "",
    val hostUid: String = "",
    val hostName: String = "",
    val status: String = "active",
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val syncEpochMs: Long = 0L,
    val playbackSpeed: Double = 1.0,
    val syncSeq: Long = 0L,
    val lastAction: String = "create",
    val trackVideoId: String? = null,
    val trackTitle: String? = null,
    val trackArtist: String? = null,
    val trackThumbnail: String? = null,
    val trackDuration: String? = null,
    val trackDurationSeconds: Long? = null,
    val participantUids: List<String> = emptyList(),
    val participants: List<Map<String, Any?>> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedRoomCode(): String = roomCode.ifBlank { id }.trim().uppercase()

    fun parsedParticipants(): List<ListenTogetherParticipant> =
        participants.mapNotNull { ListenTogetherParticipant.fromRawMap(it) }

    fun toTrackOrNull(): QueueTrack? {
        val vid = trackVideoId?.trim().orEmpty()
        if (vid.isEmpty()) return null
        return FirestoreTrackMapHelper.toQueueTrack(
            resolvedId = vid,
            title = trackTitle.orEmpty(),
            artist = trackArtist.orEmpty(),
            thumbnail = trackThumbnail.orEmpty(),
            duration = trackDuration,
            durationSeconds = trackDurationSeconds,
            albumName = null,
            albumBrowseId = null,
            artistBrowseId = null
        )
    }

    fun toPlaybackSnapshot(): ListenTogetherPlaybackSnapshot = ListenTogetherPlaybackSnapshot(
        track = toTrackOrNull(),
        playing = playing,
        positionMs = positionMs.coerceAtLeast(0L),
        syncEpochMs = syncEpochMs.coerceAtLeast(0L),
        playbackSpeed = playbackSpeed.coerceIn(0.25, 3.0),
        syncSeq = syncSeq.coerceAtLeast(0L),
        lastAction = lastAction.ifBlank { "track" }
    )

    companion object {
        const val ROOM_CODE_LENGTH = 8
        const val MAX_PARTICIPANTS = 8
        private const val CODE_CHARSET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
        private val VALID_ROOM_CODE_REGEX = Regex("^[A-Z0-9]{8}$")
        private val EMBEDDED_CODE_REGEX = Regex("[A-Z0-9]{8}")
        private val VALID_ACTIONS = setOf(
            "create", "play", "pause", "seek", "track", "next", "previous", "heartbeat", "close"
        )

        fun isValidRoomCode(code: String): Boolean = VALID_ROOM_CODE_REGEX.matches(code.trim().uppercase())

        fun normalizeDisplayName(raw: String): String =
            raw.trim().replace(Regex("\\s+"), " ").take(40)

        fun normalizeRoomCodeInput(raw: String): String =
            raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(ROOM_CODE_LENGTH)

        fun generateRoomCode(): String = buildString(ROOM_CODE_LENGTH) {
            repeat(ROOM_CODE_LENGTH) {
                append(CODE_CHARSET.random())
            }
        }

        fun buildSharePayload(roomCode: String): String = "sdmusic://listen/${roomCode.trim().uppercase()}"

        fun extractRoomCodeFromQr(raw: String): String? {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return null
            val upper = cleaned.uppercase()
            if (isValidRoomCode(upper)) return upper
            val queryMatch = Regex("[?&]CODE=([A-Z0-9]{8})").find(upper)?.groupValues?.getOrNull(1)
            if (queryMatch != null && isValidRoomCode(queryMatch)) return queryMatch
            val pathMatch = Regex("LISTEN/([A-Z0-9]{8})").find(upper)?.groupValues?.getOrNull(1)
            if (pathMatch != null && isValidRoomCode(pathMatch)) return pathMatch
            val stripped = upper.filter { it in 'A'..'Z' || it in '0'..'9' }
            if (isValidRoomCode(stripped)) return stripped
            return EMBEDDED_CODE_REGEX.find(upper)?.value?.takeIf { isValidRoomCode(it) }
        }

        @Suppress("UNCHECKED_CAST")
        private fun applyTrackFields(
            target: MutableMap<String, Any?>,
            track: QueueTrack?,
            deleteAbsentOptionalFields: Boolean = false
        ) {
            if (track == null || !FirestoreTrackMapHelper.isValidDocId(track.videoId)) return
            target["trackVideoId"] = track.videoId
            target["trackTitle"] = track.title.trim().ifBlank { "Untitled" }.take(300)
            target["trackArtist"] = track.artist.trim().ifBlank { "Unknown Artist" }.take(300)
            target["trackThumbnail"] = FirestoreTrackMapHelper.sanitizeHttpsUrl(track.thumbnail, 1000)
            val cleanDuration = track.duration?.trim()?.takeIf { it.isNotBlank() }?.take(32)
            val cleanDurationSeconds = track.durationSeconds?.takeIf { it in 0..86400 }?.toLong()
            target["trackDuration"] = cleanDuration ?: if (deleteAbsentOptionalFields) FieldValue.delete() else null
            target["trackDurationSeconds"] = cleanDurationSeconds ?: if (deleteAbsentOptionalFields) FieldValue.delete() else null
        }

        @Suppress("UNCHECKED_CAST")
        fun toCreateMap(
            roomCode: String,
            hostUid: String,
            hostName: String,
            initialTrack: QueueTrack?,
            playing: Boolean,
            positionMs: Long,
            playbackSpeed: Float,
            nowEpochMs: Long = System.currentTimeMillis()
        ): Map<String, Any> {
            val cleanCode = roomCode.trim().uppercase()
            val cleanHostName = normalizeDisplayName(hostName).ifBlank { "Host" }
            val hostParticipant = ListenTogetherParticipant(
                uid = hostUid,
                displayName = cleanHostName,
                role = "admin",
                joinedAtMs = nowEpochMs
            )
            return mutableMapOf<String, Any?>(
                "roomCode" to cleanCode,
                "hostUid" to hostUid,
                "hostName" to cleanHostName,
                "status" to "active",
                "playing" to (playing && initialTrack != null),
                "positionMs" to positionMs.coerceIn(0L, 86_400_000L),
                "syncEpochMs" to nowEpochMs.coerceAtLeast(0L),
                "playbackSpeed" to playbackSpeed.toDouble().coerceIn(0.25, 3.0),
                "syncSeq" to 1L,
                "lastAction" to "create",
                "participantUids" to listOf(hostUid),
                "participants" to listOf(hostParticipant.toFirestoreMap()),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).apply {
                applyTrackFields(this, initialTrack, deleteAbsentOptionalFields = false)
            }.filterValues { it != null } as Map<String, Any>
        }

        @Suppress("UNCHECKED_CAST")
        fun toHostSyncMap(
            track: QueueTrack?,
            playing: Boolean,
            positionMs: Long,
            playbackSpeed: Float,
            syncSeq: Long,
            action: String,
            nowEpochMs: Long = System.currentTimeMillis()
        ): Map<String, Any> {
            val safeAction = action.lowercase().takeIf { it in VALID_ACTIONS } ?: "track"
            return mutableMapOf<String, Any?>(
                "playing" to playing,
                "positionMs" to positionMs.coerceIn(0L, 86_400_000L),
                "syncEpochMs" to nowEpochMs.coerceAtLeast(0L),
                "playbackSpeed" to playbackSpeed.toDouble().coerceIn(0.25, 3.0),
                "syncSeq" to syncSeq.coerceAtLeast(0L),
                "lastAction" to safeAction,
                "updatedAt" to FieldValue.serverTimestamp()
            ).apply {
                applyTrackFields(this, track, deleteAbsentOptionalFields = true)
            }.filterValues { it != null } as Map<String, Any>
        }

        fun toCloseRoomMap(): Map<String, Any> = mapOf(
            "status" to "closed",
            "playing" to false,
            "lastAction" to "close",
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}
