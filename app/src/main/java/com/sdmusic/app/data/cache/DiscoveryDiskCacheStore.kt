package com.sdmusic.app.data.cache

import android.util.Log
import com.sdmusic.app.data.model.MusicAlbumDetails
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicAlbumTrack
import com.sdmusic.app.data.model.MusicArtistDetails
import com.sdmusic.app.data.model.MusicArtistMetadataCard
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicDiscoverResponse
import com.sdmusic.app.data.model.MusicDiscoverSpotlight
import com.sdmusic.app.data.model.MusicHomeShelf
import com.sdmusic.app.data.model.MusicHomeShelfId
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicPlaylistDetails
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.MusicSearchSource
import com.sdmusic.app.data.model.MusicTrackMetadataCard
import com.sdmusic.app.data.model.MusicTrackMetadataResponse
import com.sdmusic.app.data.model.RecommendationBatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class CachedHomeFeedSnapshot(
    val feedKey: String,
    val discover: MusicDiscoverResponse,
    val spotlightTracks: List<MusicSearchItem> = emptyList(),
    val spotlightNextPage: Int? = 1,
    val spotlightHasMore: Boolean = true,
    val recBatches: List<RecommendationBatch> = emptyList(),
    val recNextPage: Int? = 1,
    val recHasMore: Boolean = true,
    val spotlightMetadata: MusicTrackMetadataResponse? = null,
    val tasteSummary: String? = null,
    val cachedAtMs: Long = System.currentTimeMillis()
)

/**
 * Persistent JSON disk cache for Home discovery feeds, track/artist metadata,
 * albums, artists, and playlists.
 *
 * Ensures a cache-first startup strategy: once data is displayed and cached,
 * subsequent app launches load directly from disk without network requests until
 * the user explicitly triggers a manual refresh (or navigates to uncached data).
 */
