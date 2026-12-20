package com.sdmusic.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.player.MediaCacheProvider
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SeekPriorityCacheTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MediaCacheProvider.releaseForTest()
    }

    @After
    fun tearDown() {
        MediaCacheProvider.releaseForTest()
    }

    @Test
    fun estimateSeekByteOffset_returnsClampedOffsetWithSafetyBackstep() {
        val total = 4_000_000L
        assertEquals(0L, MediaCacheProvider.estimateSeekByteOffset(total, 0L, 200_000L))
        assertEquals(0L, MediaCacheProvider.estimateSeekByteOffset(0L, 50_000L, 200_000L))
        assertEquals(0L, MediaCacheProvider.estimateSeekByteOffset(total, 50_000L, 0L))

        val midOffset = MediaCacheProvider.estimateSeekByteOffset(total, 100_000L, 200_000L)
        assertEquals(2_000_000L - 65_536L, midOffset)

        val endOffset = MediaCacheProvider.estimateSeekByteOffset(total, 200_000L, 200_000L)
        assertTrue(endOffset in 1L until total)
    }

    @Test
    fun getContiguousCachedPrefixBytesFrom_advancesAcrossCachedTailSpans() {
        val cache = MediaCacheProvider.getCache(context)
        val key = "sdmusic:seektest:itag_140"
        writeSpan(cache, key, position = 0L, length = 1_000L)
        writeSpan(cache, key, position = 5_000L, length = 2_000L)
        writeSpan(cache, key, position = 7_000L, length = 1_000L)

        // Starting inside uncached gap returns startOffset unchanged
        assertEquals(3_000L, MediaCacheProvider.getContiguousCachedPrefixBytesFrom(context, key, 3_000L))
        // Starting at 5_500 skips through contiguous spans [5000..7000] and [7000..8000]
        assertEquals(8_000L, MediaCacheProvider.getContiguousCachedPrefixBytesFrom(context, key, 5_500L))
    }

    @Test
    fun cacheFullStream_skipsByteZeroFallbackDuringSeekWhenContentLengthUnknown() {
        var requestsMade = 0
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requestsMade += 1
                chain.proceed(chain.request())
            }
            .build()
        val result = MediaCacheProvider.cacheFullStream(
            context = context,
            streamHttpClient = client,
            streamUrl = "https://example.com/unknown_len_seek.mp3",
            customCacheKey = "sdmusic:seek_unknown_len:itag_140",
            priorityStartPositionMs = 45_000L,
            trackDurationMs = 180_000L
        )
        assertFalse(result)
        assertEquals(0, requestsMade)
    }

    private fun writeSpan(cache: SimpleCache, key: String, position: Long, length: Long) {
        val span = cache.startReadWrite(key, position, length)
        try {
            val file = cache.startFile(key, position, length)
            file.writeBytes(ByteArray(length.toInt()))
            cache.commitFile(file, length)
            cache.applyContentMetadataMutations(
                key,
                ContentMetadataMutations.setContentLength(ContentMetadataMutations(), 10_000L)
            )
        } finally {
            cache.releaseHoleSpan(span)
        }
    }
}
