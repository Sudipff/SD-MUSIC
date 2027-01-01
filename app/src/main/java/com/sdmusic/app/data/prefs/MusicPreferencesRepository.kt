package com.sdmusic.app.data.prefs

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import com.sdmusic.app.core.security.LocalDataCipher
import com.sdmusic.app.data.model.AppIconStyle
import com.sdmusic.app.data.model.AppMode
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.data.model.AutoSaveSongsMode
import com.sdmusic.app.data.model.LyricsProviderPreference
import com.sdmusic.app.data.model.LyricsStyle
import com.sdmusic.app.data.model.MusicSearchSource
import com.sdmusic.app.data.model.NowPlayingStyle
import com.sdmusic.app.data.model.DEFAULT_MUSIC_LANGUAGES
import com.sdmusic.app.data.model.normalizeAudioQuality
import com.sdmusic.app.data.model.normalizeMusicLanguages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.IOException

private val Context.musicPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sd_music_preferences_v1",
    corruptionHandler = ReplaceFileCorruptionHandler {
        MusicPreferencesRepository.restoreBackupPreferencesOrEmpty()
    }
)

@Immutable
data class MusicUserPreferences(
    val searchSource: MusicSearchSource = MusicSearchSource.YTMUSIC,
    val selectedLanguages: List<String> = DEFAULT_MUSIC_LANGUAGES,
    val preferredAudioQuality: Int = 64,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val appMode: AppMode = AppMode.MUSIC,
    val favoriteTrackIds: Set<String> = emptySet(),
    val nowPlayingStyle: NowPlayingStyle = NowPlayingStyle.APPLE_MUSIC,
    val appIconStyle: AppIconStyle = AppIconStyle.LIQUID_GLASS,
    val lyricsStyle: LyricsStyle = LyricsStyle.APPLE_MUSIC,
    val animatedLyricsBackground: Boolean = true,
    val pulseToTheBeat: Boolean = false,
    val endlessQueue: Boolean = true,
    val strictPlaylistMatch: Boolean = true,
    val keepPlaybackWhenAppClosed: Boolean = false,
    val mainLyricsProvider: LyricsProviderPreference = LyricsProviderPreference.AUTO,
    val liquidGlassIntensity: Float = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY,
    val liquidGlassOpacity: Float = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY,
    val autoSaveSongsEnabled: Boolean = false,
    val autoSaveSongsMode: AutoSaveSongsMode = AutoSaveSongsMode.WHEN_FULLY_CACHED,
    val skipSilenceEnabled: Boolean = false,
    val vibrationEnabled: Boolean = true,
    val vibrationIntensity: Float = MusicPreferencesRepository.DEFAULT_VIBRATION_INTENSITY,
    val searchHistory: List<String> = emptyList()
) {
    fun sameSettingsAs(other: MusicUserPreferences): Boolean =
        searchSource == other.searchSource &&
            selectedLanguages == other.selectedLanguages &&
            preferredAudioQuality == other.preferredAudioQuality &&
            themeMode == other.themeMode &&
            appMode == other.appMode &&
            nowPlayingStyle == other.nowPlayingStyle &&
            appIconStyle == other.appIconStyle &&
            lyricsStyle == other.lyricsStyle &&
            animatedLyricsBackground == other.animatedLyricsBackground &&
            pulseToTheBeat == other.pulseToTheBeat &&
            endlessQueue == other.endlessQueue &&
            strictPlaylistMatch == other.strictPlaylistMatch &&
            keepPlaybackWhenAppClosed == other.keepPlaybackWhenAppClosed &&
            mainLyricsProvider == other.mainLyricsProvider &&
            skipSilenceEnabled == other.skipSilenceEnabled &&
            vibrationEnabled == other.vibrationEnabled &&
            vibrationIntensity == other.vibrationIntensity
}

class MusicPreferencesRepository(private val context: Context) {

    private object Keys {
        val SEARCH_SOURCE = stringPreferencesKey("music_search_source_v1")
        val SELECTED_LANGUAGES = stringPreferencesKey("music_languages_v1")
        val PREFERRED_AUDIO_QUALITY = intPreferencesKey("preferred_audio_quality_v1")
        val THEME_MODE = stringPreferencesKey("theme_mode_v1")
        val APP_MODE = stringPreferencesKey("app_mode_v1")
        val FAVORITE_TRACK_IDS = stringSetPreferencesKey("favorite_track_ids_v1")
        val NOW_PLAYING_STYLE = stringPreferencesKey("now_playing_style_v1")
        val APP_ICON_STYLE = stringPreferencesKey("app_icon_style_v1")
        val LYRICS_STYLE = stringPreferencesKey("lyrics_style_v1")
        val ANIMATED_LYRICS_BG = booleanPreferencesKey("animated_lyrics_bg_v1")
        val PULSE_TO_BEAT = booleanPreferencesKey("pulse_to_beat_v1")
        val ENDLESS_QUEUE = booleanPreferencesKey("endless_queue_v1")
        val STRICT_PLAYLIST_MATCH = booleanPreferencesKey("strict_playlist_match_v1")
        val KEEP_PLAYBACK_WHEN_APP_CLOSED = booleanPreferencesKey("keep_playback_when_app_closed_v2")
        val MAIN_LYRICS_PROVIDER = stringPreferencesKey("main_lyrics_provider_v1")
        val LIQUID_GLASS_INTENSITY = floatPreferencesKey("liquid_glass_intensity_v1")
        val LIQUID_GLASS_OPACITY = floatPreferencesKey("liquid_glass_opacity_v1")
        val AUTO_SAVE_SONGS_ENABLED = booleanPreferencesKey("auto_save_songs_enabled_v1")
        val AUTO_SAVE_SONGS_MODE = stringPreferencesKey("auto_save_songs_mode_v1")
        val SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled_v1")
        val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled_v1")
        val VIBRATION_INTENSITY = floatPreferencesKey("vibration_intensity_v1")
        val SEARCH_HISTORY = stringPreferencesKey("search_history_v1")
        val PREFS_UPDATED_AT_MS = longPreferencesKey("prefs_updated_at_ms_v1")
    }

