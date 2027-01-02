package com.sdmusic.app.data.repository

import com.sdmusic.app.data.cache.CachedHomeFeedSnapshot
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.deeplink.ExternalMusicLink
import com.sdmusic.app.data.deeplink.ResolvedExternalMusicMetadata
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.personalization.UserTasteProfile
import com.sdmusic.app.player.MediaCacheProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

class MusicRepository(
    private val api: MusicApiClient = MusicApiClient(),
    appContext: android.content.Context? = null,
    streamHttpClient: okhttp3.OkHttpClient? = null
) {
    companion object {
        const val DEFAULT_PRELOAD_LOOKAHEAD = 3
        const val PRELOAD_BYTES_PER_TRACK = 512L * 1024L
        const val SLOW_NETWORK_PRELOAD_BYTES_PER_TRACK = 256L * 1024L
        private const val PRELOAD_DEBOUNCE_MS = 350L
    }

    private val cacheContext: android.content.Context? = appContext?.applicationContext
    private val prebufferClient: okhttp3.OkHttpClient? = if (appContext != null) {
        MediaCacheProvider.getOrCreateStreamOkHttpClient(streamHttpClient)
    } else {
        null
    }

    private val diskCacheStore: DiscoveryDiskCacheStore?
        get() = api.diskCacheStore

    private val preloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var preloadJob: Job? = null

    suspend fun loadCachedHomeFeed(feedKey: String): CachedHomeFeedSnapshot? = withContext(Dispatchers.IO) {
        diskCacheStore?.loadHomeFeed(feedKey)
    }

    suspend fun saveCachedHomeFeed(snapshot: CachedHomeFeedSnapshot) = withContext(Dispatchers.IO) {
        diskCacheStore?.saveHomeFeed(snapshot)
    }

    suspend fun updateCachedHomeFeed(
        feedKey: String,
        transform: (CachedHomeFeedSnapshot) -> CachedHomeFeedSnapshot
    ) = withContext(Dispatchers.IO) {
        diskCacheStore?.updateHomeFeed(feedKey, transform)
    }

    suspend fun loadCachedTrackMetadata(videoId: String): MusicTrackMetadataResponse? = withContext(Dispatchers.IO) {
        diskCacheStore?.loadTrackMetadata(videoId)
    }

    suspend fun savePlaylistToCache(details: MusicPlaylistDetails) = withContext(Dispatchers.IO) {
        diskCacheStore?.savePlaylist(details)
    }

    suspend fun search(
        query: String,
        source: MusicSearchSource,
        filter: String = "",
        bypassCache: Boolean = false
    ): MusicSearchResponse = withContext(Dispatchers.IO) {
        when (source) {
            MusicSearchSource.YOUTUBE -> api.searchYouTube(query, filter, bypassCache)
            MusicSearchSource.YTMUSIC -> api.searchYouTubeMusic(query, filter, bypassCache)
        }
    }

    suspend fun searchMore(
        query: String,
        source: MusicSearchSource,
        filter: String = "",
        continuationToken: String? = null
    ): MusicSearchResponse = withContext(Dispatchers.IO) {
        when (source) {
            MusicSearchSource.YOUTUBE -> api.searchYouTubeMore(query, filter, continuationToken)
            MusicSearchSource.YTMUSIC -> api.searchYouTubeMusicMore(query, filter, continuationToken)
        }
    }

    suspend fun getSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        api.getSearchSuggestions(query)
    }

    suspend fun getDiscoveryFeed(
        source: MusicSearchSource,
        page: Int = 0,
        seedVideoId: String? = null,
        seedQuery: String? = null,
        mood: String = "all",
        languages: List<String> = emptyList(),
        tasteProfile: UserTasteProfile? = null,
        bypassCache: Boolean = false
    ): MusicDiscoverResponse = withContext(Dispatchers.IO) {
        api.getMusicDiscoveryFeed(
            source = source,
            page = page,
            seedVideoId = seedVideoId,
            seedQuery = seedQuery,
            mood = mood,
            languages = languages,
            tasteProfile = tasteProfile,
            bypassCache = bypassCache
        )
    }

    suspend fun loadDiscoveryFeedProgressive(
        source: MusicSearchSource,
        seedVideoId: String? = null,
        seedQuery: String? = null,
        mood: String = "all",
        languages: List<String> = emptyList(),
        tasteProfile: UserTasteProfile? = null,
        bypassCache: Boolean = false,
        refreshIteration: Int = 0,
        excludeVideoIds: Set<String> = emptySet(),
        excludeArtistIds: Set<String> = emptySet(),
        onSection: suspend (MusicDiscoverSectionChunk) -> Unit
    ) = withContext(Dispatchers.IO) {
        api.loadMusicDiscoveryFeedProgressive(
            source = source,
            seedVideoId = seedVideoId,
            seedQuery = seedQuery,
            mood = mood,
            languages = languages,
            tasteProfile = tasteProfile,
            bypassCache = bypassCache,
            refreshIteration = refreshIteration,
            excludeVideoIds = excludeVideoIds,
            excludeArtistIds = excludeArtistIds,
            onSection = onSection
        )
    }

    suspend fun getSongDetails(videoId: String): MusicSongDetails = withContext(Dispatchers.IO) {
        api.getSongDetails(videoId)
    }

    suspend fun resolveExternalMusicLink(link: ExternalMusicLink): ResolvedExternalMusicMetadata? =
        withContext(Dispatchers.IO) {
            api.resolveExternalMusicLink(link)
        }

    suspend fun getAlbumDetails(browseId: String, bypassCache: Boolean = false): MusicAlbumDetails = withContext(Dispatchers.IO) {
        api.getAlbumDetails(browseId, bypassCache)
    }

    suspend fun getArtistDetails(browseId: String, bypassCache: Boolean = false): MusicArtistDetails = withContext(Dispatchers.IO) {
        api.getArtistDetails(browseId, bypassCache)
    }

    suspend fun getPlaylistDetails(playlistId: String, bypassCache: Boolean = false): MusicPlaylistDetails = withContext(Dispatchers.IO) {
        api.getPlaylistDetails(playlistId, bypassCache)
    }

    suspend fun getTrackAndArtistMetadata(
        videoId: String,
        hintTitle: String = "",
        hintArtist: String = "",
        bypassCache: Boolean = false
    ): MusicTrackMetadataResponse = withContext(Dispatchers.IO) {
        api.getTrackAndArtistMetadata(videoId, hintTitle, hintArtist, bypassCache)
    }

    suspend fun getAudioStreams(
        videoId: String,
        hintTitle: String = "",
        hintArtist: String = "",
        bypassCache: Boolean = false,
        hintDurationSec: Int? = null,
        excludeUrls: Set<String> = emptySet(),
        excludeSources: Set<StreamSourceType> = emptySet(),
        preferAlternateClientOrder: Boolean = bypassCache
    ): MusicStreamResponse = withContext(Dispatchers.IO) {
        api.getAudioStreamsForVideo(
            videoId = videoId,
            hintTitle = hintTitle,
            hintArtist = hintArtist,
            bypassCache = bypassCache,
            hintDurationSec = hintDurationSec,
            excludeUrls = excludeUrls,
            excludeSources = excludeSources,
            preferAlternateClientOrder = preferAlternateClientOrder
        )
    }

    fun evictStreamCache(videoId: String) {
        api.evictStreamCache(videoId)
    }

    fun evictDiskAudioCache(videoId: String?, cacheKey: String? = null): Int {
        val ctx = cacheContext ?: return 0
        return MediaCacheProvider.evictCacheForVideo(
            context = ctx,
            videoId = videoId,
            cacheKey = cacheKey
        )
    }

    fun cacheResolvedStream(videoId: String, response: MusicStreamResponse) {
        api.cacheResolvedStream(videoId, response)
    }

    suspend fun checkGaanaHealth(): MusicApiClient.GaanaHealthStatus = withContext(Dispatchers.IO) {
        api.checkGaanaHealth()
    }

    suspend fun getGaanaNewReleaseTracks(
        language: String = "hindi",
        page: Int = 0
    ): List<MusicApiClient.GaanaSongMatch> = withContext(Dispatchers.IO) {
        api.getGaanaNewReleaseTracks(language, page)
    }

    suspend fun searchGaanaSongsDetailed(
        query: String,
        limit: Int = 15
    ): MusicApiClient.GaanaSearchResult = withContext(Dispatchers.IO) {
        api.searchGaanaSongsDetailed(query, limit)
    }

    suspend fun resolveGaanaTrackForPlayback(
        match: MusicApiClient.GaanaSongMatch,
        preferredQuality: String = "high"
    ): MusicApiClient.GaanaStreamCheckResult = withContext(Dispatchers.IO) {
        api.resolveGaanaTrackForPlayback(match, preferredQuality)
    }

    suspend fun searchPlayableFallbackTracks(
        query: String,
        limit: Int = 20,
        page: Int = 1
    ): List<MusicApiClient.GaanaSongMatch> = withContext(Dispatchers.IO) {
        api.searchPlayableFallbackTracks(query, limit, page)
    }

    suspend fun resolveDirectPlayableFallback(
        title: String,
        artist: String = "",
        durationSeconds: Int? = null,
        thumbnail: String = ""
    ): MusicStreamResponse? = withContext(Dispatchers.IO) {
        api.resolveDirectPlayableFallback(title, artist, durationSeconds, thumbnail)
    }

    fun discoveryCacheSizeBytes(): Long = diskCacheStore?.totalSizeBytes() ?: 0L

    fun discoveryEvictableFiles(): List<Pair<File, Long>> =
        diskCacheStore?.evictableFiles().orEmpty()

    suspend fun deleteEvictedDiscoveryFiles(targets: Set<File>): Long =
        diskCacheStore?.deleteEvictedFiles(targets) ?: 0L

    suspend fun clearDiscoveryAndSearchCaches() {
        api.clearInMemoryCaches()
        diskCacheStore?.clearAll()
    }

    fun clearNetworkHttpCache() {
        api.clearHttpCache()
    }

    suspend fun verifyTrackUrl(
        videoId: String,
        hintTitle: String = "",
        hintArtist: String = ""
    ): TrackUrlVerificationResult = withContext(Dispatchers.IO) {
        api.verifyTrackPlayableUrl(videoId, hintTitle, hintArtist)
    }

    suspend fun getSyncedLyrics(
        title: String,
        artist: String = "",
        videoId: String = "",
        preferredProvider: LyricsProviderPreference = LyricsProviderPreference.AUTO
    ): MusicLyricsResponse = withContext(Dispatchers.IO) {
        api.getSyncedLyrics(title, artist, videoId, preferredProvider)
    }

    /**
     * Cancels any active background pre-loading job.
     */
    fun cancelPreloading() {
        preloadJob?.cancel()
        preloadJob = null
    }

    /**
     * Selects up to [lookaheadCount] upcoming tracks after [currentIndex] and buffers their
     * streams and initial audio bytes in the background into ExoPlayer's [SimpleCache].
     */
    fun preloadNextTracks(
        queue: List<QueueTrack>,
        currentIndex: Int,
        lookaheadCount: Int = DEFAULT_PRELOAD_LOOKAHEAD,
        isRepeatAll: Boolean = false,
        debounceMs: Long = PRELOAD_DEBOUNCE_MS,
        preloadBytesPerTrack: Long = PRELOAD_BYTES_PER_TRACK,
        isOfflineFilePresent: (String) -> Boolean = { false },
        onTrackUnavailable: (suspend (QueueTrack, Throwable?, MusicStreamResponse?) -> Unit)? = null
    ): Job {
        preloadJob?.cancel()
        val job = preloadScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val upcoming = selectUpcomingTracks(
                queue = queue,
                currentIndex = currentIndex,
                lookaheadCount = lookaheadCount,
                isRepeatAll = isRepeatAll,
                isOfflineFilePresent = isOfflineFilePresent
            )
            if (upcoming.isEmpty()) return@launch
            preloadTracks(
                tracks = upcoming,
                preloadBytesPerTrack = preloadBytesPerTrack,
                isOfflineFilePresent = isOfflineFilePresent,
                onTrackUnavailable = onTrackUnavailable
            )
        }
        preloadJob = job
        return job
    }

    /**
     * Resolves audio streams for [tracks] and pre-buffers the initial [preloadBytesPerTrack]
     * bytes of each progressive stream into ExoPlayer's cache on [Dispatchers.IO].
     */
    suspend fun preloadTracks(
        tracks: List<QueueTrack>,
        preloadBytesPerTrack: Long = PRELOAD_BYTES_PER_TRACK,
        isOfflineFilePresent: (String) -> Boolean = { false },
        onTrackUnavailable: (suspend (QueueTrack, Throwable?, MusicStreamResponse?) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        val uniqueCandidates = tracks
            .filter { it.videoId.isNotBlank() }
            .distinctBy { it.videoId }
            .filterNot { isOfflineFilePresent(it.videoId) }
        if (uniqueCandidates.isEmpty()) return@withContext

        val semaphore = Semaphore(2)
        coroutineScope {
            uniqueCandidates.map { candidate ->
                async {
                    semaphore.withPermit {
                        ensureActive()
                        val vid = candidate.videoId
                        val streamRes = try {
                            getAudioStreams(vid, candidate.title, candidate.artist)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            onTrackUnavailable?.invoke(candidate, e, null)
                            return@withPermit
                        }

                        if (streamRes.streams.isEmpty()) {
                            onTrackUnavailable?.invoke(candidate, null, streamRes)
                            return@withPermit
                        }

                        prebufferStreamResponse(
                            streamRes = streamRes,
                            preloadBytesPerTrack = preloadBytesPerTrack,
                            useStableCacheKey = true
                        )
                    }
                }
            }.awaitAll()
        }
        Unit
    }

    suspend fun prebufferStreamResponse(
        streamRes: MusicStreamResponse,
        preloadBytesPerTrack: Long = PRELOAD_BYTES_PER_TRACK,
        useStableCacheKey: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val ctx = cacheContext ?: return@withContext false
        val client = prebufferClient ?: return@withContext false
        if (preloadBytesPerTrack <= 0L) return@withContext false

        val progressiveOption = streamRes.streams.firstOrNull { opt ->
            !MediaCacheProvider.isAdaptiveManifestUrl(opt.url, opt.mimeType)
        } ?: return@withContext false

        val customKey = if (useStableCacheKey) {
            MediaCacheProvider.buildStableCacheKey(
                videoId = streamRes.videoId,
                itag = progressiveOption.itag,
                mimeType = progressiveOption.mimeType
            )
        } else {
            null
        }
        var abortHook: (() -> Unit)? = null
        val completionHandle = coroutineContext[Job]?.invokeOnCompletion { abortHook?.invoke() }
        try {
            MediaCacheProvider.prebufferStream(
                context = ctx,
                streamHttpClient = client,
                streamUrl = progressiveOption.url,
                bytesToPreload = preloadBytesPerTrack,
                shouldContinue = { coroutineContext.isActive },
                customCacheKey = customKey,
                registerAbortHook = { hook ->
                    abortHook = hook
                    if (!coroutineContext.isActive) hook()
                }
            )
        } finally {
            completionHandle?.dispose()
        }
    }

    suspend fun cacheFullTrackStream(
        videoId: String,
        option: MusicAudioStreamOption,
        priorityStartPositionMs: Long = 0L,
        trackDurationMs: Long = 0L
    ): Boolean = withContext(Dispatchers.IO) {
        val ctx = cacheContext ?: return@withContext false
        val client = prebufferClient ?: return@withContext false
        if (videoId.isBlank() || option.url.isBlank()) return@withContext false
        if (MediaCacheProvider.isAdaptiveManifestUrl(option.url, option.mimeType)) return@withContext false

        val stableKey = MediaCacheProvider.buildStableCacheKey(
            videoId = videoId,
            itag = option.itag,
            mimeType = option.mimeType
        )
        var abortHook: (() -> Unit)? = null
        val completionHandle = coroutineContext[Job]?.invokeOnCompletion { abortHook?.invoke() }
        try {
            MediaCacheProvider.cacheFullStream(
                context = ctx,
                streamHttpClient = client,
                streamUrl = option.url,
                customCacheKey = stableKey,
                priorityStartPositionMs = priorityStartPositionMs,
                trackDurationMs = trackDurationMs,
                shouldContinue = { coroutineContext.isActive },
                registerAbortHook = { hook ->
                    abortHook = hook
                    if (!coroutineContext.isActive) hook()
                }
            )
        } finally {
            completionHandle?.dispose()
        }
    }

    fun isTrackFullyCached(cacheKey: String): Boolean {
        val ctx = cacheContext ?: return false
        return MediaCacheProvider.isKeyFullyCached(ctx, cacheKey)
    }

    fun selectUpcomingTracks(
        queue: List<QueueTrack>,
        currentIndex: Int,
        lookaheadCount: Int = DEFAULT_PRELOAD_LOOKAHEAD,
        isRepeatAll: Boolean = false,
        isOfflineFilePresent: (String) -> Boolean = { false }
    ): List<QueueTrack> {
        if (queue.size <= 1 || currentIndex !in queue.indices || lookaheadCount <= 0) {
            return emptyList()
        }
        val selected = mutableListOf<QueueTrack>()
        val seenIds = HashSet<String>()
        queue[currentIndex].videoId.takeIf { it.isNotBlank() }?.let { seenIds.add(it) }

        val maxOffsets = minOf(lookaheadCount, queue.size - 1)
        for (offset in 1..maxOffsets) {
            val rawIdx = currentIndex + offset
            val idx = if (rawIdx < queue.size) {
                rawIdx
            } else if (isRepeatAll) {
                rawIdx % queue.size
            } else {
                break
            }
            if (idx == currentIndex) continue
            val candidate = queue.getOrNull(idx) ?: continue
            if (candidate.videoId.isBlank() || !seenIds.add(candidate.videoId)) continue
            if (isOfflineFilePresent(candidate.videoId)) continue
            selected.add(candidate)
        }
        return selected
    }
}
