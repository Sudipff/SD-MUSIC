package com.sdmusic.app.data.library

import android.content.Context
import android.util.Log
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.data.model.MusicAudioStreamOption
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "OfflineDownload"
private const val MIN_VALID_AUDIO_BYTES = 16_384L
private const val CHUNK_SIZE_BYTES = 512L * 1024L

/**
 * Downloads audio streams into app-private offline storage (`filesDir/offline_tracks`)
 * so saved tracks can be played completely offline from the Library without storage permissions.
 */
class OfflineDownloadManager(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val musicRepository: MusicRepository,
    private val libraryRepository: UserLibraryRepository
) {
    private val offlineDir: File by lazy {
        File(context.filesDir, "offline_tracks").apply { mkdirs() }
    }

    private val autoSaveDir: File by lazy {
        File(context.filesDir, AUTO_SAVE_DIR_NAME).apply { mkdirs() }
    }

    private val autoSaveMutex = Mutex()

    private val defaultUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val downloadHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val supportedExtensions = listOf("m4a", "mp3", "webm", "aac", "ogg", "opus", "audio")

    fun getLocalAudioFile(videoId: String): File? {
        val safeId = sanitizeId(videoId)
        for (dir in listOf(offlineDir, autoSaveDir)) {
            for (ext in supportedExtensions) {
                val candidate = File(dir, "$safeId.$ext")
                if (candidate.exists() && candidate.length() >= MIN_VALID_AUDIO_BYTES) {
                    return candidate
                }
            }
        }
        // Fallback to whatever path was recorded in UserLibraryRepository
        val savedPath = libraryRepository.state.value.offlineTracks
            .firstOrNull { it.track.videoId == videoId }
            ?.localPath
        if (!savedPath.isNullOrBlank()) {
            val savedFile = File(savedPath)
            if (savedFile.exists() && savedFile.length() >= MIN_VALID_AUDIO_BYTES) {
                return savedFile
            }
        }
        return null
    }

    fun getLocalArtworkFile(videoId: String): File? {
        val safeId = sanitizeId(videoId)
        for (dir in listOf(offlineDir, autoSaveDir)) {
            val file = File(dir, "$safeId.jpg")
            if (file.exists() && file.length() > 1_024L) {
                return file
            }
        }
        return null
    }

    fun isInAutoSaveDir(file: File): Boolean {
        val autoPath = runCatching { autoSaveDir.canonicalPath }.getOrElse { autoSaveDir.absolutePath }
        val filePath = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        return filePath.startsWith(autoPath + File.separator)
    }

    fun autoSaveCacheSizeBytes(): Long {
        if (!autoSaveDir.exists()) return 0L
        return runCatching {
            autoSaveDir.listFiles().orEmpty().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
    }

    /**
     * Copies a fully cached track from [MediaCacheProvider] into the separate 2 GB auto-save
     * downloads cache (`filesDir/sd_auto_saved_audio`) with zero extra audio network transfer,
     * registers it in Downloads, and enforces the 2 GB LRU cap strictly on auto-saved tracks.
     */
    suspend fun saveCachedTrackToAutoSave(
        track: QueueTrack,
        cacheKey: String,
        option: MusicAudioStreamOption? = null,
        maxBytes: Long = MAX_AUTO_SAVE_CACHE_BYTES
    ): Result<OfflineTrack> = withContext(Dispatchers.IO) {
        autoSaveMutex.withLock {
            val videoId = track.videoId
            val safeId = sanitizeId(videoId)
            // Keep manual permanent downloads untouched
            val manualFile = supportedExtensions
                .map { File(offlineDir, "$safeId.$it") }
                .firstOrNull { it.exists() && it.length() >= MIN_VALID_AUDIO_BYTES }
            if (manualFile != null) {
                val existingEntry = libraryRepository.state.value.offlineTracks
                    .firstOrNull { it.track.videoId == videoId }
                return@withLock Result.success(
                    existingEntry ?: OfflineTrack(
                        track = track,
                        localPath = manualFile.absolutePath,
                        sizeBytes = manualFile.length()
                    )
                )
            }

            // Already in auto-save cache: bump recency so LRU keeps recently listened songs
            val existingAutoFile = supportedExtensions
                .map { File(autoSaveDir, "$safeId.$it") }
                .firstOrNull { it.exists() && it.length() >= MIN_VALID_AUDIO_BYTES }
            if (existingAutoFile != null) {
                val now = System.currentTimeMillis()
                runCatching { existingAutoFile.setLastModified(now) }
                val localArt = File(autoSaveDir, "$safeId.jpg")
                    .takeIf { it.exists() && it.length() > 1_024L }
                    ?.let { android.net.Uri.fromFile(it).toString() }
                val updatedEntry = OfflineTrack(
                    track = track.copy(thumbnail = localArt ?: track.thumbnail),
                    localPath = existingAutoFile.absolutePath,
                    sizeBytes = existingAutoFile.length(),
                    downloadedAtMs = now
                )
                libraryRepository.saveOfflineTrack(updatedEntry)
                return@withLock Result.success(updatedEntry)
            }

            val ext = inferAudioExtension(option?.mimeType.orEmpty(), option?.url.orEmpty())
            val targetFile = File(autoSaveDir, "$safeId.$ext")
            val exportedBytes = MediaCacheProvider.exportCachedKeyToFile(context, cacheKey, targetFile)
            if (exportedBytes < MIN_VALID_AUDIO_BYTES || !targetFile.exists()) {
                runCatching { targetFile.delete() }
                return@withLock Result.failure(IllegalStateException("Track is not fully cached"))
            }

            val now = System.currentTimeMillis()
            runCatching { targetFile.setLastModified(now) }
            // Best-effort remove stale auto-save files with a different extension
            for (otherExt in supportedExtensions) {
                if (otherExt != ext) {
                    runCatching { File(autoSaveDir, "$safeId.$otherExt").delete() }
                }
            }

            val localArtFile = downloadArtworkBestEffort(safeId, track.thumbnail, targetDir = autoSaveDir)
            val savedThumb = if (localArtFile != null) {
                android.net.Uri.fromFile(localArtFile).toString()
            } else {
                track.thumbnail
            }

            val offlineTrack = OfflineTrack(
                track = track.copy(thumbnail = savedThumb),
                localPath = targetFile.absolutePath,
                sizeBytes = targetFile.length(),
                downloadedAtMs = now
            )
            libraryRepository.saveOfflineTrack(offlineTrack)
            trimAutoSaveCacheLocked(maxBytes = maxBytes, protectedSafeId = safeId)
            Result.success(offlineTrack)
        }
    }

    private suspend fun trimAutoSaveCacheLocked(maxBytes: Long, protectedSafeId: String) {
        val safeMax = maxBytes.coerceAtLeast(0L)
        if (!autoSaveDir.exists()) return
        val files = autoSaveDir.listFiles()?.filter { it.isFile }.orEmpty()
        var totalBytes = files.sumOf { it.length() }
        if (totalBytes <= safeMax) return

        // Group files by safeId (audio + .jpg), ordered oldest-first by newest file timestamp
        val groups = files
            .groupBy { file -> file.name.substringBeforeLast('.') }
            .filterKeys { it != protectedSafeId && it.isNotBlank() }
            .map { (safeId, groupFiles) ->
                val newestMtime = groupFiles.maxOfOrNull { it.lastModified() } ?: 0L
                Triple(safeId, groupFiles, newestMtime)
            }
            .sortedBy { it.third }

        val offlineTracksSnapshot = libraryRepository.state.value.offlineTracks
        for ((evictSafeId, groupFiles, _) in groups) {
            if (totalBytes <= safeMax) break
            var freed = 0L
            for (file in groupFiles) {
                val len = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    freed += len
                }
            }
            totalBytes = (totalBytes - freed).coerceAtLeast(0L)
            // Remove matching auto-saved entry from Downloads only if its path points inside autoSaveDir
            val matchingEntry = offlineTracksSnapshot.firstOrNull { entry ->
                sanitizeId(entry.track.videoId) == evictSafeId &&
                    isInAutoSaveDir(File(entry.localPath))
            }
            if (matchingEntry != null) {
                libraryRepository.removeOfflineTrack(matchingEntry.track.videoId)
            }
        }
    }

    suspend fun downloadTrack(
        track: QueueTrack,
        preferredStreams: List<MusicAudioStreamOption> = emptyList()
    ): Result<OfflineTrack> = withContext(Dispatchers.IO) {
        val videoId = track.videoId
        if (_downloadProgress.value.containsKey(videoId)) {
            return@withContext Result.failure(IllegalStateException("Already downloading"))
        }
        val existing = getLocalAudioFile(videoId)
        if (existing != null) {
            val localArt = getLocalArtworkFile(videoId)?.let { android.net.Uri.fromFile(it).toString() }
            val saved = OfflineTrack(
                track = track.copy(thumbnail = localArt ?: track.thumbnail),
                localPath = existing.absolutePath,
                sizeBytes = existing.length()
            )
            libraryRepository.saveOfflineTrack(saved)
            return@withContext Result.success(saved)
        }

        _downloadProgress.update { it + (videoId to 0.02f) }
        val safeId = sanitizeId(videoId)
        val tempFile = File(offlineDir, "$safeId.part")

        try {
            var resolvedThumbnail = track.thumbnail
            var downloadedExt = "m4a"
            var downloadedBytes = 0L
            var lastError: Throwable? = null

            // Attempt 0: try active playing streams + cached streams; Attempt 1: bypass cache for fresh URLs + fallbacks
            for (attempt in 0..1) {
                val bypassCache = attempt > 0
                val candidates = mutableListOf<MusicAudioStreamOption>()

                if (attempt == 0 && preferredStreams.isNotEmpty()) {
                    candidates.addAll(preferredStreams)
                }

                val streamsResp = runCatching {
                    musicRepository.getAudioStreams(
                        videoId = videoId,
                        hintTitle = track.title,
                        hintArtist = track.artist,
                        bypassCache = bypassCache
                    )
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    lastError = err
                }.getOrNull()

                if (streamsResp != null) {
                    if (resolvedThumbnail.isBlank() && streamsResp.thumbnail.isNotBlank()) {
                        resolvedThumbnail = streamsResp.thumbnail
                    }
                    candidates.addAll(streamsResp.streams)
                    if (streamsResp.bestAudioUrl.isNotBlank() &&
                        candidates.none { it.url == streamsResp.bestAudioUrl }
                    ) {
                        candidates.add(
                            MusicAudioStreamOption(
                                url = streamsResp.bestAudioUrl,
                                mimeType = "audio/mp4",
                                bitrate = 128_000,
                                audioQuality = "Standard",
                                source = streamsResp.source,
                                isFullTrack = streamsResp.isFullTrack
                            )
                        )
                    }
                }

                val orderedCandidates = orderDownloadCandidates(candidates)
                if (orderedCandidates.isEmpty()) {
                    if (attempt == 0) continue
                    throw (lastError ?: IllegalStateException("No downloadable audio stream available for this track."))
                }

                val triedUrls = HashSet<String>()
                for (option in orderedCandidates) {
                    val urlsToTry = buildCandidateUrlsWithProxyFallback(option.url)
                    for (url in urlsToTry) {
                        if (!triedUrls.add(url)) continue
                        runCatching { tempFile.delete() }
                        try {
                            val result = downloadUrlToFile(
                                videoId = videoId,
                                url = url,
                                fallbackMimeType = option.mimeType,
                                tempFile = tempFile
                            )
                            downloadedBytes = result.bytesWritten
                            downloadedExt = result.extension
                            lastError = null
                            break
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Stream download attempt failed (attempt=$attempt, source=${option.source}): ${e.message}")
                            lastError = e
                            runCatching { tempFile.delete() }
                        }
                    }
                    if (lastError == null && downloadedBytes >= MIN_VALID_AUDIO_BYTES) break
                }

                if (lastError == null && downloadedBytes >= MIN_VALID_AUDIO_BYTES) {
                    break
                }
            }

            if (lastError != null || downloadedBytes < MIN_VALID_AUDIO_BYTES || !tempFile.exists()) {
                val reason = lastError?.message?.takeIf { it.isNotBlank() } ?: "Unable to download audio stream."
                throw IllegalStateException("Download failed: $reason", lastError)
            }

            // Clean up any stale files with older extensions for this videoId
            for (ext in supportedExtensions) {
                File(offlineDir, "$safeId.$ext").takeIf { it.exists() }?.delete()
            }
            val targetFile = File(offlineDir, "$safeId.$downloadedExt")
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            // Best-effort local artwork cache so offline downloads show cover art without internet
            val localArtFile = downloadArtworkBestEffort(safeId, resolvedThumbnail)
            val savedThumb = if (localArtFile != null) {
                android.net.Uri.fromFile(localArtFile).toString()
            } else {
                resolvedThumbnail
            }

            val offlineTrack = OfflineTrack(
                track = track.copy(thumbnail = savedThumb),
                localPath = targetFile.absolutePath,
                sizeBytes = targetFile.length(),
                downloadedAtMs = System.currentTimeMillis()
            )
            libraryRepository.saveOfflineTrack(offlineTrack)
            Result.success(offlineTrack)
        } catch (e: CancellationException) {
            runCatching { tempFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            Result.failure(e)
        } finally {
            _downloadProgress.update { it - videoId }
        }
    }

    private data class DownloadFileResult(
        val bytesWritten: Long,
        val extension: String
    )

    private fun orderDownloadCandidates(raw: List<MusicAudioStreamOption>): List<MusicAudioStreamOption> {
        return raw
            .filter { opt ->
                val url = opt.url.trim()
                val mime = opt.mimeType.lowercase()
                val isHttp = url.startsWith("http://", ignoreCase = true) ||
                    url.startsWith("https://", ignoreCase = true)
                isHttp &&
                    !mime.contains("mpegurl") &&
                    !mime.contains("dash+xml") &&
                    !mime.contains("ms-sstr+xml") &&
                    !url.contains(".m3u8", ignoreCase = true) &&
                    !url.contains(".mpd", ignoreCase = true) &&
                    !url.contains(".ism", ignoreCase = true)
            }
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<MusicAudioStreamOption> { sourcePriority(it) }
                    .thenByDescending { it.bitrate }
            )
    }

    private fun sourcePriority(opt: MusicAudioStreamOption): Int {
        if (opt.mimeType.startsWith("video/", ignoreCase = true)) return 0
        val host = opt.url.toHttpUrlOrNull()?.host?.lowercase().orEmpty()
        return when {
            opt.source == StreamSourceType.SAAVN || host.contains("saavncdn.com") -> 4
            host.endsWith("workers.dev") || host.contains("audius") -> 3
            opt.mimeType.contains("mp4", ignoreCase = true) || opt.mimeType.contains("aac", ignoreCase = true) -> 2
            else -> 1
        }
    }

    private fun buildCandidateUrlsWithProxyFallback(url: String): List<String> {
        val out = mutableListOf(url)
        val parsed = url.toHttpUrlOrNull()
        val host = parsed?.host?.lowercase().orEmpty()
        val apiBase = BuildConfig.MUSIC_API_BASE_URL.trimEnd('/')
        if (host.endsWith("googlevideo.com") && apiBase.isNotBlank() && !url.startsWith("$apiBase/api/proxy")) {
            val encoded = URLEncoder.encode(url, "UTF-8")
            out.add("$apiBase/api/proxy?url=$encoded")
        }
        return out
    }

    private fun buildStreamRequest(url: String, rangeHeader: String? = null): Request {
        val parsed = url.toHttpUrlOrNull()
        val host = parsed?.host?.lowercase().orEmpty()
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")

        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }

        val ua = if (host.endsWith("googlevideo.com")) {
            when (parsed?.queryParameter("c")?.uppercase()) {
                "IOS" -> "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
                "ANDROID" -> "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
                "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                "ANDROID_MUSIC" -> "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 11) gzip"
                "MWEB" -> {
                    builder.header("Origin", "https://www.youtube.com")
                    builder.header("Referer", "https://www.youtube.com/")
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                }
                "WEB_REMIX" -> {
                    builder.header("Origin", "https://music.youtube.com")
                    builder.header("Referer", "https://music.youtube.com/")
                    defaultUserAgent
                }
                "WEB" -> {
                    builder.header("Origin", "https://www.youtube.com")
                    builder.header("Referer", "https://www.youtube.com/")
                    defaultUserAgent
                }
                "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> {
                    builder.header("Origin", "https://www.youtube.com")
                    builder.header("Referer", "https://www.youtube.com/")
                    "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
                }
                else -> defaultUserAgent
            }
        } else {
            defaultUserAgent
        }

        return builder.header("User-Agent", ua).build()
    }

    private suspend inline fun <T> executeCancellable(
        call: Call,
        crossinline block: (okhttp3.Response) -> T
    ): T {
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        return try {
            currentCoroutineContext().ensureActive()
            call.execute().use { resp -> block(resp) }
        } finally {
            handle?.dispose()
        }
    }

    private suspend fun downloadUrlToFile(
        videoId: String,
        url: String,
        fallbackMimeType: String,
        tempFile: File
    ): DownloadFileResult {
        val parsed = url.toHttpUrlOrNull()
        val isGoogleVideo = parsed?.host?.lowercase()?.endsWith("googlevideo.com") == true
        val clenHint = parsed?.queryParameter("clen")?.toLongOrNull()?.takeIf { it > 0L }

        if (isGoogleVideo) {
            return downloadChunkedOrFull(videoId, url, clenHint, fallbackMimeType, tempFile)
        }
        return downloadSingleRequest(videoId, url, fallbackMimeType, tempFile)
    }

    /**
     * Downloads YouTube `googlevideo.com` audio using byte-range chunks (512 KB) to prevent
     * YouTube bandwidth throttling and mid-stream disconnects. Automatically falls back to
     * reading the full stream if the server answers with 200 OK instead of 206 Partial Content.
     */
    private suspend fun downloadChunkedOrFull(
        videoId: String,
        url: String,
        clenHint: Long?,
        fallbackMimeType: String,
        tempFile: File
    ): DownloadFileResult {
        var totalSize = clenHint ?: -1L
        var offset = 0L
        var resolvedContentType = fallbackMimeType
        var lastUiPct = 0.02f
        val buffer = ByteArray(16 * 1024)
        val ctx = currentCoroutineContext()

        FileOutputStream(tempFile).use { output ->
            while (true) {
                ctx.ensureActive()
                val rangeEnd = if (totalSize > 0L) {
                    minOf(offset + CHUNK_SIZE_BYTES - 1L, totalSize - 1L)
                } else {
                    offset + CHUNK_SIZE_BYTES - 1L
                }
                val req = buildStreamRequest(url, rangeHeader = "bytes=$offset-$rangeEnd")
                var shouldContinue = false

                executeCancellable(downloadHttpClient.newCall(req)) { resp ->
                    if (resp.code == 416 && offset >= MIN_VALID_AUDIO_BYTES) {
                        // Reached exact EOF
                        shouldContinue = false
                    } else if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code}")
                    } else {
                        val contentType = resp.header("Content-Type").orEmpty()
                        validateAudioContentType(contentType)
                        if (contentType.isNotBlank()) resolvedContentType = contentType

                        val body = resp.body ?: throw IllegalStateException("Empty audio response")
                        val contentRange = resp.header("Content-Range")
                        val parsedTotal = parseContentRangeTotal(contentRange)
                        if (parsedTotal > 0L) {
                            totalSize = parsedTotal
                        } else if (resp.code == 200 && body.contentLength() > 0L) {
                            totalSize = body.contentLength()
                        }

                        var chunkRead = 0L
                        body.byteStream().use { input ->
                            while (true) {
                                ctx.ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                offset += read
                                chunkRead += read

                                val pct = if (totalSize > 0L) {
                                    (offset.toFloat() / totalSize.toFloat()).coerceIn(0.05f, 0.99f)
                                } else {
                                    (0.05f + (offset.toFloat() / (4f * 1024f * 1024f))).coerceIn(0.05f, 0.94f)
                                }
                                if (pct - lastUiPct >= 0.02f) {
                                    lastUiPct = pct
                                    _downloadProgress.update { it + (videoId to pct) }
                                }
                            }
                        }

                        shouldContinue = when {
                            resp.code == 200 -> false // Full body already delivered
                            totalSize > 0L && offset >= totalSize -> false
                            chunkRead == 0L -> false
                            totalSize <= 0L && chunkRead < CHUNK_SIZE_BYTES -> false
                            else -> true
                        }
                    }
                }

                if (!shouldContinue) break
            }
            output.flush()
        }

        if (offset < MIN_VALID_AUDIO_BYTES) {
            throw IllegalStateException("Downloaded audio file was incomplete ($offset bytes).")
        }
        return DownloadFileResult(
            bytesWritten = offset,
            extension = inferAudioExtension(resolvedContentType, url)
        )
    }

    private suspend fun downloadSingleRequest(
        videoId: String,
        url: String,
        fallbackMimeType: String,
        tempFile: File
    ): DownloadFileResult {
        val req = buildStreamRequest(url)
        val ctx = currentCoroutineContext()
        return executeCancellable(downloadHttpClient.newCall(req)) { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val contentType = resp.header("Content-Type").orEmpty()
            validateAudioContentType(contentType)
            val body = resp.body ?: throw IllegalStateException("Empty audio stream")
            val total = body.contentLength().coerceAtLeast(-1L)
            var copied = 0L
            val buffer = ByteArray(16 * 1024)
            var lastUiPct = 0.02f

            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        ctx.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                        val pct = if (total > 0L) {
                            (copied.toFloat() / total.toFloat()).coerceIn(0.05f, 0.99f)
                        } else {
                            (0.05f + (copied.toFloat() / (4f * 1024f * 1024f))).coerceIn(0.05f, 0.94f)
                        }
                        if (pct - lastUiPct >= 0.02f) {
                            lastUiPct = pct
                            _downloadProgress.update { it + (videoId to pct) }
                        }
                    }
                    output.flush()
                }
            }

            if (copied < MIN_VALID_AUDIO_BYTES) {
                throw IllegalStateException("Downloaded audio file was incomplete ($copied bytes).")
            }
            val effectiveMime = contentType.ifBlank { fallbackMimeType }
            DownloadFileResult(
                bytesWritten = copied,
                extension = inferAudioExtension(effectiveMime, url)
            )
        }
    }

    private fun validateAudioContentType(contentType: String) {
        val ct = contentType.lowercase()
        if (ct.contains("text/html") ||
            ct.contains("application/json") ||
            ct.contains("text/plain") ||
            ct.contains("mpegurl") ||
            ct.contains("dash+xml")
        ) {
            throw IllegalStateException("Unexpected non-audio response ($contentType)")
        }
    }

    private fun parseContentRangeTotal(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash >= header.lastIndex) return -1L
        return header.substring(slash + 1).trim().toLongOrNull() ?: -1L
    }

    private fun inferAudioExtension(mimeType: String, url: String): String {
        val m = mimeType.lowercase()
        val lowerUrl = url.substringBefore('#').substringBefore('?').lowercase()
        return when {
            m.contains("flac") || lowerUrl.endsWith(".flac") -> "flac"
            m.contains("wav") || m.contains("wave") || lowerUrl.endsWith(".wav") -> "wav"
            m.contains("matroska") || lowerUrl.endsWith(".mka") || lowerUrl.endsWith(".mkv") -> "mka"
            m.contains("opus") && !m.contains("webm") -> "opus"
            m.contains("webm") || m.contains("opus") || lowerUrl.endsWith(".webm") -> "webm"
            m.contains("mpeg") || m.contains("mp3") || lowerUrl.endsWith(".mp3") -> "mp3"
            m.contains("ogg") || m.contains("vorbis") || lowerUrl.endsWith(".ogg") || lowerUrl.endsWith(".oga") -> "ogg"
            m.contains("amr") || lowerUrl.endsWith(".amr") -> "amr"
            (m.contains("aac") && !m.contains("mp4")) || lowerUrl.endsWith(".aac") -> "aac"
            else -> "m4a"
        }
    }

    private fun downloadArtworkBestEffort(
        safeId: String,
        thumbUrl: String,
        targetDir: File = offlineDir
    ): File? {
        if (!thumbUrl.startsWith("http://", ignoreCase = true) &&
            !thumbUrl.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        return runCatching {
            val artFile = File(targetDir, "$safeId.jpg")
            val req = Request.Builder()
                .url(thumbUrl)
                .header("User-Agent", defaultUserAgent)
                .build()
            downloadHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 1_024) return@use null
                artFile.writeBytes(bytes)
                artFile
            }
        }.getOrNull()
    }

    suspend fun deleteDownload(videoId: String) {
        libraryRepository.removeOfflineTrack(videoId)
        withContext(Dispatchers.IO) {
            val safeId = sanitizeId(videoId)
            for (dir in listOf(offlineDir, autoSaveDir)) {
                for (ext in supportedExtensions) {
                    runCatching { File(dir, "$safeId.$ext").delete() }
                }
                runCatching { File(dir, "$safeId.jpg").delete() }
                runCatching { File(dir, "$safeId.part").delete() }
            }
        }
    }

    private fun sanitizeId(videoId: String): String =
        videoId.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    companion object {
        const val AUTO_SAVE_DIR_NAME = "sd_auto_saved_audio"
        const val MAX_AUTO_SAVE_CACHE_BYTES: Long = 2L * 1024L * 1024L * 1024L
    }
}