    private val keepPlaybackSyncLock = Any()

    @Volatile
    private var lastSyncedKeepPlaybackFlag: Boolean? = null

    @Volatile
    private var pendingExplicitKeepPlaybackFlag: Boolean? = null

    @Volatile
    private var cachedLocalPreferencesUpdatedAtMs: Long = 0L

    @Volatile
    private var backupSeededFromDataStore: Boolean = false

    init {
        registerAppContext(context)
    }

    val preferencesFlow: Flow<MusicUserPreferences> = context.musicPrefsDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs ->
            val backup = backupPrefs(context)
            val source = MusicSearchSource.fromValue(
                prefs[Keys.SEARCH_SOURCE] ?: backup.getString(BK_SEARCH_SOURCE, null)
            )
            val rawLangs = prefs[Keys.SELECTED_LANGUAGES]
                ?: backup.getString(BK_SELECTED_LANGUAGES, null)
            val languages = if (rawLangs == null) {
                DEFAULT_MUSIC_LANGUAGES
            } else {
                normalizeMusicLanguages(rawLangs.split(","))
            }
            val quality = normalizeAudioQuality(
                prefs[Keys.PREFERRED_AUDIO_QUALITY]
                    ?: if (backup.contains(BK_AUDIO_QUALITY)) backup.getInt(BK_AUDIO_QUALITY, 64) else 64
            )
            val themeRaw = prefs[Keys.THEME_MODE] ?: backup.getString(BK_THEME_MODE, null)
            val theme = themeRaw?.let { AppThemeMode.fromValue(it) } ?: AppThemeMode.DARK
            val appMode = AppMode.fromValue(
                prefs[Keys.APP_MODE] ?: backup.getString(BK_APP_MODE, null)
            )
            val favorites = prefs[Keys.FAVORITE_TRACK_IDS].orEmpty()
            val keepPlayback = prefs[Keys.KEEP_PLAYBACK_WHEN_APP_CLOSED]
                ?: if (backup.contains(BK_KEEP_PLAYBACK)) backup.getBoolean(BK_KEEP_PLAYBACK, false) else false

