package com.sdmusic.app.data.update

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit

@Immutable
enum class AppNotificationCategory(val label: String) {
    APP_RELEASE("New release"),
    FEATURE_UPDATE("Feature update"),
    IMPORTANT_ALERT("Important alert")
}

@Immutable
data class AppNotificationItem(
    val id: String,
    val category: AppNotificationCategory,
    val title: String,
    val message: String,
    val timestampMs: Long,
    val versionName: String? = null,
    val actionUrl: String? = null,
    val isRead: Boolean = false
) {
    fun isReleaseNotification(): Boolean {
        return id.startsWith("release_") ||
            id.startsWith("ready_") ||
            category == AppNotificationCategory.APP_RELEASE
    }
}

@Immutable
data class AppReleaseSummary(
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val publishedAtMs: Long,
    val releaseUrl: String? = null
)

@Immutable
data class AppNotificationUiState(
    val items: List<AppNotificationItem> = emptyList(),
    val isRefreshing: Boolean = false
) {
    val unreadCount: Int
        get() = items.count { !it.isRead }
}

/**
 * Persists app release notes, feature updates, and important alerts locally.
 * Items older than [RETENTION_MS] (7 days) are automatically pruned on every read and write.
 */
class AppNotificationStore(
    appContext: Context? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val prefs: SharedPreferences? = appContext?.applicationContext?.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _state = MutableStateFlow(AppNotificationUiState())
    val state: StateFlow<AppNotificationUiState> = _state.asStateFlow()

    init {
        val initial = loadAndPruneLocked(clock())
        _state.value = AppNotificationUiState(items = initial)
    }

    fun pruneExpired(nowMs: Long = clock()) {
        synchronized(this) {
            val current = _state.value.items
            val pruned = filterValidItems(current, nowMs)
            if (pruned.size != current.size) {
                persistLocked(pruned)
                _state.update { it.copy(items = pruned) }
            }
        }
    }

    fun setRefreshing(refreshing: Boolean) {
        _state.update { it.copy(isRefreshing = refreshing) }
    }

    fun upsert(item: AppNotificationItem, nowMs: Long = clock()) {
        synchronized(this) {
            val cutoff = nowMs - RETENTION_MS
            if (item.timestampMs <= cutoff) {
                pruneExpired(nowMs)
                return
            }
            val current = filterValidItems(_state.value.items, nowMs).toMutableList()
            val existingIdx = current.indexOfFirst { it.id == item.id }
            if (existingIdx >= 0) {
                val existing = current[existingIdx]
                current[existingIdx] = item.copy(
                    isRead = existing.isRead || item.isRead,
                    // Preserve original published timestamp if caller didn't supply a newer valid one.
                    timestampMs = minOf(existing.timestampMs, item.timestampMs).takeIf { it > cutoff }
                        ?: item.timestampMs
                )
            } else {
                current.add(item)
            }
            val sorted = current.sortedByDescending { it.timestampMs }.take(MAX_ITEMS)
            persistLocked(sorted)
            _state.update { it.copy(items = sorted) }
        }
    }

    fun mergeReleases(releases: List<AppReleaseSummary>, nowMs: Long = clock()) {
        synchronized(this) {
            val cutoff = nowMs - RETENTION_MS
            val currentById = filterValidItems(_state.value.items, nowMs)
                .associateBy { it.id }
                .toMutableMap()

            releases.forEach { release ->
                val cleanVer = release.versionName.trim().removePrefix("v").removePrefix("V")
                if (cleanVer.isBlank()) return@forEach
                val ts = release.publishedAtMs
                if (ts <= cutoff) return@forEach
                val id = "release_$cleanVer"
                val existing = currentById[id]
                val notes = release.releaseNotes.trim()
                val category = inferCategoryFromReleaseNotes(notes)
                val title = release.title.trim().ifBlank { "New update: SD MUSIC v$cleanVer" }
                val message = notes.ifBlank { "Version $cleanVer is available with improvements and fixes." }
                currentById[id] = AppNotificationItem(
                    id = id,
                    category = category,
                    title = title,
                    message = message,
                    timestampMs = ts,
                    versionName = cleanVer,
                    actionUrl = release.releaseUrl,
                    isRead = existing?.isRead ?: false
                )
            }

            val sorted = filterValidItems(currentById.values.toList(), nowMs)
                .sortedByDescending { it.timestampMs }
                .take(MAX_ITEMS)
            persistLocked(sorted)
            _state.update { it.copy(items = sorted) }
        }
    }

    fun markRead(id: String, nowMs: Long = clock()) {
        synchronized(this) {
            val valid = filterValidItems(_state.value.items, nowMs)
            val updated = valid.map { item ->
                if (item.id == id && !item.isRead) item.copy(isRead = true) else item
            }
            persistLocked(updated)
            _state.update { it.copy(items = updated) }
        }
    }

    fun markAllRead(nowMs: Long = clock()) {
        synchronized(this) {
            val valid = filterValidItems(_state.value.items, nowMs)
            val updated = valid.map { it.copy(isRead = true) }
            persistLocked(updated)
            _state.update { it.copy(items = updated) }
        }
    }

    fun recordReleaseAvailable(manifest: AppVersionManifest, nowMs: Long = clock()) {
        val cleanVer = manifest.versionName.trim().removePrefix("v").removePrefix("V")
        if (cleanVer.isBlank()) return
        val category = if (manifest.mandatory) {
            AppNotificationCategory.IMPORTANT_ALERT
        } else {
            AppNotificationCategory.APP_RELEASE
        }
        val title = if (manifest.mandatory) {
            "Important update required: v$cleanVer"
        } else {
            "New update: SD MUSIC v$cleanVer"
        }
        val message = manifest.releaseNotes.trim()
            .ifBlank { "A new version of SD MUSIC is ready to download." }
        upsert(
            AppNotificationItem(
                id = "release_$cleanVer",
                category = category,
                title = title,
                message = message,
                timestampMs = nowMs,
                versionName = cleanVer,
                actionUrl = manifest.updateUrl
            ),
            nowMs = nowMs
        )
    }

    fun recordUpdateReadyToInstall(manifest: AppVersionManifest, nowMs: Long = clock()) {
        val cleanVer = manifest.versionName.trim().removePrefix("v").removePrefix("V")
        if (cleanVer.isBlank()) return
        upsert(
            AppNotificationItem(
                id = "ready_$cleanVer",
                category = AppNotificationCategory.IMPORTANT_ALERT,
                title = "Ready to install: SD MUSIC v$cleanVer",
                message = "The update package has finished downloading. Tap to install and restart.",
                timestampMs = nowMs,
                versionName = cleanVer,
                actionUrl = manifest.updateUrl
            ),
            nowMs = nowMs
        )
    }

    fun recordAppUpdated(versionName: String, nowMs: Long = clock()) {
        val cleanVer = versionName.trim().removePrefix("v").removePrefix("V")
        if (cleanVer.isBlank()) return
        upsert(
            AppNotificationItem(
                id = "updated_$cleanVer",
                category = AppNotificationCategory.FEATURE_UPDATE,
                title = "SD MUSIC updated to v$cleanVer",
                message = "You're now running the latest version with recent improvements and fixes.",
                timestampMs = nowMs,
                versionName = cleanVer
            ),
            nowMs = nowMs
        )
    }

    fun recordAlert(id: String, title: String, message: String, nowMs: Long = clock()) {
        upsert(
            AppNotificationItem(
                id = id,
                category = AppNotificationCategory.IMPORTANT_ALERT,
                title = title,
                message = message,
                timestampMs = nowMs
            ),
            nowMs = nowMs
        )
    }

    private fun inferCategoryFromReleaseNotes(notes: String): AppNotificationCategory {
        val lower = notes.lowercase()
        return when {
            lower.contains("important") || lower.contains("security") || lower.contains("critical") -> {
                AppNotificationCategory.IMPORTANT_ALERT
            }
            lower.contains("new feature") || lower.contains("added") || lower.contains("introducing") -> {
                AppNotificationCategory.FEATURE_UPDATE
            }
            else -> AppNotificationCategory.APP_RELEASE
        }
    }

    private fun loadAndPruneLocked(nowMs: Long): List<AppNotificationItem> {
        val raw = prefs?.getString(KEY_ITEMS_JSON, null) ?: return emptyList()
        val parsed = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                    val message = obj.optString("message")
                    val timestampMs = obj.optLong("timestampMs", 0L)
                    if (timestampMs <= 0L) continue
                    val catName = obj.optString("category")
                    val category = AppNotificationCategory.entries.firstOrNull { it.name == catName }
                        ?: AppNotificationCategory.APP_RELEASE
                    val versionName = obj.optString("versionName").takeIf { it.isNotBlank() }
                    val actionUrl = obj.optString("actionUrl").takeIf { it.isNotBlank() }
                    val isRead = obj.optBoolean("isRead", false)
                    add(
                        AppNotificationItem(
                            id = id,
                            category = category,
                            title = title,
                            message = message,
                            timestampMs = timestampMs,
                            versionName = versionName,
                            actionUrl = actionUrl,
                            isRead = isRead
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())

        val valid = filterValidItems(parsed, nowMs)
            .sortedByDescending { it.timestampMs }
            .take(MAX_ITEMS)
        if (valid.size != parsed.size) {
            persistLocked(valid)
        }
        return valid
    }

    private fun persistLocked(items: List<AppNotificationItem>) {
        val editor = prefs?.edit() ?: return
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("category", item.category.name)
                    put("title", item.title)
                    put("message", item.message)
                    put("timestampMs", item.timestampMs)
                    item.versionName?.let { put("versionName", it) }
                    item.actionUrl?.let { put("actionUrl", it) }
                    put("isRead", item.isRead)
                }
            )
        }
        editor.putString(KEY_ITEMS_JSON, array.toString()).apply()
    }

    companion object {
        val RETENTION_MS: Long = TimeUnit.DAYS.toMillis(7)
        private const val MAX_ITEMS = 50
        private const val PREFS_NAME = "sd_music_notifications_v1"
        private const val KEY_ITEMS_JSON = "items_json"

        fun filterValidItems(items: List<AppNotificationItem>, nowMs: Long): List<AppNotificationItem> {
            val cutoff = nowMs - RETENTION_MS
            return items.filter { it.timestampMs > cutoff && it.timestampMs <= nowMs + TimeUnit.DAYS.toMillis(1) }
        }

        fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
            val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
            val minutes = TimeUnit.MILLISECONDS.toMinutes(diffMs)
            val hours = TimeUnit.MILLISECONDS.toHours(diffMs)
            val days = TimeUnit.MILLISECONDS.toDays(diffMs)
            return when {
                minutes < 1 -> "Just now"
                hours < 1 -> "${minutes}m ago"
                days < 1 -> "${hours}h ago"
                else -> "$days day(s) ago"
            }
        }

        fun timeBasedGreeting(calendar: Calendar = Calendar.getInstance()): String {
            return when (calendar.get(Calendar.HOUR_OF_DAY)) {
                in 5..11 -> "Good Morning"
                in 12..16 -> "Good Afternoon"
                in 17..20 -> "Good Evening"
                else -> ""
            }
        }
    }
}
