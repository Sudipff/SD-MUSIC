package com.sdmusic.app.data.repository

import com.sdmusic.app.data.cache.CachedHomeFeedSnapshot
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.personalization.UserTasteProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MusicRepository(
    private val api: MusicApiClient = MusicApiClient()
) {
    private val diskCacheStore: DiscoveryDiskCacheStore?
        get() = api.diskCacheStore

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

    suspend fun getSyncedLyrics(
        title: String,
        artist: String = "",
        videoId: String = "",
        preferredProvider: LyricsProviderPreference = LyricsProviderPreference.AUTO
    ): MusicLyricsResponse = withContext(Dispatchers.IO) {
        api.getSyncedLyrics(title, artist, videoId, preferredProvider)
    }
}
