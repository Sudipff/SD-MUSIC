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
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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
import java.io.IOException

private val Context.musicPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sd_music_preferences_v1",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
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
    val strictPlaylistMatch: Boolean = false,
    val keepPlaybackWhenAppClosed: Boolean = false,
    val mainLyricsProvider: LyricsProviderPreference = LyricsProviderPreference.AUTO,
    val liquidGlassIntensity: Float = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY,
    val liquidGlassOpacity: Float = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY,
    val autoSaveSongsEnabled: Boolean = false,
    val autoSaveSongsMode: AutoSaveSongsMode = AutoSaveSongsMode.WHEN_FULLY_CACHED,
    val skipSilenceEnabled: Boolean = false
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
            skipSilenceEnabled == other.skipSilenceEnabled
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
    }

    @Volatile
    private var lastSyncedKeepPlaybackFlag: Boolean? = null

    val preferencesFlow: Flow<MusicUserPreferences> = context.musicPrefsDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs ->
            val source = MusicSearchSource.fromValue(prefs[Keys.SEARCH_SOURCE])
            val rawLangs = prefs[Keys.SELECTED_LANGUAGES]
            val languages = if (rawLangs == null) {
                DEFAULT_MUSIC_LANGUAGES
            } else {
                normalizeMusicLanguages(rawLangs.split(","))
            }
            val quality = normalizeAudioQuality(prefs[Keys.PREFERRED_AUDIO_QUALITY] ?: 64)
            val theme = prefs[Keys.THEME_MODE]?.let { AppThemeMode.fromValue(it) } ?: AppThemeMode.DARK
            val appMode = AppMode.fromValue(prefs[Keys.APP_MODE])
            val favorites = prefs[Keys.FAVORITE_TRACK_IDS].orEmpty()
            val keepPlayback = prefs[Keys.KEEP_PLAYBACK_WHEN_APP_CLOSED] ?: false

            MusicUserPreferences(
                searchSource = source,
                selectedLanguages = languages,
                preferredAudioQuality = quality,
                themeMode = theme,
                appMode = appMode,
                favoriteTrackIds = favorites,
                nowPlayingStyle = NowPlayingStyle.fromValue(prefs[Keys.NOW_PLAYING_STYLE]),
                appIconStyle = AppIconStyle.fromValue(prefs[Keys.APP_ICON_STYLE]),
                lyricsStyle = LyricsStyle.fromValue(prefs[Keys.LYRICS_STYLE]),
                animatedLyricsBackground = prefs[Keys.ANIMATED_LYRICS_BG] ?: true,
                pulseToTheBeat = prefs[Keys.PULSE_TO_BEAT] ?: false,
                endlessQueue = prefs[Keys.ENDLESS_QUEUE] ?: true,
                strictPlaylistMatch = prefs[Keys.STRICT_PLAYLIST_MATCH] ?: false,
                keepPlaybackWhenAppClosed = keepPlayback,
                mainLyricsProvider = LyricsProviderPreference.fromValue(prefs[Keys.MAIN_LYRICS_PROVIDER]),
                liquidGlassIntensity = normalizeLiquidGlassIntensity(
                    prefs[Keys.LIQUID_GLASS_INTENSITY] ?: DEFAULT_LIQUID_GLASS_INTENSITY
                ),
                liquidGlassOpacity = normalizeLiquidGlassOpacity(
                    prefs[Keys.LIQUID_GLASS_OPACITY] ?: DEFAULT_LIQUID_GLASS_OPACITY
                ),
                autoSaveSongsEnabled = prefs[Keys.AUTO_SAVE_SONGS_ENABLED] ?: false,
                autoSaveSongsMode = AutoSaveSongsMode.fromValue(prefs[Keys.AUTO_SAVE_SONGS_MODE]),
                skipSilenceEnabled = prefs[Keys.SKIP_SILENCE_ENABLED] ?: false
            )
        }
        .distinctUntilChanged()
        .onEach { mapped ->
            if (lastSyncedKeepPlaybackFlag != mapped.keepPlaybackWhenAppClosed) {
                lastSyncedKeepPlaybackFlag = mapped.keepPlaybackWhenAppClosed
                setKeepPlaybackWhenAppClosedSync(context, mapped.keepPlaybackWhenAppClosed, commit = false)
            }
        }
        .flowOn(Dispatchers.Default)

    suspend fun setSearchSource(source: MusicSearchSource) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SEARCH_SOURCE] = source.apiValue
        }
    }

    suspend fun setSelectedLanguages(languages: List<String>) {
        val normalized = normalizeMusicLanguages(languages)
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SELECTED_LANGUAGES] = normalized.joinToString(",")
        }
    }

    suspend fun toggleLanguage(langId: String): List<String> {
        val cleanId = langId.trim().lowercase()
        var updated: List<String> = emptyList()
        context.musicPrefsDataStore.edit { prefs ->
            val rawCurrent = prefs[Keys.SELECTED_LANGUAGES]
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
            prefs[Keys.SELECTED_LANGUAGES] = next.joinToString(",")
        }
        return updated
    }

    suspend fun setPreferredAudioQuality(kbps: Int) {
        val safeQuality = normalizeAudioQuality(kbps)
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_AUDIO_QUALITY] = safeQuality
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.value
        }
    }

    suspend fun setAppMode(mode: AppMode) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.APP_MODE] = mode.value
        }
    }

    suspend fun setNowPlayingStyle(style: NowPlayingStyle) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.NOW_PLAYING_STYLE] = style.value
        }
    }

    suspend fun setAppIconStyle(style: AppIconStyle) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.APP_ICON_STYLE] = style.value
        }
    }

    suspend fun setLyricsStyle(style: LyricsStyle) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.LYRICS_STYLE] = style.value
        }
    }

    suspend fun setAnimatedLyricsBackground(enabled: Boolean) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.ANIMATED_LYRICS_BG] = enabled
        }
    }

    suspend fun setPulseToTheBeat(enabled: Boolean) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.PULSE_TO_BEAT] = enabled
        }
    }

    suspend fun setEndlessQueue(enabled: Boolean) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.ENDLESS_QUEUE] = enabled
        }
    }

    suspend fun setStrictPlaylistMatch(enabled: Boolean) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.STRICT_PLAYLIST_MATCH] = enabled
        }
    }

    suspend fun setKeepPlaybackWhenAppClosed(enabled: Boolean) {
        lastSyncedKeepPlaybackFlag = enabled
        setKeepPlaybackWhenAppClosedSync(context, enabled, commit = true)
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.KEEP_PLAYBACK_WHEN_APP_CLOSED] = enabled
        }
    }

    suspend fun setMainLyricsProvider(provider: LyricsProviderPreference) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.MAIN_LYRICS_PROVIDER] = provider.value
        }
    }

    suspend fun setLiquidGlassIntensity(intensity: Float) {
        val safeValue = normalizeLiquidGlassIntensity(intensity)
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.LIQUID_GLASS_INTENSITY] = safeValue
        }
    }

    suspend fun setLiquidGlassOpacity(opacity: Float) {
        val safeValue = normalizeLiquidGlassOpacity(opacity)
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.LIQUID_GLASS_OPACITY] = safeValue
        }
    }

    suspend fun setAutoSaveSongsEnabled(enabled: Boolean) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_SAVE_SONGS_ENABLED] = enabled
        }
    }

    suspend fun setAutoSaveSongsMode(mode: AutoSaveSongsMode) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_SAVE_SONGS_MODE] = mode.value
        }
    }

    suspend fun setSkipSilenceEnabled(enabled: Boolean) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SKIP_SILENCE_ENABLED] = enabled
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

    suspend fun applyCloudPreferences(cloud: MusicUserPreferences) {
        val normalizedLanguages = normalizeMusicLanguages(cloud.selectedLanguages)
        val safeQuality = normalizeAudioQuality(cloud.preferredAudioQuality)
        lastSyncedKeepPlaybackFlag = cloud.keepPlaybackWhenAppClosed
        setKeepPlaybackWhenAppClosedSync(context, cloud.keepPlaybackWhenAppClosed, commit = true)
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
        }
    }

    suspend fun resetToDefaults() {
        lastSyncedKeepPlaybackFlag = false
        setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        context.musicPrefsDataStore.edit { prefs ->
            prefs.clear()
        }
    }

    companion object {
        const val MIN_LIQUID_GLASS_INTENSITY = 0.0f
        const val MAX_LIQUID_GLASS_INTENSITY = 1.5f
        const val DEFAULT_LIQUID_GLASS_INTENSITY = 1.35f

        const val MIN_LIQUID_GLASS_OPACITY = 0.0f
        const val MAX_LIQUID_GLASS_OPACITY = 1.0f
        const val DEFAULT_LIQUID_GLASS_OPACITY = 0.32f

        fun normalizeLiquidGlassIntensity(value: Float): Float {
            if (!value.isFinite()) return DEFAULT_LIQUID_GLASS_INTENSITY
            return value.coerceIn(MIN_LIQUID_GLASS_INTENSITY, MAX_LIQUID_GLASS_INTENSITY)
        }

        fun normalizeLiquidGlassOpacity(value: Float): Float {
            if (!value.isFinite()) return DEFAULT_LIQUID_GLASS_OPACITY
            return value.coerceIn(MIN_LIQUID_GLASS_OPACITY, MAX_LIQUID_GLASS_OPACITY)
        }

        private const val SERVICE_FLAGS_PREFS = "sd_music_service_flags"
        private const val KEY_KEEP_PLAYBACK_WHEN_APP_CLOSED = "keep_playback_when_app_closed_v2"

        fun isKeepPlaybackWhenAppClosedSync(context: Context): Boolean {
            return context.getSharedPreferences(SERVICE_FLAGS_PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_KEEP_PLAYBACK_WHEN_APP_CLOSED, false)
        }

        fun setKeepPlaybackWhenAppClosedSync(
            context: Context,
            enabled: Boolean,
            commit: Boolean = true
        ) {
            val editor = context.getSharedPreferences(SERVICE_FLAGS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_KEEP_PLAYBACK_WHEN_APP_CLOSED, enabled)
            if (commit) {
                editor.commit()
            } else {
                editor.apply()
            }
        }
    }
}
