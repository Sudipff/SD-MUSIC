package com.sdmusic.app.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.File
import java.util.WeakHashMap
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Provides a shared process-wide Media3 [SimpleCache] and [CacheDataSource.Factory]
 * so streamed audio segments are cached locally on disk for instant replay, scrubbing,
 * and background track pre-loading, alongside extended media HTTP timeouts.
 */
@OptIn(UnstableApi::class)
object MediaCacheProvider {

    private const val TAG = "SdMusicMediaCache"
    private const val CACHE_DIR_NAME = "sd_media_cache"
    internal const val MAX_CACHE_BYTES: Long = 500L * 1024L * 1024L
    internal const val MEDIA_CONNECT_TIMEOUT_SECONDS = 30L
    internal const val MEDIA_READ_TIMEOUT_SECONDS = 30L
    internal const val MEDIA_WRITE_TIMEOUT_SECONDS = 30L

    internal const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val lock = Any()

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var databaseProvider: StandaloneDatabaseProvider? = null

    fun getCache(context: Context): SimpleCache {
        simpleCache?.let { return it }
        synchronized(lock) {
            simpleCache?.let { return it }
            val appContext = context.applicationContext
            val cacheDir = File(appContext.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            val dbProvider = databaseProvider ?: StandaloneDatabaseProvider(appContext).also {
                databaseProvider = it
            }
            val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
            val created = runCatching {
                SimpleCache(cacheDir, evictor, dbProvider)
            }.getOrElse { firstErr ->
                Log.w(TAG, "SimpleCache init failed, resetting corrupted cache dir", firstErr)
                runCatching {
                    cacheDir.listFiles()?.forEach { child ->
                        runCatching { child.deleteRecursively() }
                    }
                    cacheDir.mkdirs()
                }
                SimpleCache(cacheDir, LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES), dbProvider)
            }
            return created.also {
                simpleCache = it
            }
        }
    }

    @Volatile
    private var defaultStreamHttpClient: OkHttpClient? = null
    private val derivedStreamClients = WeakHashMap<OkHttpClient, OkHttpClient>()

    fun getOrCreateStreamOkHttpClient(baseClient: OkHttpClient? = null): OkHttpClient {
        if (baseClient == null) {
            defaultStreamHttpClient?.let { return it }
            synchronized(lock) {
                return defaultStreamHttpClient ?: buildStreamOkHttpClient(null).also {
                    defaultStreamHttpClient = it
                }
            }
        }
        synchronized(lock) {
            derivedStreamClients[baseClient]?.let { return it }
            return buildStreamOkHttpClient(baseClient).also {
                derivedStreamClients[baseClient] = it
            }
        }
    }

    private val streamConnectionPool = ConnectionPool(8, 60, TimeUnit.SECONDS)

    fun evictIdleStreamConnections() {
        runCatching { streamConnectionPool.evictAll() }
    }

