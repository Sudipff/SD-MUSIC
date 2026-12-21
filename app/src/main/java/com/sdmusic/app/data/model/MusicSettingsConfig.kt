package com.sdmusic.app.data.model

enum class AppMode(val value: String, val label: String) {
    FULL("full", "Full App Mode"),
    MUSIC("music", "Music Player Mode");

    companion object {
        fun fromValue(raw: String?): AppMode =
            if (raw.equals("full", ignoreCase = true)) FULL else MUSIC
    }
}

fun getAppModeLabel(mode: AppMode): String = mode.label

val AUDIO_QUALITY_KBPS_OPTIONS: List<Int> = listOf(64, 96, 128, 160, 192, 256, 320)

fun normalizeAudioQuality(kbps: Int): Int =
    if (kbps in AUDIO_QUALITY_KBPS_OPTIONS) kbps else 64

fun formatAudioQualityLabel(kbps: Int): String =
    if (kbps == 64) "64 kbps (Default)" else "$kbps kbps"

val DEFAULT_MUSIC_LANGUAGES: List<String> = listOf("bengali", "hindi", "punjabi")

private val VALID_MUSIC_LANGUAGE_IDS: Set<String> =
    MUSIC_LANGUAGE_OPTIONS.map { it.id }.toSet()

fun normalizeMusicLanguages(languages: List<String>): List<String> =
    languages
        .map { it.trim().lowercase() }
        .filter { it in VALID_MUSIC_LANGUAGE_IDS }
        .distinct()
        .take(8)