class DiscoveryDiskCacheStore(
    private val cacheRootDir: File
) {
    private val homeMutex = Mutex()
    private val metadataMutex = Mutex()
    private val albumMutex = Mutex()
    private val artistMutex = Mutex()
    private val playlistMutex = Mutex()

    private val homeDir: File by lazy { File(cacheRootDir, "home_feeds").apply { mkdirs() } }
    private val metadataDir: File by lazy { File(cacheRootDir, "track_meta").apply { mkdirs() } }
    private val albumDir: File by lazy { File(cacheRootDir, "albums").apply { mkdirs() } }
    private val artistDir: File by lazy { File(cacheRootDir, "artists").apply { mkdirs() } }
    private val playlistDir: File by lazy { File(cacheRootDir, "playlists").apply { mkdirs() } }

    suspend fun loadHomeFeed(feedKey: String): CachedHomeFeedSnapshot? = withContext(Dispatchers.IO) {
        homeMutex.withLock {
            val file = File(homeDir, "home_${hashKey(feedKey)}.json")
            if (!file.exists()) return@withLock null
            runCatching {
                val json = readJsonFileSafe(file) ?: return@withLock null
                decodeHomeSnapshot(json)
            }.onFailure { err ->
                runCatching { file.delete() }
                Log.w(TAG, "Failed to decode cached home feed for key=$feedKey", err)
            }.getOrNull()
        }
    }

    suspend fun saveHomeFeed(snapshot: CachedHomeFeedSnapshot) = withContext(Dispatchers.IO) {
        homeMutex.withLock {
            val file = File(homeDir, "home_${hashKey(snapshot.feedKey)}.json")
            writeJsonAtomic(file, encodeHomeSnapshot(snapshot))
            pruneCacheDirIfNeeded(homeDir, maxFiles = MAX_HOME_CACHE_FILES, maxAgeMs = MAX_CACHE_AGE_MS)
        }
    }

    suspend fun updateHomeFeed(
        feedKey: String,
        transform: (CachedHomeFeedSnapshot) -> CachedHomeFeedSnapshot
    ) = withContext(Dispatchers.IO) {
        homeMutex.withLock {
            val file = File(homeDir, "home_${hashKey(feedKey)}.json")
            if (!file.exists()) return@withLock
            val current = runCatching {
                val json = readJsonFileSafe(file) ?: return@runCatching null
                decodeHomeSnapshot(json)
            }.getOrNull() ?: return@withLock
            val updated = transform(current)
            writeJsonAtomic(file, encodeHomeSnapshot(updated))
        }
    }

    fun totalSizeBytes(): Long {
        if (!cacheRootDir.exists()) return 0L
        return runCatching {
            cacheRootDir.walkTopDown()
                .filter { it.isFile }
                .sumOf { it.length() }
        }.getOrDefault(0L)
    }

    fun evictableFiles(): List<Pair<File, Long>> {
        if (!cacheRootDir.exists()) return emptyList()
        return runCatching {
            cacheRootDir.walkTopDown()
                .filter { it.isFile && it.name.endsWith(".json") }
                .map { it to it.lastModified() }
                .toList()
        }.getOrDefault(emptyList())
    }

    suspend fun deleteEvictedFiles(targets: Set<File>): Long = withContext(Dispatchers.IO) {
        if (targets.isEmpty() || !cacheRootDir.exists()) return@withContext 0L
        homeMutex.withLock {
            metadataMutex.withLock {
                albumMutex.withLock {
                    artistMutex.withLock {
                        playlistMutex.withLock {
                            var freed = 0L
                            for (file in targets) {
                                if (!file.isFile) continue
                                val len = file.length()
                                if (runCatching { file.delete() }.getOrDefault(false)) {
                                    freed += len
                                }
                            }
                            freed
                        }
                    }
                }
            }
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        homeMutex.withLock {
            metadataMutex.withLock {
                albumMutex.withLock {
                    artistMutex.withLock {
                        playlistMutex.withLock {
                            listOf(homeDir, metadataDir, albumDir, artistDir, playlistDir).forEach { dir ->
                                dir.listFiles()?.forEach { file ->
                                    runCatching { file.deleteRecursively() }
                                }
                                dir.mkdirs()
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun loadTrackMetadata(videoId: String): MusicTrackMetadataResponse? = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) return@withContext null
        metadataMutex.withLock {
            val file = File(metadataDir, "meta_${hashKey(cleanId)}.json")
            if (!file.exists()) return@withLock null
            runCatching {
                val json = readJsonFileSafe(file) ?: return@withLock null
                decodeTrackMetadataResponse(json)
            }.onFailure { err ->
                runCatching { file.delete() }
                Log.w(TAG, "Failed to decode cached track metadata $cleanId", err)
            }.getOrNull()
        }
    }

    suspend fun saveTrackMetadata(response: MusicTrackMetadataResponse) = withContext(Dispatchers.IO) {
        val cleanId = response.videoId.trim()
        if (cleanId.isEmpty()) return@withContext
        metadataMutex.withLock {
            val file = File(metadataDir, "meta_${hashKey(cleanId)}.json")
            writeJsonAtomic(file, encodeTrackMetadataResponse(response))
            pruneCacheDirIfNeeded(metadataDir, maxFiles = MAX_DETAIL_CACHE_FILES, maxAgeMs = MAX_CACHE_AGE_MS)
        }
    }

    suspend fun loadAlbum(browseId: String): MusicAlbumDetails? = withContext(Dispatchers.IO) {
        val cleanId = browseId.trim()
        if (cleanId.isEmpty()) return@withContext null
        albumMutex.withLock {
            val file = File(albumDir, "album_${hashKey(cleanId)}.json")
            if (!file.exists()) return@withLock null
            runCatching {
                val json = readJsonFileSafe(file) ?: return@withLock null
                decodeAlbumDetails(json)
            }.onFailure {
                runCatching { file.delete() }
            }.getOrNull()
        }
    }

    suspend fun saveAlbum(details: MusicAlbumDetails) = withContext(Dispatchers.IO) {
        val cleanId = details.browseId.trim()
        if (cleanId.isEmpty()) return@withContext
        albumMutex.withLock {
            val file = File(albumDir, "album_${hashKey(cleanId)}.json")
            writeJsonAtomic(file, encodeAlbumDetails(details))
            pruneCacheDirIfNeeded(albumDir, maxFiles = MAX_DETAIL_CACHE_FILES, maxAgeMs = MAX_CACHE_AGE_MS)
        }
    }

    suspend fun loadArtist(browseId: String): MusicArtistDetails? = withContext(Dispatchers.IO) {
        val cleanId = browseId.trim()
        if (cleanId.isEmpty()) return@withContext null
        artistMutex.withLock {
            val file = File(artistDir, "artist_${hashKey(cleanId)}.json")
            if (!file.exists()) return@withLock null
            runCatching {
                val json = readJsonFileSafe(file) ?: return@withLock null
                decodeArtistDetails(json)
            }.onFailure {
                runCatching { file.delete() }
            }.getOrNull()
        }
    }

    suspend fun saveArtist(details: MusicArtistDetails) = withContext(Dispatchers.IO) {
        val cleanId = details.browseId.trim()
        if (cleanId.isEmpty()) return@withContext
        artistMutex.withLock {
            val file = File(artistDir, "artist_${hashKey(cleanId)}.json")
            writeJsonAtomic(file, encodeArtistDetails(details))
            pruneCacheDirIfNeeded(artistDir, maxFiles = MAX_DETAIL_CACHE_FILES, maxAgeMs = MAX_CACHE_AGE_MS)
        }
    }

    suspend fun loadPlaylist(playlistId: String): MusicPlaylistDetails? = withContext(Dispatchers.IO) {
        val cleanId = playlistId.removePrefix("VL").trim()
        if (cleanId.isEmpty()) return@withContext null
        playlistMutex.withLock {
            val file = File(playlistDir, "playlist_${hashKey(cleanId)}.json")
            if (!file.exists()) return@withLock null
            runCatching {
                val json = readJsonFileSafe(file) ?: return@withLock null
                decodePlaylistDetails(json)
            }.onFailure {
                runCatching { file.delete() }
            }.getOrNull()
        }
    }

    suspend fun savePlaylist(details: MusicPlaylistDetails) = withContext(Dispatchers.IO) {
        val cleanId = details.playlistId.removePrefix("VL").trim()
        if (cleanId.isEmpty()) return@withContext
        playlistMutex.withLock {
            val file = File(playlistDir, "playlist_${hashKey(cleanId)}.json")
            writeJsonAtomic(file, encodePlaylistDetails(details))
            pruneCacheDirIfNeeded(playlistDir, maxFiles = MAX_DETAIL_CACHE_FILES, maxAgeMs = MAX_CACHE_AGE_MS)
        }
    }

    private fun pruneCacheDirIfNeeded(dir: File, maxFiles: Int, maxAgeMs: Long) {
        runCatching {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
            val cutoff = System.currentTimeMillis() - maxAgeMs
            val fresh = mutableListOf<File>()
            for (f in files) {
                if (f.lastModified() in 1L until cutoff) {
                    f.delete()
                } else {
                    fresh.add(f)
                }
            }
            if (fresh.size > maxFiles) {
                fresh.sortBy { it.lastModified() }
                val excess = fresh.size - maxFiles
                for (i in 0 until excess) {
                    fresh[i].delete()
                }
            }
        }
    }

    private fun readJsonFileSafe(file: File): JSONObject? {
        if (!file.isFile) return null
        val sizeBytes = runCatching { file.length() }.getOrDefault(0L)
        if (sizeBytes <= 0L || sizeBytes > MAX_CACHE_FILE_BYTES) {
            runCatching { file.delete() }
            return null
        }
        return JSONObject(file.readText())
    }

    private fun writeJsonAtomic(target: File, obj: JSONObject) {
        val parent = target.parentFile ?: return
        val temp = File(parent, "${target.name}.tmp")
        runCatching {
            parent.mkdirs()
            val serialized = obj.toString()
            temp.writeText(serialized)
            if (!temp.renameTo(target)) {
                target.writeText(serialized)
                runCatching { temp.delete() }
            }
        }.onFailure { err ->
            runCatching { temp.delete() }
            Log.w(TAG, "Failed writing disk cache file ${target.name}", err)
        }
    }

    private fun hashKey(raw: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(32)
    }

    // -------------------------------------------------------------------------
    // JSON Codecs
    // -------------------------------------------------------------------------

    private fun encodeHomeSnapshot(s: CachedHomeFeedSnapshot): JSONObject = JSONObject().apply {
        put("feedKey", s.feedKey)
        put("discover", encodeDiscoverResponse(s.discover))
        put("spotlightTracks", encodeSearchItems(s.spotlightTracks))
        put("spotlightNextPage", s.spotlightNextPage ?: JSONObject.NULL)
        put("spotlightHasMore", s.spotlightHasMore)
        put("recBatches", JSONArray().apply {
            s.recBatches.forEach { batch ->
                put(JSONObject().apply {
                    put("page", batch.page)
                    put("label", batch.label)
                    put("items", encodeSearchItems(batch.items))
                })
            }
        })
        put("recNextPage", s.recNextPage ?: JSONObject.NULL)
        put("recHasMore", s.recHasMore)
        put("spotlightMetadata", s.spotlightMetadata?.let(::encodeTrackMetadataResponse) ?: JSONObject.NULL)
        put("tasteSummary", s.tasteSummary ?: JSONObject.NULL)
        put("cachedAtMs", s.cachedAtMs)
    }

    private fun decodeHomeSnapshot(obj: JSONObject): CachedHomeFeedSnapshot {
        val batchesArr = obj.optJSONArray("recBatches")
        val batches = buildList {
            if (batchesArr != null) {
                for (i in 0 until batchesArr.length()) {
                    val b = batchesArr.optJSONObject(i) ?: continue
                    add(
                        RecommendationBatch(
                            page = b.optInt("page", i + 1),
                            label = b.optString("label", "More mixes"),
                            items = decodeSearchItems(b.optJSONArray("items"))
                        )
                    )
                }
            }
        }
        return CachedHomeFeedSnapshot(
            feedKey = obj.optString("feedKey", ""),
            discover = decodeDiscoverResponse(obj.getJSONObject("discover")),
            spotlightTracks = decodeSearchItems(obj.optJSONArray("spotlightTracks")),
            spotlightNextPage = obj.optIntOrNull("spotlightNextPage"),
            spotlightHasMore = obj.optBoolean("spotlightHasMore", true),
            recBatches = batches,
            recNextPage = obj.optIntOrNull("recNextPage"),
            recHasMore = obj.optBoolean("recHasMore", true),
            spotlightMetadata = obj.optJSONObject("spotlightMetadata")?.let(::decodeTrackMetadataResponse),
            tasteSummary = obj.optStringOrNull("tasteSummary"),
            cachedAtMs = obj.optLong("cachedAtMs", System.currentTimeMillis())
        )
    }

    private fun encodeDiscoverResponse(r: MusicDiscoverResponse): JSONObject = JSONObject().apply {
        put("source", r.source.apiValue)
        put("page", r.page)
        put("hasMore", r.hasMore)
        put("nextPage", r.nextPage ?: JSONObject.NULL)
        put("categoryLabel", r.categoryLabel)
        put("mood", r.mood)
        put("languages", JSONArray(r.languages))
        put("songMixes", encodeSearchItems(r.songMixes))
        put("homeSections", JSONArray().apply {
            r.homeSections.forEach { shelf ->
                put(JSONObject().apply {
                    put("id", shelf.id.id)
                    put("title", shelf.title)
                    put("items", encodeSearchItems(shelf.items))
                })
            }
        })
        put("trending", encodeSearchItems(r.trending))
        put("recommendations", encodeSearchItems(r.recommendations))
        put("generatedAt", r.generatedAt)
        put("spotlight", r.spotlight?.let { sp ->
            JSONObject().apply {
                put("eyebrow", sp.eyebrow)
                put("headline", sp.headline)
                put("description", sp.description)
                put("track", encodeSearchItem(sp.track))
                put("moodLabel", sp.moodLabel)
            }
        } ?: JSONObject.NULL)
        put("quickPicks", encodeSearchItems(r.quickPicks))
        put("featuredArtists", encodeSearchItems(r.featuredArtists))
    }

    private fun decodeDiscoverResponse(obj: JSONObject): MusicDiscoverResponse {
        val langArr = obj.optJSONArray("languages")
        val langs = buildList {
            if (langArr != null) {
                for (i in 0 until langArr.length()) {
                    langArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        val shelvesArr = obj.optJSONArray("homeSections")
        val shelves = buildList {
            if (shelvesArr != null) {
                for (i in 0 until shelvesArr.length()) {
                    val sObj = shelvesArr.optJSONObject(i) ?: continue
                    val idRaw = sObj.optString("id", "speed-dial")
                    val shelfId = MusicHomeShelfId.entries.firstOrNull { it.id == idRaw } ?: MusicHomeShelfId.SPEED_DIAL
                    add(
                        MusicHomeShelf(
                            id = shelfId,
                            title = sObj.optString("title", "Mixes"),
                            items = decodeSearchItems(sObj.optJSONArray("items"))
                        )
                    )
                }
            }
        }
        val spotlightObj = obj.optJSONObject("spotlight")?.let { sp ->
            val trackObj = sp.optJSONObject("track")
            if (trackObj != null) {
                MusicDiscoverSpotlight(
                    eyebrow = sp.optString("eyebrow", ""),
                    headline = sp.optString("headline", ""),
                    description = sp.optString("description", ""),
                    track = decodeSearchItem(trackObj),
                    moodLabel = sp.optString("moodLabel", "All")
                )
            } else null
        }

        return MusicDiscoverResponse(
            source = MusicSearchSource.fromValue(obj.optString("source", "ytmusic")),
            page = obj.optInt("page", 0),
            hasMore = obj.optBoolean("hasMore", true),
            nextPage = obj.optIntOrNull("nextPage"),
            categoryLabel = obj.optString("categoryLabel", "Song mixes"),
            mood = obj.optString("mood", "All"),
            languages = langs,
            songMixes = decodeSearchItems(obj.optJSONArray("songMixes")),
            homeSections = shelves,
            trending = decodeSearchItems(obj.optJSONArray("trending")),
            recommendations = decodeSearchItems(obj.optJSONArray("recommendations")),
            generatedAt = obj.optLong("generatedAt", System.currentTimeMillis()),
            spotlight = spotlightObj,
            quickPicks = decodeSearchItems(obj.optJSONArray("quickPicks")),
            featuredArtists = decodeSearchItems(obj.optJSONArray("featuredArtists"))
        )
    }

    private fun encodeTrackMetadataResponse(r: MusicTrackMetadataResponse): JSONObject = JSONObject().apply {
        put("videoId", r.videoId)
        put("fetchedAt", r.fetchedAt)
        put("track", JSONObject().apply {
            put("videoId", r.track.videoId)
            put("title", r.track.title)
            put("subtitle", r.track.subtitle)
            put("artists", encodeArtistRefs(r.track.artists))
            put("album", r.track.album?.let(::encodeAlbumRef) ?: JSONObject.NULL)
            put("duration", r.track.duration ?: JSONObject.NULL)
            put("durationSeconds", r.track.durationSeconds ?: JSONObject.NULL)
            put("thumbnail", r.track.thumbnail)
            put("releaseYear", r.track.releaseYear ?: JSONObject.NULL)
            put("views", r.track.views ?: JSONObject.NULL)
            put("lyricsAvailable", r.track.lyricsAvailable)
            put("lyricsBrowseId", r.track.lyricsBrowseId ?: JSONObject.NULL)
        })
        put("artist", r.artist?.let { a ->
            JSONObject().apply {
                put("browseId", a.browseId)
                put("name", a.name)
                put("thumbnail", a.thumbnail)
                put("subscribers", a.subscribers ?: JSONObject.NULL)
                put("description", a.description ?: JSONObject.NULL)
                put("topSongs", encodeSearchItems(a.topSongs))
                put("albums", encodeSearchItems(a.albums))
                put("singles", encodeSearchItems(a.singles))
                put("relatedArtists", encodeSearchItems(a.relatedArtists))
            }
        } ?: JSONObject.NULL)
        put("album", r.album?.let(::encodeAlbumDetails) ?: JSONObject.NULL)
        put("relatedTracks", encodeSearchItems(r.relatedTracks))
    }

    private fun decodeTrackMetadataResponse(obj: JSONObject): MusicTrackMetadataResponse {
        val tObj = obj.getJSONObject("track")
        val trackCard = MusicTrackMetadataCard(
            videoId = tObj.optString("videoId", ""),
            title = tObj.optString("title", ""),
            subtitle = tObj.optString("subtitle", ""),
            artists = decodeArtistRefs(tObj.optJSONArray("artists")),
            album = tObj.optJSONObject("album")?.let(::decodeAlbumRef),
            duration = tObj.optStringOrNull("duration"),
            durationSeconds = tObj.optIntOrNull("durationSeconds"),
            thumbnail = tObj.optString("thumbnail", ""),
            releaseYear = tObj.optStringOrNull("releaseYear"),
            views = tObj.optStringOrNull("views"),
            lyricsAvailable = tObj.optBoolean("lyricsAvailable", false),
            lyricsBrowseId = tObj.optStringOrNull("lyricsBrowseId")
        )
        val artistCard = obj.optJSONObject("artist")?.let { a ->
            MusicArtistMetadataCard(
                browseId = a.optString("browseId", ""),
                name = a.optString("name", ""),
                thumbnail = a.optString("thumbnail", ""),
                subscribers = a.optStringOrNull("subscribers"),
                description = a.optStringOrNull("description"),
                topSongs = decodeSearchItems(a.optJSONArray("topSongs")),
                albums = decodeSearchItems(a.optJSONArray("albums")),
                singles = decodeSearchItems(a.optJSONArray("singles")),
                relatedArtists = decodeSearchItems(a.optJSONArray("relatedArtists"))
            )
        }
        return MusicTrackMetadataResponse(
            videoId = obj.optString("videoId", trackCard.videoId),
            fetchedAt = obj.optLong("fetchedAt", System.currentTimeMillis()),
            track = trackCard,
            artist = artistCard,
            album = obj.optJSONObject("album")?.let(::decodeAlbumDetails),
            relatedTracks = decodeSearchItems(obj.optJSONArray("relatedTracks"))
        )
    }

    private fun encodeAlbumDetails(d: MusicAlbumDetails): JSONObject = JSONObject().apply {
        put("browseId", d.browseId)
        put("audioPlaylistId", d.audioPlaylistId ?: JSONObject.NULL)
        put("title", d.title)
        put("subtitle", d.subtitle)
        put("artists", encodeArtistRefs(d.artists))
        put("year", d.year ?: JSONObject.NULL)
        put("trackCount", d.trackCount ?: JSONObject.NULL)
        put("duration", d.duration ?: JSONObject.NULL)
        put("description", d.description ?: JSONObject.NULL)
        put("thumbnail", d.thumbnail)
        put("tracks", encodeAlbumTracks(d.tracks))
    }

    private fun decodeAlbumDetails(obj: JSONObject): MusicAlbumDetails = MusicAlbumDetails(
        browseId = obj.optString("browseId", ""),
        audioPlaylistId = obj.optStringOrNull("audioPlaylistId"),
        title = obj.optString("title", "Album"),
        subtitle = obj.optString("subtitle", ""),
        artists = decodeArtistRefs(obj.optJSONArray("artists")),
        year = obj.optStringOrNull("year"),
        trackCount = obj.optStringOrNull("trackCount"),
        duration = obj.optStringOrNull("duration"),
        description = obj.optStringOrNull("description"),
        thumbnail = obj.optString("thumbnail", ""),
        tracks = decodeAlbumTracks(obj.optJSONArray("tracks"))
    )

    private fun encodeArtistDetails(d: MusicArtistDetails): JSONObject = JSONObject().apply {
        put("browseId", d.browseId)
        put("name", d.name)
        put("description", d.description ?: JSONObject.NULL)
        put("subscribers", d.subscribers ?: JSONObject.NULL)
        put("thumbnail", d.thumbnail)
        put("topSongs", encodeSearchItems(d.topSongs))
        put("albums", encodeSearchItems(d.albums))
        put("singles", encodeSearchItems(d.singles))
        put("videos", encodeSearchItems(d.videos))
        put("playlists", encodeSearchItems(d.playlists))
        put("relatedArtists", encodeSearchItems(d.relatedArtists))
    }

    private fun decodeArtistDetails(obj: JSONObject): MusicArtistDetails = MusicArtistDetails(
        browseId = obj.optString("browseId", ""),
        name = obj.optString("name", "Artist"),
        description = obj.optStringOrNull("description"),
        subscribers = obj.optStringOrNull("subscribers"),
        thumbnail = obj.optString("thumbnail", ""),
        topSongs = decodeSearchItems(obj.optJSONArray("topSongs")),
        albums = decodeSearchItems(obj.optJSONArray("albums")),
        singles = decodeSearchItems(obj.optJSONArray("singles")),
        videos = decodeSearchItems(obj.optJSONArray("videos")),
        playlists = decodeSearchItems(obj.optJSONArray("playlists")),
        relatedArtists = decodeSearchItems(obj.optJSONArray("relatedArtists"))
    )

    private fun encodePlaylistDetails(d: MusicPlaylistDetails): JSONObject = JSONObject().apply {
        put("playlistId", d.playlistId)
        put("browseId", d.browseId)
        put("title", d.title)
        put("author", d.author ?: JSONObject.NULL)
        put("description", d.description ?: JSONObject.NULL)
        put("trackCount", d.trackCount ?: JSONObject.NULL)
        put("duration", d.duration ?: JSONObject.NULL)
        put("thumbnail", d.thumbnail)
        put("tracks", encodeAlbumTracks(d.tracks))
    }

    private fun decodePlaylistDetails(obj: JSONObject): MusicPlaylistDetails = MusicPlaylistDetails(
        playlistId = obj.optString("playlistId", ""),
        browseId = obj.optString("browseId", ""),
        title = obj.optString("title", "Playlist"),
        author = obj.optStringOrNull("author"),
        description = obj.optStringOrNull("description"),
        trackCount = obj.optStringOrNull("trackCount"),
        duration = obj.optStringOrNull("duration"),
        thumbnail = obj.optString("thumbnail", ""),
        tracks = decodeAlbumTracks(obj.optJSONArray("tracks"))
    )

    private fun encodeSearchItems(items: List<MusicSearchItem>): JSONArray = JSONArray().apply {
        items.forEach { put(encodeSearchItem(it)) }
    }

    private fun decodeSearchItems(arr: JSONArray?): List<MusicSearchItem> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { add(decodeSearchItem(it)) }
            }
        }
    }

    private fun encodeSearchItem(item: MusicSearchItem): JSONObject = JSONObject().apply {
        put("type", item.type.name)
        put("videoId", item.videoId ?: JSONObject.NULL)
        put("browseId", item.browseId ?: JSONObject.NULL)
        put("playlistId", item.playlistId ?: JSONObject.NULL)
        put("title", item.title)
        put("subtitle", item.subtitle)
        put("artists", encodeArtistRefs(item.artists))
        put("album", item.album?.let(::encodeAlbumRef) ?: JSONObject.NULL)
        put("duration", item.duration ?: JSONObject.NULL)
        put("durationSeconds", item.durationSeconds ?: JSONObject.NULL)
        put("thumbnail", item.thumbnail)
        put("year", item.year ?: JSONObject.NULL)
        put("trackCount", item.trackCount ?: JSONObject.NULL)
        put("views", item.views ?: JSONObject.NULL)
        put("isExplicit", item.isExplicit)
    }

    private fun decodeSearchItem(obj: JSONObject): MusicSearchItem {
        val typeName = obj.optString("type", MusicItemType.SONG.name)
        val itemType = runCatching { MusicItemType.valueOf(typeName) }.getOrDefault(MusicItemType.SONG)
        return MusicSearchItem(
            type = itemType,
            videoId = obj.optStringOrNull("videoId"),
            browseId = obj.optStringOrNull("browseId"),
            playlistId = obj.optStringOrNull("playlistId"),
            title = obj.optString("title", ""),
            subtitle = obj.optString("subtitle", ""),
            artists = decodeArtistRefs(obj.optJSONArray("artists")),
            album = obj.optJSONObject("album")?.let(::decodeAlbumRef),
            duration = obj.optStringOrNull("duration"),
            durationSeconds = obj.optIntOrNull("durationSeconds"),
            thumbnail = obj.optString("thumbnail", ""),
            year = obj.optStringOrNull("year"),
            trackCount = obj.optStringOrNull("trackCount"),
            views = obj.optStringOrNull("views"),
            isExplicit = obj.optBoolean("isExplicit", false)
        )
    }

    private fun encodeAlbumTracks(tracks: List<MusicAlbumTrack>): JSONArray = JSONArray().apply {
        tracks.forEach { t ->
            put(JSONObject().apply {
                put("videoId", t.videoId)
                put("title", t.title)
                put("artists", encodeArtistRefs(t.artists))
                put("duration", t.duration ?: JSONObject.NULL)
                put("durationSeconds", t.durationSeconds ?: JSONObject.NULL)
                put("trackNumber", t.trackNumber ?: JSONObject.NULL)
                put("thumbnail", t.thumbnail)
                put("isExplicit", t.isExplicit)
            })
        }
    }

    private fun decodeAlbumTracks(arr: JSONArray?): List<MusicAlbumTrack> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val vid = t.optString("videoId", "").trim()
                if (vid.isEmpty()) continue
                add(
                    MusicAlbumTrack(
                        videoId = vid,
                        title = t.optString("title", ""),
                        artists = decodeArtistRefs(t.optJSONArray("artists")),
                        duration = t.optStringOrNull("duration"),
                        durationSeconds = t.optIntOrNull("durationSeconds"),
                        trackNumber = t.optIntOrNull("trackNumber"),
                        thumbnail = t.optString("thumbnail", ""),
                        isExplicit = t.optBoolean("isExplicit", false)
                    )
                )
            }
        }
    }

    private fun encodeArtistRefs(refs: List<MusicArtistRef>): JSONArray = JSONArray().apply {
        refs.forEach { ref ->
            put(JSONObject().apply {
                put("name", ref.name)
                put("browseId", ref.browseId ?: JSONObject.NULL)
            })
        }
    }

    private fun decodeArtistRefs(arr: JSONArray?): List<MusicArtistRef> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val name = r.optString("name", "").trim()
                if (name.isEmpty()) continue
                add(MusicArtistRef(name = name, browseId = r.optStringOrNull("browseId")))
            }
        }
    }

    private fun encodeAlbumRef(ref: MusicAlbumRef): JSONObject = JSONObject().apply {
        put("name", ref.name)
        put("browseId", ref.browseId ?: JSONObject.NULL)
    }

    private fun decodeAlbumRef(obj: JSONObject): MusicAlbumRef = MusicAlbumRef(
        name = obj.optString("name", ""),
        browseId = obj.optStringOrNull("browseId")
    )

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)

    private companion object {
        private const val TAG = "DiscoveryDiskCache"
        private const val MAX_HOME_CACHE_FILES = 24
        private const val MAX_DETAIL_CACHE_FILES = 150
        private const val MAX_CACHE_AGE_MS = 14L * 24L * 60L * 60L * 1000L
        private const val MAX_CACHE_FILE_BYTES = 16L * 1024L * 1024L
    }
}