    internal fun resolveGooglevideoHeaders(url: okhttp3.HttpUrl): Map<String, String> {
        val host = url.host.lowercase()
        if (!host.endsWith("googlevideo.com")) {
            return mapOf("Accept" to "*/*", "User-Agent" to DEFAULT_USER_AGENT)
        }
        val headers = linkedMapOf("Accept" to "*/*", "User-Agent" to DEFAULT_USER_AGENT)
        val clientName = url.queryParameter("c")?.uppercase()
            ?: Regex("(?:^|/)c/([^/]+)(?:/|$)", RegexOption.IGNORE_CASE)
                .find(url.encodedPath)
                ?.groupValues
                ?.getOrNull(1)
                ?.uppercase()
        when (clientName) {
            "IOS" -> {
                headers["User-Agent"] =
                    "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
            }
            "ANDROID" -> {
                headers["User-Agent"] =
                    "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
            }
            "ANDROID_VR" -> {
                headers["User-Agent"] =
                    "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            }
            "ANDROID_MUSIC" -> {
                headers["User-Agent"] =
                    "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 11) gzip"
            }
            "MWEB" -> {
                headers["Origin"] = "https://www.youtube.com"
                headers["Referer"] = "https://www.youtube.com/"
                headers["User-Agent"] =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            "WEB_REMIX" -> {
                headers["Origin"] = "https://music.youtube.com"
                headers["Referer"] = "https://music.youtube.com/"
            }
            "WEB", "WEB_EMBEDDED_PLAYER" -> {
                headers["Origin"] = "https://www.youtube.com"
                headers["Referer"] = "https://www.youtube.com/"
            }
            "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> {
                headers["Origin"] = "https://www.youtube.com"
                headers["Referer"] = "https://www.youtube.com/"
                headers["User-Agent"] = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
            }
        }
        return headers
    }

    fun buildStreamOkHttpClient(baseClient: OkHttpClient? = null): OkHttpClient {
        return (baseClient?.newBuilder() ?: OkHttpClient.Builder())
            .connectionPool(streamConnectionPool)
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(MEDIA_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(MEDIA_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(MEDIA_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host.lowercase()
                val reqBuilder = req.newBuilder()
                    // Prevent OkHttp transparent gzip decompression from skewing byte-range offsets
                    // and Content-Length metadata stored by SimpleCache.
                    .header("Accept-Encoding", "identity")
                for ((k, v) in resolveGooglevideoHeaders(req.url)) {
                    reqBuilder.header(k, v)
                }
                val response = chain.proceed(reqBuilder.build())
                if (response.code == 403 || response.code == 410) {
                    Log.w("SdMusicStream", "ExoPlayer HTTP ${response.code} host=$host")
                }
                response
            }
            .build()
    }

    fun createCacheDataSourceFactory(
        context: Context,
        upstreamHttpFactory: DataSource.Factory
    ): CacheDataSource.Factory {
        val cache = getCache(context)
        val upstreamFactory = DefaultDataSource.Factory(context.applicationContext, upstreamHttpFactory)
        val writeSinkFactory = CacheDataSink.Factory()
            .setCache(cache)
            .setFragmentSize(CACHE_FRAGMENT_BYTES)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheWriteDataSinkFactory(writeSinkFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun createSafePlaybackDataSourceFactory(
        context: Context,
        upstreamHttpFactory: DataSource.Factory
    ): DataSource.Factory {
        val appContext = context.applicationContext
        return runCatching {
            createCacheDataSourceFactory(appContext, upstreamHttpFactory) as DataSource.Factory
        }.getOrElse { err ->
            Log.w(TAG, "Audio cache unavailable, falling back to direct streaming", err)
            DefaultDataSource.Factory(appContext, upstreamHttpFactory)
        }
    }

    internal const val CACHE_FRAGMENT_BYTES: Long = 512L * 1024L
    internal const val FULL_TRACK_CACHE_MAX_BYTES: Long = 32L * 1024L * 1024L

    fun buildStableCacheKey(
        videoId: String?,
        itag: Int? = null,
        mimeType: String? = null
    ): String? {
        val cleanId = videoId?.trim().orEmpty()
        if (cleanId.isEmpty()) return null
        val formatToken = when {
            itag != null && itag > 0 -> "itag_$itag"
            !mimeType.isNullOrBlank() -> mimeType.substringBefore(';').trim().lowercase().replace('/', '_')
            else -> "default"
        }
        return "sdmusic:$cleanId:$formatToken"
    }

    fun isAdaptiveManifestUrl(url: String, mimeType: String = ""): Boolean {
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        val mime = mimeType.lowercase()
        return path.endsWith(".m3u8") ||
            path.endsWith(".mpd") ||
            path.endsWith(".ism") ||
            path.endsWith(".ism/manifest") ||
            mime.contains("mpegurl") ||
            mime.contains("dash+xml") ||
            mime.contains("ms-sstr")
    }

    private data class ActiveCacheHook(
        val cacheKey: String,
        val isPrebuffer: Boolean,
        val abort: () -> Unit
    )

    private val activeCacheHooks = ConcurrentHashMap.newKeySet<ActiveCacheHook>()

    private fun registerActiveCacheHook(
        cacheKey: String,
        isPrebuffer: Boolean,
        abort: () -> Unit
    ): ActiveCacheHook {
        val hook = ActiveCacheHook(cacheKey = cacheKey, isPrebuffer = isPrebuffer, abort = abort)
        activeCacheHooks.add(hook)
        return hook
    }

    private fun unregisterActiveCacheHook(hook: ActiveCacheHook?) {
        if (hook != null) {
            activeCacheHooks.remove(hook)
        }
    }

    internal fun registerCacheHookForTest(
        cacheKey: String,
        isPrebuffer: Boolean,
        abort: () -> Unit
    ): () -> Unit {
        val hook = registerActiveCacheHook(cacheKey, isPrebuffer, abort)
        return { unregisterActiveCacheHook(hook) }
    }

    fun abortActivePrebuffers() {
        val iterator = activeCacheHooks.iterator()
        while (iterator.hasNext()) {
            val hook = iterator.next()
            if (hook.isPrebuffer) {
                activeCacheHooks.remove(hook)
                runCatching { hook.abort() }
            }
        }
    }

    fun abortActiveCacheWritersForKey(cacheKey: String?, videoId: String? = null) {
        val videoPrefix = videoId?.trim()?.takeIf { it.isNotEmpty() }?.let { "sdmusic:$it:" }
        val iterator = activeCacheHooks.iterator()
        while (iterator.hasNext()) {
            val hook = iterator.next()
            val matchesKey = !cacheKey.isNullOrBlank() && hook.cacheKey == cacheKey
            val matchesVideo = videoPrefix != null && hook.cacheKey.startsWith(videoPrefix)
            if (hook.isPrebuffer || matchesKey || matchesVideo) {
                activeCacheHooks.remove(hook)
                runCatching { hook.abort() }
            }
        }
    }

    fun abortAllActiveCacheWriters() {
        val iterator = activeCacheHooks.iterator()
        while (iterator.hasNext()) {
            val hook = iterator.next()
            activeCacheHooks.remove(hook)
            runCatching { hook.abort() }
        }
    }

    private fun createCancellableCallFactory(
        client: OkHttpClient,
        activeCallRef: AtomicReference<Call?>,
        shouldContinue: () -> Boolean
    ): Call.Factory = Call.Factory { request ->
        val call = client.newCall(request)
        activeCallRef.set(call)
        if (!shouldContinue()) {
            call.cancel()
        }
        call
    }

    fun prebufferStream(
        context: Context,
        streamHttpClient: OkHttpClient,
        streamUrl: String,
        bytesToPreload: Long,
        shouldContinue: () -> Boolean = { !Thread.currentThread().isInterrupted },
        customCacheKey: String? = null,
        registerAbortHook: ((() -> Unit) -> Unit)? = null
    ): Boolean {
        if (streamUrl.isBlank() || bytesToPreload <= 0L || !shouldContinue()) return false
        val cache = runCatching { getCache(context) }.getOrNull() ?: return false
        val dataSpecBuilder = DataSpec.Builder()
            .setUri(Uri.parse(streamUrl))
            .setPosition(0L)
            .setLength(bytesToPreload)
        if (!customCacheKey.isNullOrBlank()) {
            dataSpecBuilder.setKey(customCacheKey)
        }
        val dataSpec = dataSpecBuilder.build()
        val cacheKey = dataSpec.key ?: streamUrl
        if (cache.getCachedBytes(cacheKey, 0L, bytesToPreload) >= bytesToPreload) {
            return true
        }
        val effectiveClient = getOrCreateStreamOkHttpClient(streamHttpClient)
        val activeCallRef = AtomicReference<Call?>(null)
        val abortAction: () -> Unit = { activeCallRef.getAndSet(null)?.cancel() }
        val registryHook = registerActiveCacheHook(cacheKey = cacheKey, isPrebuffer = true, abort = abortAction)
        registerAbortHook?.invoke(abortAction)
        if (!shouldContinue()) {
            unregisterActiveCacheHook(registryHook)
            abortAction()
            return false
        }
        val callFactory = createCancellableCallFactory(effectiveClient, activeCallRef, shouldContinue)
        val httpFactory = OkHttpDataSource.Factory(callFactory)
            .setUserAgent(DEFAULT_USER_AGENT)
        val cacheDataSource = runCatching {
            createCacheDataSourceFactory(context, httpFactory).createDataSource()
        }.getOrNull() ?: run {
            unregisterActiveCacheHook(registryHook)
            return false
        }
        val progressListener = CacheWriter.ProgressListener { _, _, _ ->
            if (!shouldContinue()) {
                abortAction()
                throw CancellationException("Prebuffer cancelled")
            }
        }
        return try {
            CacheWriter(cacheDataSource, dataSpec, null, progressListener).cache()
            true
        } catch (e: CancellationException) {
            abortAction()
            throw e
        } catch (err: Throwable) {
            if (!shouldContinue()) {
                abortAction()
                throw CancellationException("Prebuffer cancelled").apply { initCause(err) }
            }
            Log.d(TAG, "Stream pre-buffer skipped: ${err.message}")
            false
        } finally {
            unregisterActiveCacheHook(registryHook)
            activeCallRef.set(null)
        }
    }

    fun getContiguousCachedPrefixBytes(context: Context, cacheKey: String): Long {
        if (cacheKey.isBlank()) return 0L
        return runCatching {
            val cache = getCache(context)
            var prefixEnd = 0L
            for (span in cache.getCachedSpans(cacheKey)) {
                if (!span.isCached) continue
                if (span.position > prefixEnd) break
                val spanEnd = span.position + span.length
                if (spanEnd > prefixEnd) prefixEnd = spanEnd
            }
            prefixEnd
        }.getOrDefault(0L)
    }

    internal fun estimateSeekByteOffset(
        contentLength: Long,
        seekPositionMs: Long,
        durationMs: Long
    ): Long {
        if (contentLength <= 0L || durationMs <= 0L || seekPositionMs <= 0L) return 0L
        val fraction = (seekPositionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 0.98)
        val rawOffset = (fraction * contentLength.toDouble()).toLong()
        // Step back slightly so the audio sync frame immediately preceding the target is included
        return (rawOffset - SEEK_PRIORITY_BACKSTEP_BYTES).coerceIn(0L, (contentLength - 1L).coerceAtLeast(0L))
    }

    internal fun getContiguousCachedPrefixBytesFrom(
        context: Context,
        cacheKey: String,
        startOffset: Long
    ): Long {
        if (cacheKey.isBlank()) return startOffset.coerceAtLeast(0L)
        val safeStart = startOffset.coerceAtLeast(0L)
        return runCatching {
            val cache = getCache(context)
            var cursor = safeStart
            for (span in cache.getCachedSpans(cacheKey)) {
                if (!span.isCached) continue
                val spanEnd = span.position + span.length
                if (spanEnd <= cursor) continue
                if (span.position > cursor) break
                cursor = spanEnd
            }
            cursor
        }.getOrDefault(safeStart)
    }

    fun isKeyFullyCached(context: Context, cacheKey: String): Boolean {
        if (cacheKey.isBlank()) return false
        return runCatching {
            val cache = getCache(context)
            val knownLength = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
            if (knownLength <= 0L) return false
            cache.getCachedBytes(cacheKey, 0L, knownLength) >= knownLength
        }.getOrDefault(false)
    }

    private const val SEEK_PRIORITY_BACKSTEP_BYTES: Long = 64L * 1024L

    fun cacheFullStream(
        context: Context,
        streamHttpClient: OkHttpClient,
        streamUrl: String,
        customCacheKey: String? = null,
        maxBytes: Long = FULL_TRACK_CACHE_MAX_BYTES,
        priorityStartPositionMs: Long = 0L,
        trackDurationMs: Long = 0L,
        shouldContinue: () -> Boolean = { !Thread.currentThread().isInterrupted },
        registerAbortHook: ((() -> Unit) -> Unit)? = null
    ): Boolean {
        if (streamUrl.isBlank() || !shouldContinue()) return false
        val cache = runCatching { getCache(context) }.getOrNull() ?: return false
        val cacheKey = customCacheKey?.takeIf { it.isNotBlank() } ?: streamUrl
        val knownLength = runCatching {
            ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
        }.getOrDefault(-1L)
        if (knownLength > 0L &&
            runCatching { cache.getCachedBytes(cacheKey, 0L, knownLength) }.getOrDefault(0L) >= knownLength
        ) {
            return true
        }
        if (priorityStartPositionMs > 0L && knownLength <= 0L) {
            // Wait until ExoPlayer persists ContentLength from the active seek response before
            // background caching; never fall back to byte 0 during an unbuffered seek.
            return false
        }

        val effectiveClient = getOrCreateStreamOkHttpClient(streamHttpClient)
        val activeCallRef = AtomicReference<Call?>(null)
        val abortAction: () -> Unit = { activeCallRef.getAndSet(null)?.cancel() }
        val registryHook = registerActiveCacheHook(cacheKey = cacheKey, isPrebuffer = false, abort = abortAction)
        registerAbortHook?.invoke(abortAction)
        if (!shouldContinue()) {
            unregisterActiveCacheHook(registryHook)
            abortAction()
            return false
        }
        val callFactory = createCancellableCallFactory(effectiveClient, activeCallRef, shouldContinue)
        val httpFactory = OkHttpDataSource.Factory(callFactory)
            .setUserAgent(DEFAULT_USER_AGENT)
        val cacheDataSource = runCatching {
            createCacheDataSourceFactory(context, httpFactory).createDataSource()
        }.getOrNull() ?: run {
            unregisterActiveCacheHook(registryHook)
            return false
        }
        val progressListener = CacheWriter.ProgressListener { _, _, _ ->
            if (!shouldContinue()) {
                abortAction()
                throw CancellationException("Full track cache cancelled")
            }
        }

        fun cacheRange(pos: Long, len: Long) {
            if (len <= 0L || !shouldContinue()) return
            val chunkSize = 8L * 1024L * 1024L
            var cursor = pos
            var remaining = len
            while (remaining > 0L && shouldContinue()) {
                val step = minOf(remaining, chunkSize)
                val builder = DataSpec.Builder()
                    .setUri(Uri.parse(streamUrl))
                    .setPosition(cursor)
                    .setLength(step)
                if (!customCacheKey.isNullOrBlank()) {
                    builder.setKey(customCacheKey)
                }
                CacheWriter(cacheDataSource, builder.build(), null, progressListener).cache()
                cursor += step
                remaining -= step
            }
        }

        return try {
            val priorityOffset = if (priorityStartPositionMs > 0L && knownLength > 0L && trackDurationMs > 0L) {
                estimateSeekByteOffset(knownLength, priorityStartPositionMs, trackDurationMs)
            } else {
                0L
            }

            if (priorityOffset > 0L && knownLength > 0L) {
                // Phase 1: prioritize the region starting at the seek point so playback never stalls
                val tailStart = getContiguousCachedPrefixBytesFrom(context, cacheKey, priorityOffset)
                if (tailStart < knownLength) {
                    cacheRange(tailStart, (knownLength - tailStart).coerceAtLeast(1L))
                }
                // Phase 2: backfill any uncached prefix before the seek point to finish 100% cache
                val headStart = getContiguousCachedPrefixBytes(context, cacheKey).coerceAtLeast(0L)
                if (headStart < priorityOffset) {
                    cacheRange(headStart, (priorityOffset - headStart).coerceAtLeast(1L))
                }
            } else {
                // Resume after the contiguous cached prefix so we do not re-download or contend with
                // bytes ExoPlayer has already fetched and written to disk.
                val startPos = getContiguousCachedPrefixBytes(context, cacheKey).coerceAtLeast(0L)
                if (knownLength > 0L && startPos >= knownLength) {
                    return true
                }
                val remainingLength = if (knownLength > 0L) {
                    (knownLength - startPos).coerceAtLeast(1L)
                } else {
                    (maxBytes - startPos).coerceAtLeast(0L)
                }
                if (remainingLength <= 0L) return false
                cacheRange(startPos, remainingLength)
            }

            val finalLength = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
            if (finalLength > 0L) {
                cache.getCachedBytes(cacheKey, 0L, finalLength) >= finalLength
            } else {
                cache.getCachedBytes(cacheKey, 0L, Long.MAX_VALUE) > 0L
            }
        } catch (e: CancellationException) {
            abortAction()
            throw e
        } catch (err: Throwable) {
            if (!shouldContinue()) {
                abortAction()
                throw CancellationException("Full track cache cancelled").apply { initCause(err) }
            }
            Log.d(TAG, "Full track cache skipped: ${err.message}")
            false
        } finally {
            unregisterActiveCacheHook(registryHook)
            activeCallRef.set(null)
        }
    }

    fun getCachedBytes(context: Context, streamUrl: String, length: Long = Long.MAX_VALUE): Long {
        if (streamUrl.isBlank()) return 0L
        return runCatching {
            val cache = getCache(context)
            cache.getCachedBytes(streamUrl, 0L, length)
        }.getOrDefault(0L)
    }

    data class AudioCacheStats(
        val totalBytes: Long,
        val cachedKeyCount: Int,
        val fullyCachedTrackCount: Int
    )

    fun getAudioCacheStats(context: Context): AudioCacheStats {
        val cache = runCatching { getCache(context) }.getOrNull()
            ?: return AudioCacheStats(0L, 0, 0)
        val keys = runCatching { cache.keys.toList() }.getOrDefault(emptyList())
        var fullyCached = 0
        for (key in keys) {
            val knownLength = runCatching {
                ContentMetadata.getContentLength(cache.getContentMetadata(key))
            }.getOrDefault(-1L)
            if (knownLength > 0L) {
                val cachedBytes = runCatching { cache.getCachedBytes(key, 0L, knownLength) }.getOrDefault(0L)
                if (cachedBytes >= knownLength) {
                    fullyCached += 1
                }
            }
        }
        val bytes = runCatching { cache.cacheSpace.coerceAtLeast(0L) }.getOrDefault(0L)
        return AudioCacheStats(
            totalBytes = bytes,
            cachedKeyCount = keys.size,
            fullyCachedTrackCount = fullyCached
        )
    }

    fun clearAudioCache(context: Context, protectedCacheKey: String? = null): Int {
        val cache = runCatching { getCache(context) }.getOrNull() ?: return 0
        val keys = runCatching { cache.keys.toList() }.getOrDefault(emptyList())
        var removed = 0
        for (key in keys) {
            if (!protectedCacheKey.isNullOrBlank() && key == protectedCacheKey) continue
            if (runCatching { cache.removeResource(key) }.isSuccess) {
                removed += 1
            }
        }
        return removed
    }

    /**
     * Removes oldest cached SimpleCache entries (by earliest span lastTouchTimestamp)
     * until total audio cache size is at or below [maxBytes], skipping [protectedCacheKey].
     */
    fun evictOldestAudioCacheToFit(
        context: Context,
        maxBytes: Long,
        protectedCacheKey: String? = null
    ): Int {
        val safeMax = maxBytes.coerceAtLeast(0L)
        val cache = runCatching { getCache(context) }.getOrNull() ?: return 0
        val currentBytes = runCatching { cache.cacheSpace.coerceAtLeast(0L) }.getOrDefault(0L)
        if (currentBytes <= safeMax) return 0

        val candidates = runCatching { cache.keys.toList() }
            .getOrDefault(emptyList())
            .asSequence()
            .filter { key -> protectedCacheKey.isNullOrBlank() || key != protectedCacheKey }
            .map { key ->
                val spans = runCatching { cache.getCachedSpans(key) }.getOrDefault(emptySet())
                val oldestTouchMs = spans.minOfOrNull { it.lastTouchTimestamp } ?: Long.MAX_VALUE
                key to oldestTouchMs
            }
            .sortedBy { it.second }
            .toList()

        var removed = 0
        for ((key, _) in candidates) {
            val spaceNow = runCatching { cache.cacheSpace.coerceAtLeast(0L) }.getOrDefault(0L)
            if (spaceNow <= safeMax) break
            if (runCatching { cache.removeResource(key) }.isSuccess) {
                removed += 1
            }
        }
        return removed
    }

    /**
     * Aborts active cache writers and removes corrupted or stale SimpleCache entries matching
     * [cacheKey] and/or [videoId] (all `sdmusic:<videoId>:*` variants).
     */
    fun evictCacheForVideo(
        context: Context,
        videoId: String?,
        cacheKey: String? = null
    ): Int {
        val cleanId = videoId?.trim().orEmpty()
        val cleanKey = cacheKey?.trim().orEmpty()
        if (cleanId.isEmpty() && cleanKey.isEmpty()) return 0

        abortActiveCacheWritersForKey(
            cacheKey = cleanKey.ifEmpty { null },
            videoId = cleanId.ifEmpty { null }
        )

        val cache = runCatching { getCache(context) }.getOrNull() ?: return 0
        val keys = runCatching { cache.keys.toList() }.getOrDefault(emptyList())
        val videoPrefix = cleanId.takeIf { it.isNotEmpty() }?.let { "sdmusic:$it:" }
        var removed = 0
        for (key in keys) {
            val matchesKey = cleanKey.isNotEmpty() && key == cleanKey
            val matchesVideo = videoPrefix != null && key.startsWith(videoPrefix)
            if (matchesKey || matchesVideo) {
                if (runCatching { cache.removeResource(key) }.isSuccess) {
                    removed += 1
                }
            }
        }
        return removed
    }

    /**
     * Copies a fully cached audio entry from [SimpleCache] into [destFile] purely from local disk
     * (zero network traffic). Returns the final file length in bytes, or -1L if the key is not
     * completely cached or could not be exported.
     */
    fun exportCachedKeyToFile(context: Context, cacheKey: String, destFile: File): Long {
        if (cacheKey.isBlank()) return -1L
        val cache = runCatching { getCache(context) }.getOrNull() ?: return -1L
        val knownLength = runCatching {
            ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
        }.getOrDefault(-1L)
        if (knownLength <= 0L) return -1L
        val cachedBytes = runCatching { cache.getCachedBytes(cacheKey, 0L, knownLength) }.getOrDefault(0L)
        if (cachedBytes < knownLength) return -1L

        val parent = destFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tempFile = File(parent ?: context.filesDir, "${destFile.name}.export.part")
        val dataSource = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(null)
            .setCacheWriteDataSinkFactory(null)
            .createDataSource()
        val dataSpec = DataSpec.Builder()
            .setUri(Uri.parse("cache:///$cacheKey"))
            .setKey(cacheKey)
            .setPosition(0L)
            .setLength(knownLength)
            .build()

        var opened = false
        return try {
            val buffer = ByteArray(64 * 1024)
            var totalWritten = 0L
            dataSource.open(dataSpec)
            opened = true
            tempFile.outputStream().buffered().use { out ->
                while (totalWritten < knownLength) {
                    val read = dataSource.read(buffer, 0, buffer.size)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    totalWritten += read
                }
                out.flush()
            }
            if (totalWritten < knownLength) {
                runCatching { tempFile.delete() }
                return -1L
            }
            if (destFile.exists()) {
                runCatching { destFile.delete() }
            }
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            destFile.length()
        } catch (e: CancellationException) {
            runCatching { tempFile.delete() }
            throw e
        } catch (err: Throwable) {
            Log.d(TAG, "Export cached track failed: ${err.message}")
            runCatching { tempFile.delete() }
            -1L
        } finally {
            if (opened) {
                runCatching { dataSource.close() }
            }
        }
    }

    internal fun releaseForTest() {
        abortAllActiveCacheWriters()
        synchronized(lock) {
            runCatching { simpleCache?.release() }
            simpleCache = null
            databaseProvider = null
        }
    }
}
