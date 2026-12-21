package com.sdmusic.app

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.buildArtworkCandidateUrls
import com.sdmusic.app.ui.components.normalizeArtworkUrl
import com.sdmusic.app.ui.components.upgradeArtworkUrl
import com.sdmusic.app.ui.theme.SdMusicTheme
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class HomePosterReliabilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun extractBestThumbnailUrl_handlesHttpsNormalizationAndNestedRenderers() {
        val collage = JSONObject().apply {
            put(
                "collageThumbnailRenderer",
                JSONObject().put(
                    "thumbnails",
                    JSONArray()
                        .put(JSONObject().put("url", "http://lh3.googleusercontent.com/small=w60-h60").put("width", 60).put("height", 60))
                        .put(JSONObject().put("url", "//lh3.googleusercontent.com/big=w544-h544").put("width", 544).put("height", 544))
                )
            )
        }
        assertEquals(
            "https://lh3.googleusercontent.com/big=w544-h544",
            MusicApiClient.extractBestThumbnailUrl(collage)
        )

        val playlistArrayContainer = JSONArray().apply {
            put(
                JSONObject().put(
                    "thumbnails",
                    JSONArray()
                        .put(JSONObject().put("url", "http://i.ytimg.com/vi/abc12345678/default.jpg").put("width", 120).put("height", 90))
                        .put(JSONObject().put("url", "https://i.ytimg.com/vi/abc12345678/hq720.jpg").put("width", 1280).put("height", 720))
                )
            )
        }
        assertEquals(
            "https://i.ytimg.com/vi/abc12345678/hq720.jpg",
            MusicApiClient.extractBestThumbnailUrl(playlistArrayContainer)
        )

        assertEquals(
            "https://i.ytimg.com/vi/xyz98765432/hqdefault.jpg",
            MusicApiClient.extractBestThumbnailUrl(null, fallbackVideoId = "xyz98765432")
        )
    }

    @Test
    fun buildArtworkCandidateUrls_preservesAspectRatioAndProvidesOrderedFallbacks() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w544-h544-l90-rj",
            upgradeArtworkUrl("http://lh3.googleusercontent.com/abc=w120-h120-l90-rj", 360)
        )
        assertEquals(
            "https://lh3.googleusercontent.com/wide=w967-h544",
            upgradeArtworkUrl("https://lh3.googleusercontent.com/wide=w480-h270", 360)
        )

        val googleCandidates = buildArtworkCandidateUrls(
            url = "http://lh3.googleusercontent.com/signed=w120-h120-l90-rj",
            fallbackUrl = "https://i.ytimg.com/vi/vid12345678/hqdefault.jpg",
            targetSizePx = 360
        )
        assertEquals(
            listOf(
                "https://lh3.googleusercontent.com/signed=w544-h544-l90-rj",
                "https://lh3.googleusercontent.com/signed=w120-h120-l90-rj",
                "https://i.ytimg.com/vi/vid12345678/hq720.jpg",
                "https://i.ytimg.com/vi/vid12345678/mqdefault.jpg",
                "https://i.ytimg.com/vi/vid12345678/hqdefault.jpg"
            ),
            googleCandidates
        )

        assertEquals(
            "https://yt3.ggpht.com/avatar=s96-c",
            normalizeArtworkUrl("//yt3.ggpht.com/avatar=s96-c")
        )
    }

    @Test
    fun artworkImage_fallsBackToOriginalUrlWhenUpgradedUrlFails() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val requestedUrls = CopyOnWriteArrayList<String>()
        val pngBytes = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        )

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                requestedUrls.add(url)
                if (url.contains("=w544-h544")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(pngBytes.toResponseBody("image/png".toMediaType()))
                        .build()
                }
            })
            .build()

        val previousLoader = Coil.imageLoader(context)
        try {
            Coil.setImageLoader(
                ImageLoader.Builder(context)
                    .okHttpClient(client)
                    .build()
            )

            composeRule.setContent {
                SdMusicTheme {
                    ArtworkImage(
                        url = "https://lh3.googleusercontent.com/poster_test=w120-h120-l90-rj",
                        contentDescription = "Test Poster",
                        modifier = Modifier.size(144.dp),
                        decodeSizePx = 360
                    )
                }
            }

            val deadline = System.currentTimeMillis() + 5000L
            while (
                requestedUrls.none { it.contains("=w120-h120-l90-rj") } &&
                System.currentTimeMillis() < deadline
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40))
                composeRule.waitForIdle()
                Thread.sleep(40)
            }

            assertTrue(
                "Expected upgraded URL to be attempted first, got: $requestedUrls",
                requestedUrls.any { it.contains("=w544-h544-l90-rj") }
            )
            assertTrue(
                "Expected fallback to original URL after upgraded URL 404, got: $requestedUrls",
                requestedUrls.any { it.contains("=w120-h120-l90-rj") }
            )
        } finally {
            Coil.setImageLoader(previousLoader)
        }
    }
}
