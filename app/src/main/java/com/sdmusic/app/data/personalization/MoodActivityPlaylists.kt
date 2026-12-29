package com.sdmusic.app.data.personalization

import androidx.compose.runtime.Immutable

/**
 * Defines a curated Mood or Activity playlist descriptor. Clicking a playlist card
 * fetches live, matching tracks from the configured music source (respecting user
 * languages and strict playlist matching) rather than using hardcoded mock songs.
 */
@Immutable
data class CuratedMoodPlaylist(
    val id: String,
    val title: String,
    val subtitle: String,
    val moodKey: String,
    val queryKeywords: String,
    val gradientStartHex: Long,
    val gradientEndHex: Long,
    val iconKey: String
) {
    fun buildQuery(selectedLanguages: List<String>, refreshCycle: Int = 0): String {
        val leadLang = selectedLanguages
            .map { it.trim().lowercase() }
            .firstOrNull { it.isNotEmpty() && it != "all" }
            ?.replaceFirstChar { it.uppercase() }
            .orEmpty()
        val modifiers = listOf("mix", "playlist", "hits", "best songs")
        val suffix = modifiers[refreshCycle.mod(modifiers.size)]
        return if (leadLang.isNotEmpty()) {
            "$leadLang $queryKeywords $suffix".trim()
        } else {
            "$queryKeywords $suffix".trim()
        }
    }
}

object MoodActivityPlaylists {
    val ALL: List<CuratedMoodPlaylist> = listOf(
        CuratedMoodPlaylist(
            id = "curated_workout",
            title = "Workout & Gym",
            subtitle = "High-energy beats to push harder",
            moodKey = "work-out",
            queryKeywords = "workout gym energetic",
            gradientStartHex = 0xFFFF512F,
            gradientEndHex = 0xFFDD2476,
            iconKey = "fitness"
        ),
        CuratedMoodPlaylist(
            id = "curated_focus",
            title = "Focus & Study",
            subtitle = "Calm instrumentals & deep flow",
            moodKey = "focus",
            queryKeywords = "study focus instrumental",
            gradientStartHex = 0xFF00B4DB,
            gradientEndHex = 0xFF0083B0,
            iconKey = "focus"
        ),
        CuratedMoodPlaylist(
            id = "curated_late_night",
            title = "Late Night Drive",
            subtitle = "Smooth nocturnal vibes & bass",
            moodKey = "relax",
            queryKeywords = "late night drive vibe",
            gradientStartHex = 0xFF2C3E50,
            gradientEndHex = 0xFF4CA1AF,
            iconKey = "night"
        ),
        CuratedMoodPlaylist(
            id = "curated_chill_lofi",
            title = "Chill & Lo-Fi",
            subtitle = "Slowed, acoustic & stress-free",
            moodKey = "relax",
            queryKeywords = "lofi chill acoustic",
            gradientStartHex = 0xFF667EEA,
            gradientEndHex = 0xFF764BA2,
            iconKey = "headphones"
        ),
        CuratedMoodPlaylist(
            id = "curated_party",
            title = "Party Starters",
            subtitle = "Club anthems & dance floor hits",
            moodKey = "party",
            queryKeywords = "party dance club",
            gradientStartHex = 0xFFF7971E,
            gradientEndHex = 0xFFFFD200,
            iconKey = "party"
        ),
        CuratedMoodPlaylist(
            id = "curated_morning",
            title = "Morning Boost",
            subtitle = "Feel-good tracks to start fresh",
            moodKey = "feel-good",
            queryKeywords = "morning feel good happy",
            gradientStartHex = 0xFF11998E,
            gradientEndHex = 0xFF38EF7D,
            iconKey = "sunny"
        ),
        CuratedMoodPlaylist(
            id = "curated_romantic",
            title = "Romantic Mood",
            subtitle = "Warm love ballads & soulful melodies",
            moodKey = "romance",
            queryKeywords = "romantic love",
            gradientStartHex = 0xFFEC008C,
            gradientEndHex = 0xFFFC6767,
            iconKey = "favorite"
        ),
        CuratedMoodPlaylist(
            id = "curated_rainy_day",
            title = "Rainy Day",
            subtitle = "Soulful & nostalgic comfort songs",
            moodKey = "relax",
            queryKeywords = "sad soulful rainy day",
            gradientStartHex = 0xFF3A7BD5,
            gradientEndHex = 0xFF3A6073,
            iconKey = "rain"
        )
    )
}
