package com.sdmusic.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.sdmusic.app.ui.components.RouteSkeletonLoader
import com.sdmusic.app.ui.components.RouteSkeletonSpec
import com.sdmusic.app.ui.components.SkeletonRouteKey
import com.sdmusic.app.ui.components.toSkeletonRouteKey
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RouteSkeletonLoaderTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun musicScreenRoutes_mapToDedicatedSkeletonKeys() {
        assertEquals(SkeletonRouteKey.HOME, MusicScreen.Home.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.HOME, MusicScreen.Gaana.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.MIX, MusicScreen.Mix.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.ANALYTICS, MusicScreen.Analytics.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.LIBRARY, MusicScreen.Library.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.SEARCH, MusicScreen.Search.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.NOW_PLAYING, MusicScreen.NowPlaying.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.ALBUM, MusicScreen.Album("alb_1").toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.ARTIST, MusicScreen.Artist("art_1").toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.PLAYLIST, MusicScreen.Playlist("pl_1").toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.SETTINGS, MusicScreen.Settings.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.LISTEN_TOGETHER, MusicScreen.ListenTogether.toSkeletonRouteKey())
        assertEquals(SkeletonRouteKey.NOTIFICATIONS, MusicScreen.Notifications.toSkeletonRouteKey())
    }

    @Test
    fun routeSkeletonLoader_rendersCustomLayoutForEveryRoute() {
        val expectedTags = listOf(
            SkeletonRouteKey.HOME to "home_shimmer_skeleton",
            SkeletonRouteKey.MIX to "mix_shimmer_skeleton",
            SkeletonRouteKey.ANALYTICS to "analytics_shimmer_skeleton",
            SkeletonRouteKey.LIBRARY to "library_shimmer_skeleton",
            SkeletonRouteKey.SEARCH to "search_shimmer_skeleton",
            SkeletonRouteKey.NOW_PLAYING to "now_playing_shimmer_skeleton",
            SkeletonRouteKey.ALBUM to "album_shimmer_skeleton",
            SkeletonRouteKey.ARTIST to "artist_shimmer_skeleton",
            SkeletonRouteKey.PLAYLIST to "playlist_shimmer_skeleton",
            SkeletonRouteKey.SETTINGS to "settings_shimmer_skeleton",
            SkeletonRouteKey.LISTEN_TOGETHER to "listen_together_shimmer_skeleton",
            SkeletonRouteKey.NOTIFICATIONS to "notifications_shimmer_skeleton"
        )

        var activeRoute by mutableStateOf(SkeletonRouteKey.HOME)
        composeRule.setContent {
            SdMusicTheme {
                RouteSkeletonLoader(
                    route = activeRoute,
                    spec = RouteSkeletonSpec(route = activeRoute)
                )
            }
        }

        expectedTags.forEach { (route, tag) ->
            activeRoute = route
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(tag).assertIsDisplayed()
        }
    }
}