            MusicUserPreferences(
                searchSource = source,
                selectedLanguages = languages,
                preferredAudioQuality = quality,
                themeMode = theme,
                appMode = appMode,
                favoriteTrackIds = favorites,
                nowPlayingStyle = NowPlayingStyle.fromValue(
                    prefs[Keys.NOW_PLAYING_STYLE] ?: backup.getString(BK_NOW_PLAYING_STYLE, null)
                ),
                appIconStyle = AppIconStyle.fromValue(
                    prefs[Keys.APP_ICON_STYLE] ?: backup.getString(BK_APP_ICON_STYLE, null)
                ),
                lyricsStyle = LyricsStyle.fromValue(
                    prefs[Keys.LYRICS_STYLE] ?: backup.getString(BK_LYRICS_STYLE, null)
                ),
                animatedLyricsBackground = prefs[Keys.ANIMATED_LYRICS_BG]
                    ?: if (backup.contains(BK_ANIMATED_LYRICS_BG)) backup.getBoolean(BK_ANIMATED_LYRICS_BG, true) else true,
                pulseToTheBeat = prefs[Keys.PULSE_TO_BEAT]
                    ?: if (backup.contains(BK_PULSE_TO_BEAT)) backup.getBoolean(BK_PULSE_TO_BEAT, false) else false,
                endlessQueue = prefs[Keys.ENDLESS_QUEUE]
                    ?: if (backup.contains(BK_ENDLESS_QUEUE)) backup.getBoolean(BK_ENDLESS_QUEUE, true) else true,
                strictPlaylistMatch = prefs[Keys.STRICT_PLAYLIST_MATCH]
                    ?: if (backup.contains(BK_STRICT_PLAYLIST_MATCH)) backup.getBoolean(BK_STRICT_PLAYBACK_MATCH, true) else true,
                keepPlaybackWhenAppClosed = keepPlayback,
                mainLyricsProvider = LyricsProviderPreference.fromValue(
                    prefs[Keys.MAIN_LYRICS_PROVIDER] ?: backup.getString(BK_MAIN_LYRICS_PROVIDER, null)
                ),
                liquidGlassIntensity = normalizeLiquidGlassIntensity(
                    prefs[Keys.LIQUID_GLASS_INTENSITY]
                        ?: if (backup.contains(BK_LIQUID_GLASS_INTENSITY)) {
                            backup.getFloat(BK_LIQUID_GLASS_INTENSITY, DEFAULT_LIQUID_GLASS_INTENSITY)
                        } else {
                            DEFAULT_LIQUID_GLASS_INTENSITY
                        }
                ),
                liquidGlassOpacity = normalizeLiquidGlassOpacity(
                    prefs[Keys.LIQUID_GLASS_OPACITY]
                        ?: if (backup.contains(BK_LIQUID_GLASS_OPACITY)) {
                            backup.getFloat(BK_LIQUID_GLASS_OPACITY, DEFAULT_LIQUID_GLASS_OPACITY)
                        } else {
                            DEFAULT_LIQUID_GLASS_OPACITY
                        }
                ),
                autoSaveSongsEnabled = prefs[Keys.AUTO_SAVE_SONGS_ENABLED]
                    ?: if (backup.contains(BK_AUTO_SAVE_ENABLED)) backup.getBoolean(BK_AUTO_SAVE_ENABLED, false) else false,
                autoSaveSongsMode = AutoSaveSongsMode.fromValue(
                    prefs[Keys.AUTO_SAVE_SONGS_MODE] ?: backup.getString(BK_AUTO_SAVE_MODE, null)
                ),
                skipSilenceEnabled = prefs[Keys.SKIP_SILENCE_ENABLED]
                    ?: if (backup.contains(BK_SKIP_SILENCE)) backup.getBoolean(BK_SKIP_SILENCE, false) else false,
                vibrationEnabled = prefs[Keys.VIBRATION_ENABLED]
                    ?: if (backup.contains(BK_VIBRATION_ENABLED)) backup.getBoolean(BK_VIBRATION_ENABLED, true) else true,
                vibrationIntensity = normalizeVibrationIntensity(
                    prefs[Keys.VIBRATION_INTENSITY]
                        ?: if (backup.contains(BK_VIBRATION_INTENSITY)) {
                            backup.getFloat(BK_VIBRATION_INTENSITY, DEFAULT_VIBRATION_INTENSITY)
                        } else {
                            DEFAULT_VIBRATION_INTENSITY
                        }
                ),
                searchHistory = decodeSearchHistory(
                    prefs[Keys.SEARCH_HISTORY] ?: backup.getString(BK_SEARCH_HISTORY, null)
                )
            )
        }
        .distinctUntilChanged()
        .onEach { mapped ->
            if (!backupSeededFromDataStore) {
                backupSeededFromDataStore = true
                seedBackupIfMissing(context, mapped)
            }
            synchronized(keepPlaybackSyncLock) {
                val pending = pendingExplicitKeepPlaybackFlag
                if (pending != null) {
                    if (mapped.keepPlaybackWhenAppClosed == pending) {
                        pendingExplicitKeepPlaybackFlag = null
                    } else {
                        return@synchronized
                    }
                }
                if (lastSyncedKeepPlaybackFlag != mapped.keepPlaybackWhenAppClosed) {
                    lastSyncedKeepPlaybackFlag = mapped.keepPlaybackWhenAppClosed
                    setKeepPlaybackWhenAppClosedSync(context, mapped.keepPlaybackWhenAppClosed, commit = true)
                }
            }
        }
        .flowOn(Dispatchers.Default)

    private fun androidx.datastore.preferences.core.MutablePreferences.touchPreferencesUpdatedAt(
        editedAtMs: Long
    ) {
        val next = maxOf(this[Keys.PREFS_UPDATED_AT_MS] ?: 0L, editedAtMs.coerceAtLeast(0L))
        this[Keys.PREFS_UPDATED_AT_MS] = next
        cachedLocalPreferencesUpdatedAtMs = maxOf(cachedLocalPreferencesUpdatedAtMs, next)
        writeBackup(context) { putLong(BK_UPDATED_AT_MS, next) }
    }

    suspend fun getLocalPreferencesUpdatedAtMs(): Long {
        val stored = try {
            context.musicPrefsDataStore.data.first()[Keys.PREFS_UPDATED_AT_MS] ?: 0L
        } catch (e: IOException) {
            0L
        }
        val backedUp = runCatching { backupPrefs(context).getLong(BK_UPDATED_AT_MS, 0L) }.getOrDefault(0L)
        return maxOf(cachedLocalPreferencesUpdatedAtMs, stored, backedUp)
    }

    suspend fun hasSavedLocalPreferences(): Boolean {
        val dsHasKeys = runCatching {
            val keys = context.musicPrefsDataStore.data.first().asMap().keys
            keys.any { it != Keys.FAVORITE_TRACK_IDS }
        }.getOrDefault(false)
        if (dsHasKeys) return true
        return runCatching { backupPrefs(context).all.isNotEmpty() }.getOrDefault(false)
    }

    suspend fun setSearchSource(source: MusicSearchSource, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putString(BK_SEARCH_SOURCE, source.apiValue) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SEARCH_SOURCE] = source.apiValue
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setSelectedLanguages(languages: List<String>, editedAtMs: Long = System.currentTimeMillis()) {
        val normalized = normalizeMusicLanguages(languages)
        val encoded = normalized.joinToString(",")
        writeBackup(context) { putString(BK_SELECTED_LANGUAGES, encoded) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SELECTED_LANGUAGES] = encoded
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun toggleLanguage(langId: String, editedAtMs: Long = System.currentTimeMillis()): List<String> {
        val cleanId = langId.trim().lowercase()
        var updated: List<String> = emptyList()
        context.musicPrefsDataStore.edit { prefs ->
            val rawCurrent = prefs[Keys.SELECTED_LANGUAGES]
                ?: backupPrefs(context).getString(BK_SELECTED_LANGUAGES, null)
            val current = if (rawCurrent == null) {
                DEFAULT_MUSIC_LANGUAGES
            } else {
                normalizeMusicLanguages(rawCurrent.split(","))
            }
            val next = if (cleanId in current) {
                current - cleanId
            } else {
                normalizeMusicLanguages(current + cleanId)
            }
            updated = next
            val encoded = next.joinToString(",")
            prefs[Keys.SELECTED_LANGUAGES] = encoded
            writeBackup(context) { putString(BK_SELECTED_LANGUAGES, encoded) }
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
        return updated
    }

    suspend fun setPreferredAudioQuality(kbps: Int, editedAtMs: Long = System.currentTimeMillis()) {
        val safeQuality = normalizeAudioQuality(kbps)
        writeBackup(context) { putInt(BK_AUDIO_QUALITY, safeQuality) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_AUDIO_QUALITY] = safeQuality
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putString(BK_THEME_MODE, mode.value) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.value
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setAppMode(mode: AppMode, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putString(BK_APP_MODE, mode.value) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.APP_MODE] = mode.value
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setNowPlayingStyle(style: NowPlayingStyle, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putString(BK_NOW_PLAYING_STYLE, style.value) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.NOW_PLAYING_STYLE] = style.value
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setAppIconStyle(style: AppIconStyle, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putString(BK_APP_ICON_STYLE, style.value) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.APP_ICON_STYLE] = style.value
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setLyricsStyle(style: LyricsStyle, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putString(BK_LYRICS_STYLE, style.value) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.LYRICS_STYLE] = style.value
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setAnimatedLyricsBackground(enabled: Boolean, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putBoolean(BK_ANIMATED_LYRICS_BG, enabled) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.ANIMATED_LYRICS_BG] = enabled
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setPulseToTheBeat(enabled: Boolean, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putBoolean(BK_PULSE_TO_BEAT, enabled) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.PULSE_TO_BEAT] = enabled
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setEndlessQueue(enabled: Boolean, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putBoolean(BK_ENDLESS_QUEUE, enabled) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.ENDLESS_QUEUE] = enabled
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setStrictPlaylistMatch(enabled: Boolean, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putBoolean(BK_STRICT_PLAYBACK_MATCH, enabled) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.STRICT_PLAYLIST_MATCH] = enabled
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setKeepPlaybackWhenAppClosed(enabled: Boolean, editedAtMs: Long = System.currentTimeMillis()) {
        synchronized(keepPlaybackSyncLock) {
            pendingExplicitKeepPlaybackFlag = enabled
            lastSyncedKeepPlaybackFlag = enabled
            setKeepPlaybackWhenAppClosedSync(context, enabled, commit = true)
        }
        writeBackup(context) { putBoolean(BK_KEEP_PLAYBACK, enabled) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.KEEP_PLAYBACK_WHEN_APP_CLOSED] = enabled
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setMainLyricsProvider(provider: LyricsProviderPreference, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putString(BK_MAIN_LYRICS_PROVIDER, provider.value) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.MAIN_LYRICS_PROVIDER] = provider.value
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setLiquidGlassIntensity(intensity: Float) {
        val safeValue = normalizeLiquidGlassIntensity(intensity)
        writeBackup(context) { putFloat(BK_LIQUID_GLASS_INTENSITY, safeValue) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.LIQUID_GLASS_INTENSITY] = safeValue
        }
    }

    suspend fun setLiquidGlassOpacity(opacity: Float) {
        val safeValue = normalizeLiquidGlassOpacity(opacity)
        writeBackup(context) { putFloat(BK_LIQUID_GLASS_OPACITY, safeValue) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.LIQUID_GLASS_OPACITY] = safeValue
        }
    }

    suspend fun setAutoSaveSongsEnabled(enabled: Boolean) {
        writeBackup(context) { putBoolean(BK_AUTO_SAVE_ENABLED, enabled) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_SAVE_SONGS_ENABLED] = enabled
        }
    }

    suspend fun setAutoSaveSongsMode(mode: AutoSaveSongsMode) {
        writeBackup(context) { putString(BK_AUTO_SAVE_MODE, mode.value) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_SAVE_SONGS_MODE] = mode.value
        }
    }

    suspend fun setSkipSilenceEnabled(enabled: Boolean, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putBoolean(BK_SKIP_SILENCE, enabled) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SKIP_SILENCE_ENABLED] = enabled
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setVibrationEnabled(enabled: Boolean, editedAtMs: Long = System.currentTimeMillis()) {
        writeBackup(context) { putBoolean(BK_VIBRATION_ENABLED, enabled) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.VIBRATION_ENABLED] = enabled
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun setVibrationIntensity(intensity: Float, editedAtMs: Long = System.currentTimeMillis()) {
        val safeValue = normalizeVibrationIntensity(intensity)
        writeBackup(context) { putFloat(BK_VIBRATION_INTENSITY, safeValue) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.VIBRATION_INTENSITY] = safeValue
            prefs.touchPreferencesUpdatedAt(editedAtMs)
        }
    }

    suspend fun toggleFavoriteTrack(videoId: String): Boolean {
        var added = false
        context.musicPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_TRACK_IDS].orEmpty().toMutableSet()
            if (videoId in current) {
                current.remove(videoId)
                added = false
            } else {
                current.add(videoId)
                added = true
            }
            prefs[Keys.FAVORITE_TRACK_IDS] = current
        }
        return added
    }

    suspend fun setFavoriteTrackIds(ids: Set<String>) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.FAVORITE_TRACK_IDS] = ids
        }
    }

    suspend fun recordSearchQuery(query: String) {
        val clean = query.trim().replace(Regex("\\s+"), " ")
        if (clean.length < 2) return
        context.musicPrefsDataStore.edit { prefs ->
            val current = decodeSearchHistory(
                prefs[Keys.SEARCH_HISTORY] ?: backupPrefs(context).getString(BK_SEARCH_HISTORY, null)
            )
            val updated = (listOf(clean) + current.filterNot { it.equals(clean, ignoreCase = true) })
                .take(MAX_SEARCH_HISTORY_ITEMS)
            val encoded = encodeSearchHistory(updated)
            prefs[Keys.SEARCH_HISTORY] = encoded
            writeBackup(context) { putString(BK_SEARCH_HISTORY, encoded) }
        }
    }

    suspend fun removeSearchHistoryItem(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        context.musicPrefsDataStore.edit { prefs ->
            val current = decodeSearchHistory(
                prefs[Keys.SEARCH_HISTORY] ?: backupPrefs(context).getString(BK_SEARCH_HISTORY, null)
            )
            val updated = current.filterNot { it.equals(clean, ignoreCase = true) }
            val encoded = encodeSearchHistory(updated)
            prefs[Keys.SEARCH_HISTORY] = encoded
            writeBackup(context) { putString(BK_SEARCH_HISTORY, encoded) }
        }
    }

    suspend fun clearSearchHistory() {
        val encoded = encodeSearchHistory(emptyList())
        writeBackup(context) { putString(BK_SEARCH_HISTORY, encoded) }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SEARCH_HISTORY] = encoded
        }
    }

    suspend fun applyCloudPreferences(
        cloud: MusicUserPreferences,
        cloudUpdatedAtMs: Long = 0L
    ) {
        val normalizedLanguages = normalizeMusicLanguages(cloud.selectedLanguages)
        val safeQuality = normalizeAudioQuality(cloud.preferredAudioQuality)
        synchronized(keepPlaybackSyncLock) {
            pendingExplicitKeepPlaybackFlag = cloud.keepPlaybackWhenAppClosed
            lastSyncedKeepPlaybackFlag = cloud.keepPlaybackWhenAppClosed
            setKeepPlaybackWhenAppClosedSync(context, cloud.keepPlaybackWhenAppClosed, commit = true)
        }
        writeBackup(context) {
            putString(BK_SEARCH_SOURCE, cloud.searchSource.apiValue)
            putString(BK_SELECTED_LANGUAGES, normalizedLanguages.joinToString(","))
            putInt(BK_AUDIO_QUALITY, safeQuality)
            putString(BK_THEME_MODE, cloud.themeMode.value)
            putString(BK_APP_MODE, cloud.appMode.value)
            putString(BK_NOW_PLAYING_STYLE, cloud.nowPlayingStyle.value)
            putString(BK_APP_ICON_STYLE, cloud.appIconStyle.value)
            putString(BK_LYRICS_STYLE, cloud.lyricsStyle.value)
            putBoolean(BK_ANIMATED_LYRICS_BG, cloud.animatedLyricsBackground)
            putBoolean(BK_PULSE_TO_BEAT, cloud.pulseToTheBeat)
            putBoolean(BK_ENDLESS_QUEUE, cloud.endlessQueue)
            putBoolean(BK_STRICT_PLAYBACK_MATCH, cloud.strictPlaylistMatch)
            putBoolean(BK_KEEP_PLAYBACK, cloud.keepPlaybackWhenAppClosed)
            putString(BK_MAIN_LYRICS_PROVIDER, cloud.mainLyricsProvider.value)
            putBoolean(BK_SKIP_SILENCE, cloud.skipSilenceEnabled)
            putBoolean(BK_VIBRATION_ENABLED, cloud.vibrationEnabled)
            putFloat(BK_VIBRATION_INTENSITY, normalizeVibrationIntensity(cloud.vibrationIntensity))
            if (cloudUpdatedAtMs > 0L) {
                putLong(BK_UPDATED_AT_MS, cloudUpdatedAtMs)
            }
        }
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SEARCH_SOURCE] = cloud.searchSource.apiValue
            prefs[Keys.SELECTED_LANGUAGES] = normalizedLanguages.joinToString(",")
            prefs[Keys.PREFERRED_AUDIO_QUALITY] = safeQuality
            prefs[Keys.THEME_MODE] = cloud.themeMode.value
            prefs[Keys.APP_MODE] = cloud.appMode.value
            prefs[Keys.NOW_PLAYING_STYLE] = cloud.nowPlayingStyle.value
            prefs[Keys.APP_ICON_STYLE] = cloud.appIconStyle.value
            prefs[Keys.LYRICS_STYLE] = cloud.lyricsStyle.value
            prefs[Keys.ANIMATED_LYRICS_BG] = cloud.animatedLyricsBackground
            prefs[Keys.PULSE_TO_BEAT] = cloud.pulseToTheBeat
            prefs[Keys.ENDLESS_QUEUE] = cloud.endlessQueue
            prefs[Keys.STRICT_PLAYLIST_MATCH] = cloud.strictPlaylistMatch
            prefs[Keys.KEEP_PLAYBACK_WHEN_APP_CLOSED] = cloud.keepPlaybackWhenAppClosed
            prefs[Keys.MAIN_LYRICS_PROVIDER] = cloud.mainLyricsProvider.value
            prefs[Keys.SKIP_SILENCE_ENABLED] = cloud.skipSilenceEnabled
            prefs[Keys.VIBRATION_ENABLED] = cloud.vibrationEnabled
            prefs[Keys.VIBRATION_INTENSITY] = normalizeVibrationIntensity(cloud.vibrationIntensity)
            if (cloudUpdatedAtMs > 0L) {
                prefs.touchPreferencesUpdatedAt(cloudUpdatedAtMs)
            }
        }
    }

    suspend fun resetToDefaults() {
        synchronized(keepPlaybackSyncLock) {
            pendingExplicitKeepPlaybackFlag = null
            lastSyncedKeepPlaybackFlag = false
            setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        }
        cachedLocalPreferencesUpdatedAtMs = 0L
        backupSeededFromDataStore = false
        runCatching { backupPrefs(context).edit().clear().commit() }
        context.musicPrefsDataStore.edit { prefs ->
            prefs.clear()
        }
    }

    companion object {
        const val MIN_LIQUID_GLASS_INTENSITY = 0.0f
        const val MAX_LIQUID_GLASS_INTENSITY = 1.5f
        const val DEFAULT_LIQUID_GLASS_INTENSITY = 0.27f

        const val MIN_LIQUID_GLASS_OPACITY = 0.0f
        const val MAX_LIQUID_GLASS_OPACITY = 1.0f
        const val DEFAULT_LIQUID_GLASS_OPACITY = 0.12f

        const val MIN_VIBRATION_INTENSITY = 0.10f
        const val MAX_VIBRATION_INTENSITY = 1.00f
        const val DEFAULT_VIBRATION_INTENSITY = 0.60f

        fun normalizeLiquidGlassIntensity(value: Float): Float {
            if (!value.isFinite()) return DEFAULT_LIQUID_GLASS_INTENSITY
            return value.coerceIn(MIN_LIQUID_GLASS_INTENSITY, MAX_LIQUID_GLASS_INTENSITY)
        }

        fun normalizeLiquidGlassOpacity(value: Float): Float {
            if (!value.isFinite()) return DEFAULT_LIQUID_GLASS_OPACITY
            return value.coerceIn(MIN_LIQUID_GLASS_OPACITY, MAX_LIQUID_GLASS_OPACITY)
        }

        fun normalizeVibrationIntensity(value: Float): Float {
            if (!value.isFinite()) return DEFAULT_VIBRATION_INTENSITY
            return value.coerceIn(MIN_VIBRATION_INTENSITY, MAX_VIBRATION_INTENSITY)
        }

        private const val SERVICE_FLAGS_PREFS = "sd_music_service_flags"
        private const val KEY_KEEP_PLAYBACK_WHEN_APP_CLOSED = "keep_playback_when_app_closed_v2"

        private const val PREFS_BACKUP_NAME = "sd_music_prefs_backup_v1"
        private const val BK_SEARCH_SOURCE = "search_source"
        private const val BK_SELECTED_LANGUAGES = "selected_languages"
        private const val BK_AUDIO_QUALITY = "audio_quality"
        private const val BK_THEME_MODE = "theme_mode"
        private const val BK_APP_MODE = "app_mode"
        private const val BK_NOW_PLAYING_STYLE = "now_playing_style"
        private const val BK_APP_ICON_STYLE = "app_icon_style"
        private const val BK_LYRICS_STYLE = "lyrics_style"
        private const val BK_ANIMATED_LYRICS_BG = "animated_lyrics_bg"
        private const val BK_PULSE_TO_BEAT = "pulse_to_beat"
        private const val BK_ENDLESS_QUEUE = "endless_queue"
        private const val BK_STRICT_PLAYLIST_MATCH = "strict_playlist_match"
        private const val BK_STRICT_PLAYBACK_MATCH = BK_STRICT_PLAYLIST_MATCH
        private const val BK_KEEP_PLAYBACK = "keep_playback"
        private const val BK_MAIN_LYRICS_PROVIDER = "main_lyrics_provider"
        private const val BK_LIQUID_GLASS_INTENSITY = "liquid_glass_intensity"
        private const val BK_LIQUID_GLASS_OPACITY = "liquid_glass_opacity"
        private const val BK_AUTO_SAVE_ENABLED = "auto_save_enabled"
        private const val BK_AUTO_SAVE_MODE = "auto_save_mode"
        private const val BK_SKIP_SILENCE = "skip_silence"
        private const val BK_VIBRATION_ENABLED = "vibration_enabled"
        private const val BK_VIBRATION_INTENSITY = "vibration_intensity"
        private const val BK_SEARCH_HISTORY = "search_history"
        private const val BK_UPDATED_AT_MS = "updated_at_ms"
        const val MAX_SEARCH_HISTORY_ITEMS = 20

        internal fun encodeSearchHistory(items: List<String>): String {
            val arr = JSONArray()
            items.forEach { q ->
                val clean = q.trim()
                if (clean.isNotEmpty()) arr.put(clean)
            }
            return arr.toString()
        }

        internal fun decodeSearchHistory(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                val seen = HashSet<String>()
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optString(i).trim()
                        if (item.isNotEmpty() && seen.add(item.lowercase())) {
                            add(item)
                            if (size >= MAX_SEARCH_HISTORY_ITEMS) break
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

        @Volatile
        private var appContextForBackup: Context? = null

        fun registerAppContext(context: Context) {
            appContextForBackup = context.applicationContext
        }

        private fun backupPrefs(context: Context) =
            context.applicationContext.getSharedPreferences(PREFS_BACKUP_NAME, Context.MODE_PRIVATE)

        private fun writeBackup(
            context: Context,
            block: android.content.SharedPreferences.Editor.() -> Unit
        ) {
            runCatching {
                backupPrefs(context).edit().apply(block).commit()
            }
        }

        private fun seedBackupIfMissing(context: Context, mapped: MusicUserPreferences) {
            runCatching {
                val backup = backupPrefs(context)
                if (backup.all.isNotEmpty()) return@runCatching
                val defaults = MusicUserPreferences()
                if (mapped.sameSettingsAs(defaults) &&
                    mapped.liquidGlassIntensity == defaults.liquidGlassIntensity &&
                    mapped.liquidGlassOpacity == defaults.liquidGlassOpacity &&
                    mapped.autoSaveSongsEnabled == defaults.autoSaveSongsEnabled &&
                    mapped.autoSaveSongsMode == defaults.autoSaveSongsMode
                ) {
                    return@runCatching
                }
                backup.edit()
                    .putString(BK_SEARCH_SOURCE, mapped.searchSource.apiValue)
                    .putString(BK_SELECTED_LANGUAGES, normalizeMusicLanguages(mapped.selectedLanguages).joinToString(","))
                    .putInt(BK_AUDIO_QUALITY, normalizeAudioQuality(mapped.preferredAudioQuality))
                    .putString(BK_THEME_MODE, mapped.themeMode.value)
                    .putString(BK_APP_MODE, mapped.appMode.value)
                    .putString(BK_NOW_PLAYING_STYLE, mapped.nowPlayingStyle.value)
                    .putString(BK_APP_ICON_STYLE, mapped.appIconStyle.value)
                    .putString(BK_LYRICS_STYLE, mapped.lyricsStyle.value)
                    .putBoolean(BK_ANIMATED_LYRICS_BG, mapped.animatedLyricsBackground)
                    .putBoolean(BK_PULSE_TO_BEAT, mapped.pulseToTheBeat)
                    .putBoolean(BK_ENDLESS_QUEUE, mapped.endlessQueue)
                    .putBoolean(BK_STRICT_PLAYLIST_MATCH, mapped.strictPlaylistMatch)
                    .putBoolean(BK_KEEP_PLAYBACK, mapped.keepPlaybackWhenAppClosed)
                    .putString(BK_MAIN_LYRICS_PROVIDER, mapped.mainLyricsProvider.value)
                    .putFloat(BK_LIQUID_GLASS_INTENSITY, normalizeLiquidGlassIntensity(mapped.liquidGlassIntensity))
                    .putFloat(BK_LIQUID_GLASS_OPACITY, normalizeLiquidGlassOpacity(mapped.liquidGlassOpacity))
                    .putBoolean(BK_AUTO_SAVE_ENABLED, mapped.autoSaveSongsEnabled)
                    .putString(BK_AUTO_SAVE_MODE, mapped.autoSaveSongsMode.value)
                    .putBoolean(BK_SKIP_SILENCE, mapped.skipSilenceEnabled)
                    .putBoolean(BK_VIBRATION_ENABLED, mapped.vibrationEnabled)
                    .putFloat(BK_VIBRATION_INTENSITY, normalizeVibrationIntensity(mapped.vibrationIntensity))
                    .commit()
            }
        }

        internal fun restoreBackupPreferencesOrEmpty(): Preferences {
            val ctx = appContextForBackup ?: return emptyPreferences()
            val backup = runCatching { backupPrefs(ctx) }.getOrNull() ?: return emptyPreferences()
            if (backup.all.isEmpty()) return emptyPreferences()
            val restored = mutablePreferencesOf()
            backup.getString(BK_SEARCH_SOURCE, null)?.let { restored[Keys.SEARCH_SOURCE] = it }
            backup.getString(BK_SELECTED_LANGUAGES, null)?.let { restored[Keys.SELECTED_LANGUAGES] = it }
            if (backup.contains(BK_AUDIO_QUALITY)) restored[Keys.PREFERRED_AUDIO_QUALITY] = backup.getInt(BK_AUDIO_QUALITY, 64)
            backup.getString(BK_THEME_MODE, null)?.let { restored[Keys.THEME_MODE] = it }
            backup.getString(BK_APP_MODE, null)?.let { restored[Keys.APP_MODE] = it }
            backup.getString(BK_NOW_PLAYING_STYLE, null)?.let { restored[Keys.NOW_PLAYING_STYLE] = it }
            backup.getString(BK_APP_ICON_STYLE, null)?.let { restored[Keys.APP_ICON_STYLE] = it }
            backup.getString(BK_LYRICS_STYLE, null)?.let { restored[Keys.LYRICS_STYLE] = it }
            if (backup.contains(BK_ANIMATED_LYRICS_BG)) restored[Keys.ANIMATED_LYRICS_BG] = backup.getBoolean(BK_ANIMATED_LYRICS_BG, true)
            if (backup.contains(BK_PULSE_TO_BEAT)) restored[Keys.PULSE_TO_BEAT] = backup.getBoolean(BK_PULSE_TO_BEAT, false)
            if (backup.contains(BK_ENDLESS_QUEUE)) restored[Keys.ENDLESS_QUEUE] = backup.getBoolean(BK_ENDLESS_QUEUE, true)
            if (backup.contains(BK_STRICT_PLAYLIST_MATCH)) restored[Keys.STRICT_PLAYLIST_MATCH] = backup.getBoolean(BK_STRICT_PLAYLIST_MATCH, true)
            if (backup.contains(BK_KEEP_PLAYBACK)) restored[Keys.KEEP_PLAYBACK_WHEN_APP_CLOSED] = backup.getBoolean(BK_KEEP_PLAYBACK, false)
            backup.getString(BK_MAIN_LYRICS_PROVIDER, null)?.let { restored[Keys.MAIN_LYRICS_PROVIDER] = it }
            if (backup.contains(BK_LIQUID_GLASS_INTENSITY)) {
                restored[Keys.LIQUID_GLASS_INTENSITY] = normalizeLiquidGlassIntensity(
                    backup.getFloat(BK_LIQUID_GLASS_INTENSITY, DEFAULT_LIQUID_GLASS_INTENSITY)
                )
            }
            if (backup.contains(BK_LIQUID_GLASS_OPACITY)) {
                restored[Keys.LIQUID_GLASS_OPACITY] = normalizeLiquidGlassOpacity(
                    backup.getFloat(BK_LIQUID_GLASS_OPACITY, DEFAULT_LIQUID_GLASS_OPACITY)
                )
            }
            if (backup.contains(BK_AUTO_SAVE_ENABLED)) restored[Keys.AUTO_SAVE_SONGS_ENABLED] = backup.getBoolean(BK_AUTO_SAVE_ENABLED, false)
            backup.getString(BK_AUTO_SAVE_MODE, null)?.let { restored[Keys.AUTO_SAVE_SONGS_MODE] = it }
            if (backup.contains(BK_SKIP_SILENCE)) restored[Keys.SKIP_SILENCE_ENABLED] = backup.getBoolean(BK_SKIP_SILENCE, false)
            if (backup.contains(BK_VIBRATION_ENABLED)) restored[Keys.VIBRATION_ENABLED] = backup.getBoolean(BK_VIBRATION_ENABLED, true)
            if (backup.contains(BK_VIBRATION_INTENSITY)) {
                restored[Keys.VIBRATION_INTENSITY] = normalizeVibrationIntensity(
                    backup.getFloat(BK_VIBRATION_INTENSITY, DEFAULT_VIBRATION_INTENSITY)
                )
            }
            backup.getString(BK_SEARCH_HISTORY, null)?.let { restored[Keys.SEARCH_HISTORY] = it }
            if (backup.contains(BK_UPDATED_AT_MS)) restored[Keys.PREFS_UPDATED_AT_MS] = backup.getLong(BK_UPDATED_AT_MS, 0L)
            return restored
        }

        fun readBackedUpAppIconStyle(context: Context): AppIconStyle? = runCatching {
            val raw = backupPrefs(context).getString(BK_APP_ICON_STYLE, null) ?: return@runCatching null
            AppIconStyle.fromValue(raw)
        }.getOrNull()

        fun isKeepPlaybackWhenAppClosedSync(context: Context): Boolean {
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(SERVICE_FLAGS_PREFS, Context.MODE_PRIVATE)
            when (val raw = prefs.all[KEY_KEEP_PLAYBACK_WHEN_APP_CLOSED]) {
                is Boolean -> return raw
                is String -> {
                    val decoded = LocalDataCipher.decryptOrLegacyPlaintext(raw)?.toBooleanStrictOrNull()
                    if (decoded != null) return decoded
                }
            }
            // If the mirrored SharedPreferences entry is missing or undecryptable (e.g., after
            // Keystore key invalidation or upgrade), consult the authoritative DataStore value
            // and repair the mirror so Recents removal respects the user's enabled toggle.
            val fallback = runCatching {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(300L) {
                        appCtx.musicPrefsDataStore.data.first()[Keys.KEEP_PLAYBACK_WHEN_APP_CLOSED]
                    }
                }
            }.getOrNull() ?: false
            if (fallback || prefs.contains(KEY_KEEP_PLAYBACK_WHEN_APP_CLOSED)) {
                setKeepPlaybackWhenAppClosedSync(appCtx, fallback, commit = true)
            }
            return fallback
        }

        fun setKeepPlaybackWhenAppClosedSync(
            context: Context,
            enabled: Boolean,
            commit: Boolean = true
        ) {
            runCatching {
                val encrypted = LocalDataCipher.encrypt(enabled.toString())
                val editor = context.applicationContext
                    .getSharedPreferences(SERVICE_FLAGS_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_KEEP_PLAYBACK_WHEN_APP_CLOSED, encrypted)
                if (commit) {
                    editor.commit()
                } else {
                    editor.apply()
                }
            }
        }
    }
}
