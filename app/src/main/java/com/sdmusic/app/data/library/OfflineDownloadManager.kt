package com.sdmusic.app.data.library

import android.content.Context
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.repository.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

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

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    fun getLocalAudioFile(videoId: String): File? {
        val safeId = sanitizeId(videoId)
        val file = File(offlineDir, "$safeId.audio")
        return file.takeIf { it.exists() && it.length() > 8_192L }
    }

    suspend fun downloadTrack(track: QueueTrack): Result<OfflineTrack> = withContext(Dispatchers.IO) {
        val videoId = track.videoId
        if (_downloadProgress.value.containsKey(videoId)) {
            return@withContext Result.failure(IllegalStateException("Already downloading"))
        }
        val existing = getLocalAudioFile(videoId)
        if (existing != null) {
            val saved = OfflineTrack(
                track = track,
                localPath = existing.absolutePath,
                sizeBytes = existing.length()
            )
            libraryRepository.saveOfflineTrack(saved)
            return@withContext Result.success(saved)
        }

        _downloadProgress.update { it + (videoId to 0.02f) }
        val safeId = sanitizeId(videoId)
        val targetFile = File(offlineDir, "$safeId.audio")
        val tempFile = File(offlineDir, "$safeId.part")

        try {
            val streamsResp = musicRepository.getAudioStreams(
                videoId = videoId,
                hintTitle = track.title,
                hintArtist = track.artist,
                bypassCache = false
            )
            val streamCandidates = buildList {
                streamsResp.streams.sortedByDescending { it.bitrate }.forEach { add(it.url) }
                if (streamsResp.bestAudioUrl.isNotBlank()) add(streamsResp.bestAudioUrl)
            }.distinct()

            if (streamCandidates.isEmpty()) {
                throw IllegalStateException("No downloadable audio stream available for this track.")
            }

            var lastError: Throwable? = null
            var downloadedBytes = 0L

            for (url in streamCandidates) {
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36")
                        .build()

                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("HTTP ${resp.code}")
                        }
                        val body = resp.body ?: throw IllegalStateException("Empty audio stream")
                        val total = body.contentLength().coerceAtLeast(-1L)
                        var copied = 0L
                        val buffer = ByteArray(16 * 1024)
                        var lastUiPct = 0f

                        body.byteStream().use { input ->
                            FileOutputStream(tempFile).use { output ->
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    output.write(buffer, 0, read)
                                    copied += read
                                    if (total > 0L) {
                                        val pct = (copied.toFloat() / total.toFloat()).coerceIn(0.05f, 0.99f)
                                        if (pct - lastUiPct >= 0.03f) {
                                            lastUiPct = pct
                                            _downloadProgress.update { it + (videoId to pct) }
                                        }
                                    }
                                }
                            }
                        }

                        if (copied < 8_192L) {
                            throw IllegalStateException("Downloaded audio file was incomplete.")
                        }
                        downloadedBytes = copied
                        lastError = null
                    }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    runCatching { tempFile.delete() }
                }
            }

            if (lastError != null || downloadedBytes < 8_192L) {
                throw (lastError ?: IllegalStateException("Unable to download track."))
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            val offlineTrack = OfflineTrack(
                track = track.copy(
                    thumbnail = track.thumbnail.ifBlank { streamsResp.thumbnail }
                ),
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

    suspend fun deleteDownload(videoId: String) {
        libraryRepository.removeOfflineTrack(videoId)
        withContext(Dispatchers.IO) {
            runCatching { File(offlineDir, "${sanitizeId(videoId)}.audio").delete() }
        }
    }

    private fun sanitizeId(videoId: String): String =
        videoId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
}
