package com.sdmusic.app.data.prefs

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sdmusic.app.data.model.AppMode
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.data.model.MusicSearchSource
import com.sdmusic.app.data.model.normalizeAudioQuality
import com.sdmusic.app.data.model.normalizeMusicLanguages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.musicPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sd_music_preferences_v1",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

@Immutable
data class MusicUserPreferences(
    val searchSource: MusicSearchSource = MusicSearchSource.YTMUSIC,
    val selectedLanguages: List<String> = emptyList(),
    val preferredAudioQuality: Int = 64,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val appMode: AppMode = AppMode.MUSIC,
    val favoriteTrackIds: Set<String> = emptySet()
)

class MusicPreferencesRepository(private val context: Context) {

    private object Keys {
        val SEARCH_SOURCE = stringPreferencesKey("music_search_source_v1")
        val SELECTED_LANGUAGES = stringPreferencesKey("music_languages_v1")
        val PREFERRED_AUDIO_QUALITY = intPreferencesKey("preferred_audio_quality_v1")
        val THEME_MODE = stringPreferencesKey("theme_mode_v1")
        val APP_MODE = stringPreferencesKey("app_mode_v1")
        val FAVORITE_TRACK_IDS = stringSetPreferencesKey("favorite_track_ids_v1")
    }

    val preferencesFlow: Flow<MusicUserPreferences> = context.musicPrefsDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs ->
            val source = MusicSearchSource.fromValue(prefs[Keys.SEARCH_SOURCE])
            val rawLangs = prefs[Keys.SELECTED_LANGUAGES].orEmpty()
            val languages = normalizeMusicLanguages(rawLangs.split(","))
            val quality = normalizeAudioQuality(prefs[Keys.PREFERRED_AUDIO_QUALITY] ?: 64)
            val theme = AppThemeMode.fromValue(prefs[Keys.THEME_MODE])
            val appMode = AppMode.fromValue(prefs[Keys.APP_MODE])
            val favorites = prefs[Keys.FAVORITE_TRACK_IDS].orEmpty()

            MusicUserPreferences(
                searchSource = source,
                selectedLanguages = languages,
                preferredAudioQuality = quality,
                themeMode = theme,
                appMode = appMode,
                favoriteTrackIds = favorites
            )
        }
        .distinctUntilChanged()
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
}
