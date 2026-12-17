package com.sdmusic.app.data.repository

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import com.sdmusic.app.data.cache.CachedHomeFeedSnapshot
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.personalization.UserTasteProfile
import com.sdmusic.app.player.MediaCacheProvider
import com.sdmusic.app.player.MusicPlayerController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

class MusicRepository(
    private val api: MusicApiClient = MusicApiClient(),
    private val appContext: Context? = null,
    private val streamHttpClient: OkHttpClient? = null
) {
    companion object {
        const val DEFAULT_PRELOAD_LOOKAHEAD = 3
        const val PRELOAD_BYTES_PER_TRACK = 512L * 1024L
        private const val PRELOAD_DEBOUNCE_MS = 350L
    }

    private val diskCacheStore: DiscoveryDiskCacheStore?
        get() = api.diskCacheStore

    private val preloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var preloadJob: Job? = null

    @OptIn(UnstableApi::class)
    private val cacheDataSourceFactory: CacheDataSource.Factory? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val ctx = appContext ?: return@lazy null
        MediaCacheProvider.createCacheDataSourceFactory(
            context = ctx.applicationContext,
            streamHttpClient = MediaCacheProvider.buildStreamHttpClient(streamHttpClient)
        )
    }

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
            onSection = onSection
        )
    }

    suspend fun getSongDetails(videoId: String): MusicSongDetails = withContext(Dispatchers.IO) {
        api.getSongDetails(videoId)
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
        bypassCache: Boolean = false
    ): MusicStreamResponse = withContext(Dispatchers.IO) {
        api.getAudioStreamsForVideo(videoId, hintTitle, hintArtist, bypassCache)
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
        val seenIds = HashSet<String>()
        for (candidate in tracks) {
            ensureActive()
            val vid = candidate.videoId
            if (vid.isBlank() || !seenIds.add(vid)) continue
            if (isOfflineFilePresent(vid)) continue

            val streamRes = try {
                getAudioStreams(vid, candidate.title, candidate.artist)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onTrackUnavailable?.invoke(candidate, e, null)
                continue
            }

            if (streamRes.streams.isEmpty()) {
                onTrackUnavailable?.invoke(candidate, null, streamRes)
                continue
            }

            val primaryOption = streamRes.streams.firstOrNull { opt ->
                opt.source != StreamSourceType.NONE &&
                    opt.url.startsWith("http", ignoreCase = true)
            } ?: continue

            val isAdaptive = MusicPlayerController.resolveAdaptiveManifestMimeType(
                mimeType = primaryOption.mimeType,
                url = primaryOption.url
            ) != null
            if (!isAdaptive) {
                prebufferStreamToExoCache(
                    videoId = vid,
                    option = primaryOption,
                    preloadBytes = preloadBytesPerTrack
                )
            }
        }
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

    fun getCachedMediaBytes(
        videoId: String,
        bitrate: Int,
        source: StreamSourceType,
        length: Long = PRELOAD_BYTES_PER_TRACK
    ): Long {
        val ctx = appContext ?: return 0L
        val key = MediaCacheProvider.buildCacheKey(videoId, bitrate, source)
        return MediaCacheProvider.getCachedBytes(ctx, key, length)
    }

    @OptIn(UnstableApi::class)
    private suspend fun prebufferStreamToExoCache(
        videoId: String,
        option: MusicAudioStreamOption,
        preloadBytes: Long
    ) {
        val ctx = appContext ?: return
        val factory = cacheDataSourceFactory ?: return
        if (preloadBytes <= 0L) return

        val cacheKey = MediaCacheProvider.buildCacheKey(videoId, option.bitrate, option.source)
        if (MediaCacheProvider.getCachedBytes(ctx, cacheKey, preloadBytes) >= preloadBytes) {
            return
        }

        val dataSpec = DataSpec.Builder()
            .setUri(option.url)
            .setKey(cacheKey)
            .setPosition(0L)
            .setLength(preloadBytes)
            .build()

        val cacheDataSource = factory.createDataSourceForDownloading()
        val writer = CacheWriter(cacheDataSource, dataSpec, null, null)
        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                writer.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                writer.cache()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
        } finally {
            completionHandle?.dispose()
        }
    }
}
