package com.sdmusic.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.data.model.MUSIC_LANGUAGE_OPTIONS
import com.sdmusic.app.data.model.MusicSearchSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.musicPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sd_music_preferences_v1"
)

data class MusicUserPreferences(
    val searchSource: MusicSearchSource = MusicSearchSource.YTMUSIC,
    val selectedLanguages: List<String> = emptyList(),
    val preferredAudioQuality: Int = 64,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM
)

class MusicPreferencesRepository(private val context: Context) {

    private object Keys {
        val SEARCH_SOURCE = stringPreferencesKey("music_search_source_v1")
        val SELECTED_LANGUAGES = stringPreferencesKey("music_languages_v1")
        val PREFERRED_AUDIO_QUALITY = intPreferencesKey("preferred_audio_quality_v1")
        val THEME_MODE = stringPreferencesKey("theme_mode_v1")
    }

    private val validLanguageIds = MUSIC_LANGUAGE_OPTIONS.map { it.id }.toSet()
    private val validQualities = setOf(64, 96, 160, 256, 320)

    val preferencesFlow: Flow<MusicUserPreferences> = context.musicPrefsDataStore.data.map { prefs ->
        val source = MusicSearchSource.fromValue(prefs[Keys.SEARCH_SOURCE])
        val rawLangs = prefs[Keys.SELECTED_LANGUAGES].orEmpty()
        val languages = rawLangs
            .split(",")
            .map { it.trim().lowercase() }
            .filter { it in validLanguageIds }
            .distinct()
            .take(8)
        val rawQuality = prefs[Keys.PREFERRED_AUDIO_QUALITY] ?: 64
        val quality = if (rawQuality in validQualities) rawQuality else 64
        val theme = AppThemeMode.fromValue(prefs[Keys.THEME_MODE])

        MusicUserPreferences(
            searchSource = source,
            selectedLanguages = languages,
            preferredAudioQuality = quality,
            themeMode = theme
        )
    }

    suspend fun setSearchSource(source: MusicSearchSource) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SEARCH_SOURCE] = source.apiValue
        }
    }

    suspend fun setSelectedLanguages(languages: List<String>) {
        val normalized = languages
            .map { it.trim().lowercase() }
            .filter { it in validLanguageIds }
            .distinct()
            .take(8)
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.SELECTED_LANGUAGES] = normalized.joinToString(",")
        }
    }

    suspend fun setPreferredAudioQuality(kbps: Int) {
        val safeQuality = if (kbps in validQualities) kbps else 64
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_AUDIO_QUALITY] = safeQuality
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.musicPrefsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.value
        }
    }
}
