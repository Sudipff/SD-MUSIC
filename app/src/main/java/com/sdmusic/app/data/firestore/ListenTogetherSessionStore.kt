package com.sdmusic.app.data.firestore

import android.content.Context
import android.content.SharedPreferences
import com.sdmusic.app.core.security.LocalDataCipher

data class PersistedListenTogetherSession(
    val roomCode: String,
    val role: ListenTogetherRole,
    val displayName: String
)

interface ListenTogetherSessionStorage {
    fun save(roomCode: String, role: ListenTogetherRole, displayName: String)
    fun load(): PersistedListenTogetherSession?
    fun clear()
}

class ListenTogetherSessionStore(context: Context) : ListenTogetherSessionStorage {
    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun save(roomCode: String, role: ListenTogetherRole, displayName: String) {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(roomCode)
        if (!ListenTogetherRoomDoc.isValidRoomCode(cleanCode) || role == ListenTogetherRole.NONE) {
            clear()
            return
        }
        val cleanName = ListenTogetherRoomDoc.normalizeDisplayName(displayName)
        runCatching {
            prefs.edit()
                .putString(KEY_ROOM_CODE, LocalDataCipher.encrypt(cleanCode))
                .putString(KEY_ROLE, LocalDataCipher.encrypt(role.wireValue))
                .putString(KEY_DISPLAY_NAME, LocalDataCipher.encrypt(cleanName))
                .commit()
        }
    }

    override fun load(): PersistedListenTogetherSession? {
        return runCatching {
            val storedCode = prefs.getString(KEY_ROOM_CODE, null) ?: return@runCatching null
            val rawCode = LocalDataCipher.decryptOrLegacyPlaintext(storedCode) ?: run {
                clear()
                return@runCatching null
            }
            val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(rawCode)
            if (!ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) {
                clear()
                return@runCatching null
            }
            val storedRole = prefs.getString(KEY_ROLE, null)
            val rawRole = LocalDataCipher.decryptOrLegacyPlaintext(storedRole)
            val role = when (rawRole) {
                ListenTogetherRole.ADMIN.wireValue -> ListenTogetherRole.ADMIN
                ListenTogetherRole.GUEST.wireValue -> ListenTogetherRole.GUEST
                else -> return@runCatching null
            }
            val storedName = prefs.getString(KEY_DISPLAY_NAME, "")
            val displayName = ListenTogetherRoomDoc.normalizeDisplayName(
                LocalDataCipher.decryptOrLegacyPlaintext(storedName).orEmpty()
            )
            if (!LocalDataCipher.isEncrypted(storedCode) || !LocalDataCipher.isEncrypted(storedRole)) {
                save(cleanCode, role, displayName)
            }
            PersistedListenTogetherSession(
                roomCode = cleanCode,
                role = role,
                displayName = displayName
            )
        }.getOrNull()
    }

    override fun clear() {
        runCatching {
            prefs.edit()
                .remove(KEY_ROOM_CODE)
                .remove(KEY_ROLE)
                .remove(KEY_DISPLAY_NAME)
                .commit()
        }
    }

    companion object {
        const val PREFS_NAME = "sd_music_listen_together"
        private const val KEY_ROOM_CODE = "active_room_code"
        private const val KEY_ROLE = "active_room_role"
        private const val KEY_DISPLAY_NAME = "active_room_display_name"
    }
}
