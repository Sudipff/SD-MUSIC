package com.sdmusic.app.data.library

import android.content.Context
import android.util.Log
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask
import com.sdmusic.app.data.model.MusicAudioStreamOption
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
import java.util.concurrent.ConcurrentHashMap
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
    internal val appContext: Context
        get() = context.applicationContext

    private val offlineDir: File by lazy {
        ensureProtectedDir(File(context.filesDir, OFFLINE_TRACKS_DIR_NAME))
    }

    private val autoSaveDir: File by lazy {
        ensureProtectedDir(File(context.filesDir, AUTO_SAVE_DIR_NAME))
    }

    private val autoSaveMutex = Mutex()
    private val legacyMigrationMutex = Mutex()
    @Volatile
    private var legacyMigrationCompleted = false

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

    private val _downloadTasks = MutableStateFlow<Map<String, DownloadTask>>(emptyMap())
    val downloadTasks: StateFlow<Map<String, DownloadTask>> = _downloadTasks.asStateFlow()

    private val queueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueMutex = Mutex()
    private val queuedIds = ArrayDeque<String>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val preferredStreamsById = ConcurrentHashMap<String, List<MusicAudioStreamOption>>()
    private val maxConcurrentDownloads = 2

    private val supportedExtensions = listOf(
        PRIVATE_AUDIO_EXTENSION,
        "m4a", "mp3", "webm", "aac", "ogg", "opus", "audio", "flac", "wav", "mka", "amr"
    )

    private val notificationHelper = DownloadNotificationHelper(context.applicationContext)

    var onNotice: ((String, Boolean) -> Unit)? = null

    init {
        queueScope.launch {
            migrateLegacyDownloadsToInternalStorage()
        }
    }

    private fun ensureProtectedDir(dir: File): File {
        if (!dir.exists()) {
            runCatching { dir.mkdirs() }
        }
        val noMedia = File(dir, NOMEDIA_FILE_NAME)
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
        return dir
    }

    /**
     * Migrates any previously downloaded or auto-saved audio/artwork files out of cache/legacy
     * directories into app-private internal storage (`filesDir`) with `.nomedia` markers so
     * media scanners never expose them and cleaner apps cannot delete them.
     */
    suspend fun migrateLegacyDownloadsToInternalStorage() = withContext(Dispatchers.IO) {
        if (legacyMigrationCompleted) return@withContext
        legacyMigrationMutex.withLock {
            if (legacyMigrationCompleted) return@withLock
            val targetManual = ensureProtectedDir(offlineDir)
            val targetAuto = ensureProtectedDir(autoSaveDir)

            val manualLegacyDirs = buildList {
                add(File(context.filesDir, LEGACY_OFFLINE_DIR_NAME))
                add(File(context.cacheDir, OFFLINE_TRACKS_DIR_NAME))
                add(File(context.cacheDir, LEGACY_OFFLINE_DIR_NAME))
                context.externalCacheDir?.let { ext ->
                    add(File(ext, OFFLINE_TRACKS_DIR_NAME))
                    add(File(ext, LEGACY_OFFLINE_DIR_NAME))
                }
            }
            val autoLegacyDirs = buildList {
                add(File(context.cacheDir, AUTO_SAVE_DIR_NAME))
                context.externalCacheDir?.let { ext ->
                    add(File(ext, AUTO_SAVE_DIR_NAME))
                }
            }

            val movedPaths = mutableMapOf<String, String>()
            for (legacyDir in manualLegacyDirs) {
                moveLegacyDirContents(legacyDir, targetManual, movedPaths)
            }
            for (legacyDir in autoLegacyDirs) {
                moveLegacyDirContents(legacyDir, targetAuto, movedPaths)
            }
            // Rename any existing plain audio extensions inside private internal dirs to .sdmedia
            renameLegacyAudioExtensionsToPrivate(targetManual, movedPaths)
            renameLegacyAudioExtensionsToPrivate(targetAuto, movedPaths)

            if (MediaStoreVault.isSupported()) {
                val rescuedFromVault = MediaStoreVault.migrateVaultToPrivateDirs(
                    context = context,
                    manualTargetDir = targetManual,
                    autoTargetDir = targetAuto
                )
                movedPaths.putAll(rescuedFromVault)
            }

            if (movedPaths.isNotEmpty()) {
                val existingEntries = libraryRepository.state.value.offlineTracks
                for (entry in existingEntries) {
                    val canonicalOld = if (MediaStoreVault.isContentUri(entry.localPath)) {
                        entry.localPath
                    } else {
                        runCatching { File(entry.localPath).canonicalPath }
                            .getOrElse { entry.localPath }
                    }
                    val newPath = movedPaths[entry.localPath] ?: movedPaths[canonicalOld]
                    if (newPath != null) {
                        val movedFile = File(newPath)
                        if (movedFile.exists() && movedFile.length() >= MIN_VALID_AUDIO_BYTES) {
                            val safeId = sanitizeId(entry.track.videoId)
                            val localArt = File(movedFile.parentFile ?: targetManual, "$safeId.jpg")
                                .takeIf { it.exists() && it.length() > 1_024L }
                                ?.let { android.net.Uri.fromFile(it).toString() }
                            libraryRepository.saveOfflineTrack(
                                entry.copy(
                                    track = entry.track.copy(thumbnail = localArt ?: entry.track.thumbnail),
                                    localPath = movedFile.absolutePath,
                                    sizeBytes = movedFile.length()
                                )
                            )
                        }
                    }
                }
            }
            legacyMigrationCompleted = true
            libraryRepository.reindexOfflineTracksFromDb()
        }
    }

    private fun moveLegacyDirContents(
        sourceDir: File,
        targetDir: File,
        movedPaths: MutableMap<String, String>
    ) {
        if (!sourceDir.exists() || !sourceDir.isDirectory) return
        val sourceCanonical = runCatching { sourceDir.canonicalPath }.getOrNull() ?: return
        val targetCanonical = runCatching { targetDir.canonicalPath }.getOrNull() ?: return
        if (sourceCanonical == targetCanonical) return

        val files = sourceDir.listFiles().orEmpty()
        for (file in files) {
            if (!file.isFile || file.name == NOMEDIA_FILE_NAME) continue
            val targetName = if (isLegacyAudioFileName(file.name)) {
                "${file.name.substringBeforeLast('.')}.$PRIVATE_AUDIO_EXTENSION"
            } else {
                file.name
            }
            val dest = File(targetDir, targetName)
            val oldCanonical = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            if (dest.exists() && dest.length() >= file.length()) {
                movedPaths[oldCanonical] = dest.absolutePath
                movedPaths[file.absolutePath] = dest.absolutePath
                runCatching { file.delete() }
                continue
            }
            val moved = runCatching {
                if (file.renameTo(dest)) {
                    true
                } else {
                    file.copyTo(dest, overwrite = true)
                    file.delete()
                    dest.exists() && dest.length() == file.length() || dest.exists()
                }
            }.getOrDefault(false)
            if (moved && dest.exists()) {
                movedPaths[oldCanonical] = dest.absolutePath
                movedPaths[file.absolutePath] = dest.absolutePath
            }
        }
        if (sourceDir.listFiles().orEmpty().all { it.name == NOMEDIA_FILE_NAME }) {
            runCatching { sourceDir.deleteRecursively() }
        }
    }

    private fun renameLegacyAudioExtensionsToPrivate(
        dir: File,
        movedPaths: MutableMap<String, String>
    ) {
        if (!dir.exists() || !dir.isDirectory) return
        val files = dir.listFiles().orEmpty()
        for (file in files) {
            if (!file.isFile || !isLegacyAudioFileName(file.name)) continue
            val safeBase = file.name.substringBeforeLast('.')
            if (safeBase.isBlank()) continue
            val dest = File(dir, "$safeBase.$PRIVATE_AUDIO_EXTENSION")
            val oldCanonical = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            if (dest.exists() && dest.length() >= file.length()) {
                movedPaths[oldCanonical] = dest.absolutePath
                movedPaths[file.absolutePath] = dest.absolutePath
                runCatching { file.delete() }
                continue
            }
            val renamed = runCatching {
                if (file.renameTo(dest)) {
                    true
                } else {
                    file.copyTo(dest, overwrite = true)
                    file.delete()
                    dest.exists() && dest.length() == file.length() || dest.exists()
                }
            }.getOrDefault(false)
            if (renamed && dest.exists()) {
                movedPaths[oldCanonical] = dest.absolutePath
                movedPaths[file.absolutePath] = dest.absolutePath
            }
        }
    }

    private fun isLegacyAudioFileName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext.isNotEmpty() && ext != PRIVATE_AUDIO_EXTENSION && ext in supportedExtensions
    }

    fun refreshSystemNotification(force: Boolean = true) {
        notificationHelper.refresh(_downloadTasks.value, force = force)
    }

    private fun updateTask(videoId: String, transform: (DownloadTask) -> DownloadTask) {
        var statusChanged = false
        var updatedMap: Map<String, DownloadTask> = emptyMap()
        _downloadTasks.update { map ->
            val current = map[videoId] ?: return@update map
            val next = transform(current)
            if (next.status != current.status) statusChanged = true
            updatedMap = map + (videoId to next)
            updatedMap
        }
        if (updatedMap.isNotEmpty()) {
            notificationHelper.refresh(updatedMap, force = statusChanged)
        }
    }

    private fun syncProgress(videoId: String, pct: Float, bytes: Long, total: Long) {
        if (!_downloadTasks.value.containsKey(videoId)) return
        _downloadProgress.update { it + (videoId to pct) }
        updateTask(videoId) { cur ->
            if (cur.status == DownloadStatus.DOWNLOADING) {
                cur.copy(
                    progress = pct,
                    bytesDownloaded = bytes,
                    totalBytes = if (total > 0L) total else cur.totalBytes
                )
            } else {
                cur
            }
        }
    }

    private fun removeTaskAndProgress(videoId: String) {
        _downloadProgress.update { it - videoId }
        var updatedMap: Map<String, DownloadTask>? = null
        _downloadTasks.update { map ->
            if (videoId !in map) return@update map
            val next = map - videoId
            updatedMap = next
            next
        }
        preferredStreamsById.remove(videoId)
        updatedMap?.let { notificationHelper.refresh(it, force = true) }
    }

    /**
     * Enqueues a single track download in the managed download queue.
     * Supports pause, resume, cancel, and automatic byte-range resume.
     */
    fun enqueueTrack(
        track: QueueTrack,
        preferredStreams: List<MusicAudioStreamOption> = emptyList()
    ) {
        val videoId = track.videoId.trim()
        if (videoId.isBlank()) return
        if (preferredStreams.isNotEmpty()) {
            preferredStreamsById[videoId] = preferredStreams
        }
        queueScope.launch {
            val existingLocal = getLocalAudioFile(videoId)
            if (existingLocal != null) {
                val localArt = getLocalArtworkFile(videoId)?.let { android.net.Uri.fromFile(it).toString() }
                libraryRepository.saveOfflineTrack(
                    OfflineTrack(
                        track = track.copy(thumbnail = localArt ?: track.thumbnail),
                        localPath = existingLocal.absolutePath,
                        sizeBytes = existingLocal.length()
                    )
                )
                return@launch
            }
            var added = false
            queueMutex.withLock {
                cancelledIds.remove(videoId)
                pausedIds.remove(videoId)
                val existingTask = _downloadTasks.value[videoId]
                if (existingTask != null &&
                    (existingTask.status == DownloadStatus.DOWNLOADING || existingTask.status == DownloadStatus.QUEUED)
                ) {
                    return@withLock
                }
                val partBytes = File(offlineDir, "${sanitizeId(videoId)}.part")
                    .takeIf { it.exists() }?.length() ?: 0L
                val preservedProgress = existingTask?.progress ?: 0f
                val task = DownloadTask(
                    videoId = videoId,
                    track = track,
                    status = DownloadStatus.QUEUED,
                    progress = preservedProgress,
                    bytesDownloaded = maxOf(existingTask?.bytesDownloaded ?: 0L, partBytes),
                    totalBytes = existingTask?.totalBytes ?: -1L,
                    errorMessage = null,
                    enqueuedAtMs = existingTask?.enqueuedAtMs ?: System.currentTimeMillis()
                )
                _downloadTasks.update { it + (videoId to task) }
                if (videoId !in queuedIds) {
                    queuedIds.addLast(videoId)
                }
                added = true
            }
            if (added) pumpQueue()
        }
    }

    fun pauseDownload(videoId: String) {
        queueScope.launch {
            queueMutex.withLock {
                val cur = _downloadTasks.value[videoId] ?: return@withLock
                if (cur.status != DownloadStatus.DOWNLOADING && cur.status != DownloadStatus.QUEUED) return@withLock
                pausedIds.add(videoId)
                queuedIds.remove(videoId)
                val partBytes = File(offlineDir, "${sanitizeId(videoId)}.part")
                    .takeIf { it.exists() }?.length() ?: cur.bytesDownloaded
                updateTask(videoId) {
                    it.copy(
                        status = DownloadStatus.PAUSED,
                        bytesDownloaded = maxOf(it.bytesDownloaded, partBytes)
                    )
                }
                _downloadProgress.update { it - videoId }
                activeJobs.remove(videoId)?.cancel()
            }
            pumpQueue()
        }
    }

    fun resumeDownload(videoId: String) {
        queueScope.launch {
            var shouldPump = false
            queueMutex.withLock {
                val cur = _downloadTasks.value[videoId] ?: return@withLock
                if (cur.status != DownloadStatus.PAUSED && cur.status != DownloadStatus.FAILED) return@withLock
                pausedIds.remove(videoId)
                cancelledIds.remove(videoId)
                updateTask(videoId) { it.copy(status = DownloadStatus.QUEUED, errorMessage = null) }
                if (videoId !in queuedIds) {
                    queuedIds.addFirst(videoId)
                }
                shouldPump = true
            }
            if (shouldPump) pumpQueue()
        }
    }

    fun cancelDownload(videoId: String) {
        queueScope.launch {
            queueMutex.withLock {
                cancelledIds.add(videoId)
                pausedIds.remove(videoId)
                queuedIds.remove(videoId)
                activeJobs.remove(videoId)?.cancel()
                removeTaskAndProgress(videoId)
            }
            runCatching { File(offlineDir, "${sanitizeId(videoId)}.part").delete() }
            pumpQueue()
        }
    }

    fun pauseAll() {
        val targets = _downloadTasks.value.values
            .filter { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
            .map { it.videoId }
        targets.forEach(::pauseDownload)
    }

    fun resumeAll() {
        val targets = _downloadTasks.value.values
            .filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
            .map { it.videoId }
        targets.forEach(::resumeDownload)
    }

    fun cancelAll() {
        queueScope.launch {
            val targets = _downloadTasks.value.values
                .filter { it.status.isActiveOrPending }
            queueMutex.withLock {
                for (task in targets) {
                    val vid = task.videoId
                    cancelledIds.add(vid)
                    pausedIds.remove(vid)
                    queuedIds.remove(vid)
                    activeJobs.remove(vid)?.cancel()
                    removeTaskAndProgress(vid)
                }
            }
            for (task in targets) {
                runCatching { File(offlineDir, "${sanitizeId(task.videoId)}.part").delete() }
            }
        }
    }

    private fun pumpQueue() {
        queueScope.launch {
            val toLaunch = mutableListOf<DownloadTask>()
            queueMutex.withLock {
                while (activeJobs.size + toLaunch.size < maxConcurrentDownloads && queuedIds.isNotEmpty()) {
                    val nextId = queuedIds.removeFirst()
                    val task = _downloadTasks.value[nextId] ?: continue
                    if (task.status != DownloadStatus.QUEUED) continue
                    if (nextId in pausedIds || nextId in cancelledIds) continue
                    updateTask(nextId) {
                        it.copy(
                            status = DownloadStatus.DOWNLOADING,
                            progress = maxOf(it.progress, 0.02f),
                            errorMessage = null
                        )
                    }
                    toLaunch.add(_downloadTasks.value[nextId] ?: continue)
                }
            }
            for (task in toLaunch) {
                val vid = task.videoId
                val job = queueScope.launch {
                    try {
                        val result = downloadTrackInternal(
                            track = task.track,
                            preferredStreams = preferredStreamsById[vid].orEmpty(),
                            allowResumeFromPart = true
                        )
                        if (vid in pausedIds) {
                            val partBytes = File(offlineDir, "${sanitizeId(vid)}.part")
                                .takeIf { it.exists() }?.length() ?: 0L
                            updateTask(vid) {
                                it.copy(
                                    status = DownloadStatus.PAUSED,
                                    bytesDownloaded = maxOf(it.bytesDownloaded, partBytes)
                                )
                            }
                            _downloadProgress.update { it - vid }
                        } else if (vid in cancelledIds) {
                            removeTaskAndProgress(vid)
                        } else if (result.isSuccess) {
                            notificationHelper.recordCompleted(task.track.title)
                            removeTaskAndProgress(vid)
                        } else {
                            val errMsg = result.exceptionOrNull()?.message ?: "Download failed"
                            _downloadProgress.update { it - vid }
                            updateTask(vid) {
                                it.copy(
                                    status = DownloadStatus.FAILED,
                                    errorMessage = errMsg
                                )
                            }
                        }
                    } catch (_: CancellationException) {
                        if (vid in pausedIds) {
                            val partBytes = File(offlineDir, "${sanitizeId(vid)}.part")
                                .takeIf { it.exists() }?.length() ?: 0L
                            updateTask(vid) {
                                it.copy(
                                    status = DownloadStatus.PAUSED,
                                    bytesDownloaded = maxOf(it.bytesDownloaded, partBytes)
                                )
                            }
                            _downloadProgress.update { it - vid }
                        } else {
                            removeTaskAndProgress(vid)
                        }
                    } finally {
                        activeJobs.remove(vid)
                        pumpQueue()
                    }
                }
                activeJobs[vid] = job
            }
        }
    }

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
        // Fallback to whatever path was recorded in UserLibraryRepository (confined to app filesDir)
        val savedPath = libraryRepository.state.value.offlineTracks
            .firstOrNull { it.track.videoId == videoId }
            ?.localPath
        if (!savedPath.isNullOrBlank() && !MediaStoreVault.isContentUri(savedPath)) {
            val savedFile = File(savedPath)
            val baseCanonical = runCatching { context.filesDir.canonicalPath }.getOrNull()
            val fileCanonical = runCatching { savedFile.canonicalPath }.getOrNull()
            if (baseCanonical != null &&
                fileCanonical != null &&
                fileCanonical.startsWith(baseCanonical + File.separator) &&
                savedFile.exists() &&
                savedFile.length() >= MIN_VALID_AUDIO_BYTES
            ) {
                return savedFile
            }
        }
        return null
    }

    /**
     * Resolves the playable URI for a downloaded or auto-saved track stored in app-private
     * internal storage (`filesDir`).
     */
    fun getLocalAudioUri(videoId: String): String? =
        getLocalAudioFile(videoId)?.let { android.net.Uri.fromFile(it).toString() }

    private suspend fun savePrivateOfflineTrack(
        audioFile: File,
        artFile: File?,
        track: QueueTrack,
        fallbackThumbnail: String,
        nowMs: Long
    ): OfflineTrack {
        val localArtUri = artFile?.takeIf { it.exists() && it.length() > 1_024L }
            ?.let { android.net.Uri.fromFile(it).toString() }
        val offlineTrack = OfflineTrack(
            track = track.copy(thumbnail = localArtUri ?: fallbackThumbnail),
            localPath = audioFile.absolutePath,
            sizeBytes = audioFile.length(),
            downloadedAtMs = nowMs
        )
        libraryRepository.saveOfflineTrack(offlineTrack)
        return offlineTrack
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
            autoSaveDir.listFiles().orEmpty()
                .filter { it.isFile && it.name != NOMEDIA_FILE_NAME }
                .sumOf { it.length() }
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
        maxBytes: Long = MAX_AUTO_SAVE_CACHE_BYTES,
        allowAutoEviction: Boolean = false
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

            // Already in auto-save dir: bump recency and ensure entry stays registered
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

            ensureProtectedDir(autoSaveDir)
            val targetFile = File(autoSaveDir, "$safeId.$PRIVATE_AUDIO_EXTENSION")
            val exportedBytes = MediaCacheProvider.exportCachedKeyToFile(context, cacheKey, targetFile)
            if (exportedBytes < MIN_VALID_AUDIO_BYTES || !targetFile.exists()) {
                runCatching { targetFile.delete() }
                return@withLock Result.failure(IllegalStateException("Track is not fully cached"))
            }

            val now = System.currentTimeMillis()
            runCatching { targetFile.setLastModified(now) }
            // Best-effort remove stale auto-save files with legacy extensions
            for (otherExt in supportedExtensions) {
                if (otherExt != PRIVATE_AUDIO_EXTENSION) {
                    runCatching { File(autoSaveDir, "$safeId.$otherExt").delete() }
                }
            }

            val localArtFile = downloadArtworkBestEffort(safeId, track.thumbnail, targetDir = autoSaveDir)
            val offlineTrack = savePrivateOfflineTrack(
                audioFile = targetFile,
                artFile = localArtFile,
                track = track,
                fallbackThumbnail = track.thumbnail,
                nowMs = now
            )
            if (allowAutoEviction) {
                trimAutoSaveCacheLocked(maxBytes = maxBytes, protectedSafeId = safeId)
            }
            Result.success(offlineTrack)
        }
    }

    /**
     * Downloads an auto-saved track directly into app-private internal storage
     * (`filesDir/sd_auto_saved_audio/<id>.sdmedia`) when the streaming cache entry is unavailable
     * (for example, cleared by a cleaner app or using an uncached stream).
     */
    suspend fun downloadTrackToAutoSave(
        track: QueueTrack,
        preferredStreams: List<MusicAudioStreamOption> = emptyList(),
        maxBytes: Long = MAX_AUTO_SAVE_CACHE_BYTES,
        allowAutoEviction: Boolean = false
    ): Result<OfflineTrack> = withContext(Dispatchers.IO) {
        autoSaveMutex.withLock {
            val videoId = track.videoId
            val safeId = sanitizeId(videoId)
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

            ensureProtectedDir(autoSaveDir)
            val res = downloadTrackInternal(
                track = track,
                preferredStreams = preferredStreams,
                allowResumeFromPart = false,
                targetDir = autoSaveDir,
                reportDownloadUi = false
            )
            if (res.isSuccess && allowAutoEviction) {
                trimAutoSaveCacheLocked(maxBytes = maxBytes, protectedSafeId = safeId)
            }
            res
        }
    }

    private suspend fun trimAutoSaveCacheLocked(maxBytes: Long, protectedSafeId: String) {
        val safeMax = maxBytes.coerceAtLeast(0L)
        if (!autoSaveDir.exists()) return
        val files = autoSaveDir.listFiles()?.filter { it.isFile && it.name != NOMEDIA_FILE_NAME }.orEmpty()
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
                    !MediaStoreVault.isContentUri(entry.localPath) &&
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
    ): Result<OfflineTrack> {
        val videoId = track.videoId
        if (_downloadProgress.value.containsKey(videoId)) {
            return Result.failure(IllegalStateException("Already downloading"))
        }
        _downloadTasks.update { map ->
            map + (videoId to DownloadTask(
                videoId = videoId,
                track = track,
                status = DownloadStatus.DOWNLOADING,
                progress = 0.02f
            ))
        }
        return try {
            val res = downloadTrackInternal(track, preferredStreams, allowResumeFromPart = false)
            if (res.isSuccess) {
                notificationHelper.recordCompleted(track.title)
            }
            removeTaskAndProgress(videoId)
            res
        } catch (e: CancellationException) {
            if (videoId !in pausedIds) {
                removeTaskAndProgress(videoId)
            }
            throw e
        }
    }

    private suspend fun downloadTrackInternal(
        track: QueueTrack,
        preferredStreams: List<MusicAudioStreamOption> = emptyList(),
        allowResumeFromPart: Boolean = false,
        targetDir: File = offlineDir,
        reportDownloadUi: Boolean = true
    ): Result<OfflineTrack> = withContext(Dispatchers.IO) {
        ensureProtectedDir(targetDir)
        val videoId = track.videoId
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

        val safeId = sanitizeId(videoId)
        tryExportCachedTrackToOffline(track, preferredStreams, safeId, targetDir = targetDir)?.let { exported ->
            return@withContext Result.success(exported)
        }

        val tempFile = File(targetDir, "$safeId.part")
        if (reportDownloadUi) {
            val initialProgress = if (allowResumeFromPart) {
                _downloadTasks.value[videoId]?.progress?.coerceAtLeast(0.02f) ?: 0.02f
            } else {
                0.02f
            }
            _downloadProgress.update { it + (videoId to initialProgress) }
        }

        try {
            var resolvedThumbnail = track.thumbnail
            var downloadedExt = "m4a"
            var downloadedBytes = 0L
            var lastError: Throwable? = null
            val triedUrls = HashSet<String>()
            val failedSources = mutableSetOf<StreamSourceType>()

            // Attempt 0: active/cached streams;
            // Attempt 1: evict stream cache + bypass cache excluding failed URLs/sources + alternate Innertube clients;
            // Attempt 2: exclude all previously failed primary sources + resolveDirectPlayableFallback (Saavn/Audius).
            for (attempt in 0..2) {
                val candidates = mutableListOf<MusicAudioStreamOption>()

                if (attempt == 0 && preferredStreams.isNotEmpty()) {
                    candidates.addAll(preferredStreams)
                }

                if (attempt > 0) {
                    runCatching { musicRepository.evictStreamCache(videoId) }
                }

                val streamsResp = if (attempt < 2 || failedSources.isNotEmpty()) {
                    runCatching {
                        musicRepository.getAudioStreams(
                            videoId = videoId,
                            hintTitle = track.title,
                            hintArtist = track.artist,
                            bypassCache = attempt > 0,
                            hintDurationSec = track.durationSeconds,
                            excludeUrls = triedUrls,
                            excludeSources = if (attempt > 0) failedSources.toSet() else emptySet(),
                            preferAlternateClientOrder = attempt > 0
                        )
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        lastError = err
                    }.getOrNull()
                } else {
                    null
                }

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

                if (attempt >= 1 && track.title.isNotBlank()) {
                    val directFallback = runCatching {
                        musicRepository.resolveDirectPlayableFallback(
                            title = track.title,
                            artist = track.artist,
                            durationSeconds = track.durationSeconds,
                            thumbnail = resolvedThumbnail
                        )
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                    }.getOrNull()
                    if (directFallback != null) {
                        if (resolvedThumbnail.isBlank() && directFallback.thumbnail.isNotBlank()) {
                            resolvedThumbnail = directFallback.thumbnail
                        }
                        candidates.addAll(directFallback.streams)
                        if (directFallback.bestAudioUrl.isNotBlank() &&
                            candidates.none { it.url == directFallback.bestAudioUrl }
                        ) {
                            candidates.add(
                                MusicAudioStreamOption(
                                    url = directFallback.bestAudioUrl,
                                    mimeType = "audio/mp4",
                                    bitrate = 128_000,
                                    audioQuality = "Standard",
                                    source = directFallback.source,
                                    isFullTrack = directFallback.isFullTrack
                                )
                            )
                        }
                    }
                }

                val progressiveCandidates = orderDownloadCandidates(candidates)
                val hlsCandidates = orderHlsFallbackCandidates(candidates)
                if (progressiveCandidates.isEmpty() && hlsCandidates.isEmpty()) {
                    if (attempt < 2) continue
                    throw (lastError ?: IllegalStateException("No downloadable audio stream available for this track."))
                }

                val attemptedSourcesThisPass = mutableSetOf<StreamSourceType>()

                for (option in progressiveCandidates) {
                    if (option.source != StreamSourceType.NONE) {
                        attemptedSourcesThisPass.add(option.source)
                    }
                    val urlsToTry = buildCandidateUrlsWithProxyFallback(option.url)
                    for (url in urlsToTry) {
                        if (!triedUrls.add(url)) continue
                        if (!allowResumeFromPart) {
                            runCatching { tempFile.delete() }
                        }
                        try {
                            val result = downloadUrlToFile(
                                videoId = videoId,
                                url = url,
                                fallbackMimeType = option.mimeType,
                                tempFile = tempFile,
                                allowResume = allowResumeFromPart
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
                            if (videoId !in pausedIds) {
                                runCatching { tempFile.delete() }
                            }
                        }
                    }
                    if (lastError == null && downloadedBytes >= MIN_VALID_AUDIO_BYTES) break
                }

                if ((lastError != null || downloadedBytes < MIN_VALID_AUDIO_BYTES) && hlsCandidates.isNotEmpty()) {
                    for (option in hlsCandidates) {
                        if (option.source != StreamSourceType.NONE) {
                            attemptedSourcesThisPass.add(option.source)
                        }
                        if (!triedUrls.add(option.url)) continue
                        runCatching { tempFile.delete() }
                        try {
                            val result = downloadHlsAudioToFile(
                                videoId = videoId,
                                playlistUrl = option.url,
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
                            Log.w(TAG, "HLS download fallback failed (attempt=$attempt, source=${option.source}): ${e.message}")
                            lastError = e
                            if (videoId !in pausedIds) {
                                runCatching { tempFile.delete() }
                            }
                        }
                    }
                }

                if (lastError == null && downloadedBytes >= MIN_VALID_AUDIO_BYTES) {
                    break
                }
                failedSources.addAll(attemptedSourcesThisPass)
            }

            if (lastError != null || downloadedBytes < MIN_VALID_AUDIO_BYTES || !tempFile.exists()) {
                val reason = lastError?.message?.takeIf { it.isNotBlank() } ?: "Unable to download audio stream."
                throw IllegalStateException("Download failed: $reason", lastError)
            }

            // Clean up any stale files with older extensions for this videoId
            for (ext in supportedExtensions) {
                File(targetDir, "$safeId.$ext").takeIf { it.exists() }?.delete()
            }
            val targetFile = File(targetDir, "$safeId.$PRIVATE_AUDIO_EXTENSION")
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            // Best-effort local artwork cache so offline downloads show cover art without internet
            val localArtFile = downloadArtworkBestEffort(safeId, resolvedThumbnail, targetDir = targetDir)
            val offlineTrack = savePrivateOfflineTrack(
                audioFile = targetFile,
                artFile = localArtFile,
                track = track,
                fallbackThumbnail = resolvedThumbnail,
                nowMs = System.currentTimeMillis()
            )
            Result.success(offlineTrack)
        } catch (e: CancellationException) {
            if (videoId !in pausedIds) {
                runCatching { tempFile.delete() }
            }
            throw e
        } catch (e: Exception) {
            if (videoId !in pausedIds) {
                runCatching { tempFile.delete() }
            }
            Result.failure(e)
        } finally {
            if (reportDownloadUi) {
                _downloadProgress.update { it - videoId }
            }
        }
    }

    private suspend fun tryExportCachedTrackToOffline(
        track: QueueTrack,
        preferredStreams: List<MusicAudioStreamOption>,
        safeId: String,
        targetDir: File = offlineDir
    ): OfflineTrack? {
        val videoId = track.videoId.trim()
        if (videoId.isBlank()) return null

        val keyCandidates = LinkedHashMap<String, String>()
        for (opt in preferredStreams) {
            val cacheKey = MediaCacheProvider.buildStableCacheKey(
                videoId = videoId,
                itag = opt.itag,
                mimeType = opt.mimeType
            )
            if (!cacheKey.isNullOrBlank()) {
                keyCandidates.putIfAbsent(cacheKey, inferAudioExtension(opt.mimeType, opt.url))
            }
        }
        val cacheKeys = runCatching { MediaCacheProvider.getCache(context).keys.toList() }.getOrDefault(emptyList())
        val prefix = "sdmusic:$videoId:"
        for (key in cacheKeys) {
            if (key.startsWith(prefix)) {
                keyCandidates.putIfAbsent(key, inferExtensionFromCacheKey(key))
            }
        }

        ensureProtectedDir(targetDir)
        for ((cacheKey, _) in keyCandidates) {
            if (!MediaCacheProvider.isKeyFullyCached(context, cacheKey)) continue
            val targetFile = File(targetDir, "$safeId.$PRIVATE_AUDIO_EXTENSION")
            val exportedBytes = MediaCacheProvider.exportCachedKeyToFile(context, cacheKey, targetFile)
            if (exportedBytes >= MIN_VALID_AUDIO_BYTES && targetFile.exists()) {
                for (otherExt in supportedExtensions) {
                    if (otherExt != PRIVATE_AUDIO_EXTENSION) {
                        runCatching { File(targetDir, "$safeId.$otherExt").delete() }
                    }
                }
                val localArtFile = downloadArtworkBestEffort(safeId, track.thumbnail, targetDir = targetDir)
                return savePrivateOfflineTrack(
                    audioFile = targetFile,
                    artFile = localArtFile,
                    track = track,
                    fallbackThumbnail = track.thumbnail,
                    nowMs = System.currentTimeMillis()
                )
            } else {
                runCatching { targetFile.delete() }
            }
        }
        return null
    }

    private fun inferExtensionFromCacheKey(cacheKey: String): String {
        val token = cacheKey.substringAfterLast(':').lowercase()
        return when {
            token.contains("webm") || token == "itag_249" || token == "itag_250" || token == "itag_251" -> "webm"
            token.contains("mpeg") || token.contains("mp3") -> "mp3"
            token.contains("ogg") -> "ogg"
            token.contains("opus") -> "opus"
            token.contains("aac") -> "aac"
            else -> "m4a"
        }
    }

    private data class DownloadFileResult(
        val bytesWritten: Long,
        val extension: String
    )

    private fun orderDownloadCandidates(raw: List<MusicAudioStreamOption>): List<MusicAudioStreamOption> {
        return raw
            .mapNotNull { opt ->
                val rawUrl = opt.url.trim()
                val httpsUrl = normalizeSafeHttpsUrl(rawUrl) ?: return@mapNotNull null
                val mime = opt.mimeType.lowercase()
                if (mime.contains("mpegurl") ||
                    mime.contains("dash+xml") ||
                    mime.contains("ms-sstr+xml") ||
                    httpsUrl.contains(".m3u8", ignoreCase = true) ||
                    httpsUrl.contains(".mpd", ignoreCase = true) ||
                    httpsUrl.contains(".ism", ignoreCase = true)
                ) {
                    null
                } else {
                    opt.copy(url = httpsUrl)
                }
            }
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<MusicAudioStreamOption> { sourcePriority(it) }
                    .thenByDescending { it.bitrate }
            )
    }

    private fun orderHlsFallbackCandidates(raw: List<MusicAudioStreamOption>): List<MusicAudioStreamOption> {
        return raw
            .mapNotNull { opt ->
                val rawUrl = opt.url.trim()
                val httpsUrl = normalizeSafeHttpsUrl(rawUrl) ?: return@mapNotNull null
                val mime = opt.mimeType.lowercase()
                if (mime.contains("mpegurl") || httpsUrl.contains(".m3u8", ignoreCase = true)) {
                    opt.copy(url = httpsUrl)
                } else {
                    null
                }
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
            opt.source == StreamSourceType.SAAVN ||
                host.contains("saavncdn.com") ||
                host.contains("cdnsrv.jio.com") -> 4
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

        if (parsed != null && host.endsWith("googlevideo.com")) {
            val headers = com.sdmusic.app.player.MediaCacheProvider.resolveGooglevideoHeaders(parsed)
            headers.forEach { (k, v) ->
                if (!k.equals("Accept", ignoreCase = true)) {
                    builder.header(k, v)
                }
            }
            if (!headers.containsKey("User-Agent")) {
                builder.header("User-Agent", defaultUserAgent)
            }
        } else {
            builder.header("User-Agent", defaultUserAgent)
        }

        return builder.build()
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
        tempFile: File,
        allowResume: Boolean = false
    ): DownloadFileResult {
        val parsed = url.toHttpUrlOrNull()
        val isGoogleVideo = parsed?.host?.lowercase()?.endsWith("googlevideo.com") == true
        val clenHint = parsed?.queryParameter("clen")?.toLongOrNull()?.takeIf { it > 0L }

        if (isGoogleVideo) {
            return downloadChunkedOrFull(videoId, url, clenHint, fallbackMimeType, tempFile, allowResume)
        }
        return downloadSingleRequest(videoId, url, fallbackMimeType, tempFile, allowResume)
    }

    private suspend fun fetchPlaylistText(playlistUrl: String): Pair<String, String> {
        val req = buildStreamRequest(playlistUrl)
        return executeCancellable(downloadHttpClient.newCall(req)) { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val finalUrl = normalizeSafeHttpsUrl(resp.request.url.toString()) ?: playlistUrl
            val text = resp.body?.string().orEmpty()
            if (text.isBlank()) {
                throw IllegalStateException("Empty HLS playlist")
            }
            finalUrl to text
        }
    }

    private fun resolveHlsChildUrl(basePlaylistUrl: String, rawRef: String): String? {
        val cleanRef = rawRef.trim()
        if (cleanRef.isEmpty()) return null
        val resolved = if (cleanRef.startsWith("http://", ignoreCase = true) ||
            cleanRef.startsWith("https://", ignoreCase = true)
        ) {
            cleanRef
        } else {
            val baseHttp = basePlaylistUrl.toHttpUrlOrNull() ?: return null
            baseHttp.resolve(cleanRef)?.toString() ?: return null
        }
        return normalizeSafeHttpsUrl(resolved)
    }

    private suspend fun downloadHlsAudioToFile(
        videoId: String,
        playlistUrl: String,
        fallbackMimeType: String,
        tempFile: File
    ): DownloadFileResult {
        val ctx = currentCoroutineContext()
        var (mediaPlaylistUrl, playlistText) = fetchPlaylistText(playlistUrl)

        // Resolve master playlist -> best audio or variant playlist
        if (playlistText.contains("#EXT-X-STREAM-INF") || playlistText.contains("#EXT-X-MEDIA:")) {
            val lines = playlistText.lineSequence().map { it.trim() }.toList()
            var selectedAudioUri: String? = null
            var bestVariantUri: String? = null
            var bestVariantBw = -1L

            for (i in lines.indices) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-MEDIA:") &&
                    line.contains("TYPE=AUDIO", ignoreCase = true)
                ) {
                    val uriMatch = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1)
                    if (!uriMatch.isNullOrBlank()) {
                        val isDefault = line.contains("DEFAULT=YES", ignoreCase = true)
                        if (selectedAudioUri == null || isDefault) {
                            selectedAudioUri = uriMatch
                        }
                    }
                } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    val bw = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    val nextLine = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    if (nextLine != null && bw >= bestVariantBw) {
                        bestVariantBw = bw
                        bestVariantUri = nextLine
                    }
                }
            }

            val chosenRef = selectedAudioUri ?: bestVariantUri
            if (!chosenRef.isNullOrBlank()) {
                val childUrl = resolveHlsChildUrl(mediaPlaylistUrl, chosenRef)
                    ?: throw IllegalStateException("Invalid HLS variant URL")
                val child = fetchPlaylistText(childUrl)
                mediaPlaylistUrl = child.first
                playlistText = child.second
            }
        }

        val lines = playlistText.lineSequence().map { it.trim() }.toList()
        if (lines.any { it.startsWith("#EXT-X-KEY:") && !it.contains("METHOD=NONE", ignoreCase = true) }) {
            throw IllegalStateException("Encrypted HLS stream is not supported for direct offline export")
        }

        val segmentUrls = mutableListOf<String>()
        for (line in lines) {
            if (line.startsWith("#EXT-X-MAP:")) {
                val initUri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1)
                if (!initUri.isNullOrBlank()) {
                    resolveHlsChildUrl(mediaPlaylistUrl, initUri)?.let(segmentUrls::add)
                }
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                resolveHlsChildUrl(mediaPlaylistUrl, line)?.let(segmentUrls::add)
            }
        }

        if (segmentUrls.isEmpty()) {
            throw IllegalStateException("HLS playlist contained no audio segments")
        }

        var totalBytesWritten = 0L
        var resolvedSegmentMime = fallbackMimeType
        val buffer = ByteArray(16 * 1024)
        FileOutputStream(tempFile, false).use { out ->
            val segCount = segmentUrls.size
            for ((idx, segUrl) in segmentUrls.withIndex()) {
                ctx.ensureActive()
                val req = buildStreamRequest(segUrl)
                executeCancellable(downloadHttpClient.newCall(req)) { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code}")
                    }
                    val ct = resp.header("Content-Type").orEmpty()
                    if (ct.isNotBlank() && !ct.contains("octet-stream", ignoreCase = true)) {
                        resolvedSegmentMime = ct
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty HLS segment")
                    body.byteStream().use { input ->
                        while (true) {
                            ctx.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            totalBytesWritten += read
                        }
                    }
                }
                val pct = ((idx + 1).toFloat() / segCount.toFloat()).coerceIn(0.05f, 0.99f)
                syncProgress(videoId, pct, totalBytesWritten, -1L)
            }
            out.flush()
        }

        if (totalBytesWritten < MIN_VALID_AUDIO_BYTES) {
            throw IllegalStateException("Downloaded HLS audio was incomplete ($totalBytesWritten bytes).")
        }

        val lastSeg = segmentUrls.lastOrNull().orEmpty()
        val cleanLastPath = lastSeg.substringBefore('#').substringBefore('?').lowercase()
        val ext = when {
            cleanLastPath.endsWith(".aac") -> "aac"
            cleanLastPath.endsWith(".mp3") -> "mp3"
            else -> inferAudioExtension(resolvedSegmentMime, lastSeg)
        }
        return DownloadFileResult(bytesWritten = totalBytesWritten, extension = ext)
    }

    /**
     * Downloads YouTube `googlevideo.com` audio using byte-range chunks (512 KB) to prevent
     * YouTube bandwidth throttling and mid-stream disconnects. Supports true byte-range resume
     * from an existing `.part` file when paused and resumed.
     */
    private suspend fun downloadChunkedOrFull(
        videoId: String,
        url: String,
        clenHint: Long?,
        fallbackMimeType: String,
        tempFile: File,
        allowResume: Boolean = false
    ): DownloadFileResult {
        var totalSize = clenHint ?: -1L
        var offset = if (allowResume && tempFile.exists()) tempFile.length().coerceAtLeast(0L) else 0L
        var resolvedContentType = fallbackMimeType
        var lastUiPct = 0.02f
        val buffer = ByteArray(16 * 1024)
        val ctx = currentCoroutineContext()

        val initialAppend = allowResume && offset > 0L
        var out = FileOutputStream(tempFile, initialAppend)
        try {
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

                        // Server ignored Range header and sent full 200 OK — restart file cleanly from byte 0.
                        if (resp.code == 200 && offset > 0L) {
                            runCatching { out.close() }
                            out = FileOutputStream(tempFile, false)
                            offset = 0L
                        }

                        var chunkRead = 0L
                        body.byteStream().use { input ->
                            while (true) {
                                ctx.ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                offset += read
                                chunkRead += read

                                val pct = if (totalSize > 0L) {
                                    (offset.toFloat() / totalSize.toFloat()).coerceIn(0.05f, 0.99f)
                                } else {
                                    (0.05f + (offset.toFloat() / (4f * 1024f * 1024f))).coerceIn(0.05f, 0.94f)
                                }
                                if (pct - lastUiPct >= 0.02f) {
                                    lastUiPct = pct
                                    syncProgress(videoId, pct, offset, totalSize)
                                }
                            }
                        }

                        shouldContinue = when {
                            resp.code == 200 -> false
                            totalSize > 0L && offset >= totalSize -> false
                            chunkRead == 0L -> false
                            totalSize <= 0L && chunkRead < CHUNK_SIZE_BYTES -> false
                            else -> true
                        }
                    }
                }

                if (!shouldContinue) break
            }
            out.flush()
        } finally {
            runCatching { out.close() }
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
        tempFile: File,
        allowResume: Boolean = false
    ): DownloadFileResult {
        val existingBytes = if (allowResume && tempFile.exists()) tempFile.length().coerceAtLeast(0L) else 0L
        val req = buildStreamRequest(
            url = url,
            rangeHeader = if (existingBytes > 0L) "bytes=$existingBytes-" else null
        )
        val ctx = currentCoroutineContext()
        return executeCancellable(downloadHttpClient.newCall(req)) { resp ->
            if (resp.code == 416 && existingBytes >= MIN_VALID_AUDIO_BYTES) {
                return@executeCancellable DownloadFileResult(
                    bytesWritten = existingBytes,
                    extension = inferAudioExtension(fallbackMimeType, url)
                )
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val contentType = resp.header("Content-Type").orEmpty()
            validateAudioContentType(contentType)
            val body = resp.body ?: throw IllegalStateException("Empty audio stream")
            val isPartial = resp.code == 206 && existingBytes > 0L
            var copied = if (isPartial) existingBytes else 0L
            val parsedTotal = parseContentRangeTotal(resp.header("Content-Range"))
            val total = when {
                parsedTotal > 0L -> parsedTotal
                body.contentLength() > 0L -> if (isPartial) existingBytes + body.contentLength() else body.contentLength()
                else -> -1L
            }
            val buffer = ByteArray(16 * 1024)
            var lastUiPct = if (total > 0L && copied > 0L) (copied.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else 0.02f

            body.byteStream().use { input ->
                FileOutputStream(tempFile, isPartial).use { output ->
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
                            syncProgress(videoId, pct, copied, total)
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
        val safeUrl = normalizeSafeHttpsUrl(thumbUrl) ?: return null
        return runCatching {
            val artFile = File(targetDir, "$safeId.jpg")
            val req = Request.Builder()
                .url(safeUrl)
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
            MediaStoreVault.deleteVaultEntries(context, safeId)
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

    internal fun normalizeSafeHttpsUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        val upgraded = if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://${trimmed.substring(7)}"
        } else {
            trimmed
        }
        val parsed = upgraded.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps) return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        val host = parsed.host.lowercase()
        if (host.isEmpty() || host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
            return null
        }
        return upgraded
    }

    companion object {
        const val OFFLINE_TRACKS_DIR_NAME = "offline_tracks"
        const val LEGACY_OFFLINE_DIR_NAME = "sd_offline_audio"
        const val AUTO_SAVE_DIR_NAME = "sd_auto_saved_audio"
        const val PRIVATE_AUDIO_EXTENSION = "sdmedia"
        const val NOMEDIA_FILE_NAME = ".nomedia"
        const val MAX_AUTO_SAVE_CACHE_BYTES: Long = 2L * 1024L * 1024L * 1024L
    }
}
