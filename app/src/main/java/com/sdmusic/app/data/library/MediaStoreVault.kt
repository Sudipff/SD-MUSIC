package com.sdmusic.app.data.library

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.player.MusicPlayerController
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Zero-permission durable download vault backed by `MediaStore.Downloads` on Android 10+ (API 29+).
 *
 * Files are written into `Download/SDMusicVault/` (manual) or `Download/SDMusicVault_Auto/` (auto-save)
 * using the non-audio extension `.sdmedia` and MIME type `application/octet-stream`, so:
 * - No extra storage permission is required on Android 10+.
 * - Files survive `Clear Cache`, `Clear Data`, and normal phone cache cleaners.
 * - Other music players, galleries, and media scanners never index or display them.
 * - Artwork is stored as `.sdimg` (`application/octet-stream`) to stay hidden from gallery apps.
 */
object MediaStoreVault {
    private const val TAG = "MediaStoreVault"
    const val MANUAL_SUBDIR = "SDMusicVault"
    const val AUTO_SUBDIR = "SDMusicVault_Auto"
    const val PRIVATE_AUDIO_EXT = OfflineDownloadManager.PRIVATE_AUDIO_EXTENSION
    const val PRIVATE_ARTWORK_EXT = "sdimg"
    private const val INDEX_FILE_NAME = "index.sdidx"
    private const val OCTET_MIME = "application/octet-stream"

    private val MANUAL_RELATIVE_PATH = "${Environment.DIRECTORY_DOWNLOADS}/$MANUAL_SUBDIR/"
    private val AUTO_RELATIVE_PATH = "${Environment.DIRECTORY_DOWNLOADS}/$AUTO_SUBDIR/"

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun isContentUri(path: String?): Boolean =
        !path.isNullOrBlank() && path.startsWith("content://", ignoreCase = true)

    fun relativePathFor(isAutoSave: Boolean): String =
        if (isAutoSave) AUTO_RELATIVE_PATH else MANUAL_RELATIVE_PATH

    /**
     * Copies [sourceFile] into the zero-permission `MediaStore.Downloads` vault as `<safeId>.sdmedia`.
     * Returns the resulting `content://` URI on success, or `null` if Scoped Storage is unavailable
     * (e.g., Android 9 or unit-test shadows) so callers can fall back to `context.filesDir`.
     */
    fun saveAudioFile(
        context: Context,
        sourceFile: File,
        safeId: String,
        isAutoSave: Boolean
    ): Uri? {
        if (!isSupported() || !sourceFile.exists() || sourceFile.length() <= 0L) return null
        val displayName = "$safeId.$PRIVATE_AUDIO_EXT"
        val relPath = relativePathFor(isAutoSave)
        return writeFileToDownloads(context, sourceFile, displayName, relPath)
    }

    /**
     * Copies [sourceFile] artwork into the zero-permission vault as `<safeId>.sdimg` so gallery apps
     * never index it and offline artwork survives `Clear Data`.
     */
    fun saveArtworkFile(
        context: Context,
        sourceFile: File,
        safeId: String,
        isAutoSave: Boolean
    ): Uri? {
        if (!isSupported() || !sourceFile.exists() || sourceFile.length() <= 0L) return null
        val displayName = "$safeId.$PRIVATE_ARTWORK_EXT"
        val relPath = relativePathFor(isAutoSave)
        return writeFileToDownloads(context, sourceFile, displayName, relPath)
    }

    private fun writeFileToDownloads(
        context: Context,
        sourceFile: File,
        displayName: String,
        relPath: String
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        return runCatching {
            // Remove any previous entry with the exact same name in this vault folder first
            deleteByNameAndPath(context, displayName, relPath)

            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, OCTET_MIME)
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching null

            try {
                val out = resolver.openOutputStream(uri, "w") ?: throw IllegalStateException("No output stream")
                out.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                    output.flush()
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                uri
            } catch (err: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw err
            }
        }.onFailure { err ->
            Log.d(TAG, "Vault write unavailable for $displayName: ${err.message}")
        }.getOrNull()
    }

    fun findAudioUri(context: Context, safeId: String, isAutoSave: Boolean? = null): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val displayName = "$safeId.$PRIVATE_AUDIO_EXT"
        val paths = when (isAutoSave) {
            true -> listOf(AUTO_RELATIVE_PATH)
            false -> listOf(MANUAL_RELATIVE_PATH)
            null -> listOf(MANUAL_RELATIVE_PATH, AUTO_RELATIVE_PATH)
        }
        for (relPath in paths) {
            findUriByNameAndPath(context, displayName, relPath)?.let { return it }
        }
        return null
    }

    fun findArtworkUri(context: Context, safeId: String, isAutoSave: Boolean? = null): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val displayName = "$safeId.$PRIVATE_ARTWORK_EXT"
        val paths = when (isAutoSave) {
            true -> listOf(AUTO_RELATIVE_PATH)
            false -> listOf(MANUAL_RELATIVE_PATH)
            null -> listOf(MANUAL_RELATIVE_PATH, AUTO_RELATIVE_PATH)
        }
        for (relPath in paths) {
            findUriByNameAndPath(context, displayName, relPath)?.let { return it }
        }
        return null
    }

    private fun findUriByNameAndPath(
        context: Context,
        displayName: String,
        relPath: String
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val normalizedNoSlash = relPath.trimEnd('/')
        return runCatching {
            val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.RELATIVE_PATH)
            val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND (${MediaStore.Downloads.RELATIVE_PATH} = ? OR ${MediaStore.Downloads.RELATIVE_PATH} = ?)"
            val args = arrayOf(displayName, relPath, normalizedNoSlash)
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID))
                    ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    fun deleteVaultEntries(context: Context, safeId: String): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var deleted = 0
        for (relPath in listOf(MANUAL_RELATIVE_PATH, AUTO_RELATIVE_PATH)) {
            deleted += deleteByNameAndPath(context, "$safeId.$PRIVATE_AUDIO_EXT", relPath)
            deleted += deleteByNameAndPath(context, "$safeId.$PRIVATE_ARTWORK_EXT", relPath)
        }
        return deleted
    }

    private fun deleteByNameAndPath(
        context: Context,
        displayName: String,
        relPath: String
    ): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        val resolver = context.contentResolver
        val normalizedNoSlash = relPath.trimEnd('/')
        return runCatching {
            val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND (${MediaStore.Downloads.RELATIVE_PATH} = ? OR ${MediaStore.Downloads.RELATIVE_PATH} = ?)"
            val args = arrayOf(displayName, relPath, normalizedNoSlash)
            resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, selection, args)
        }.getOrDefault(0)
    }

    fun deleteContentUri(context: Context, uriString: String): Boolean {
        if (!isContentUri(uriString)) return false
        return runCatching {
            context.contentResolver.delete(Uri.parse(uriString), null, null) > 0
        }.getOrDefault(false)
    }

    fun contentUriExists(context: Context, uriString: String): Boolean {
        if (!isContentUri(uriString)) return false
        return runCatching {
            val uri = Uri.parse(uriString)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.length != 0L
            } ?: false
        }.getOrDefault(false)
    }

    fun getVaultSizeBytes(context: Context): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0L
        return runCatching {
            var total = 0L
            val projection = arrayOf(MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.SIZE)
            val selection = "${MediaStore.Downloads.RELATIVE_PATH} IN (?, ?, ?, ?)"
            val args = arrayOf(
                MANUAL_RELATIVE_PATH,
                MANUAL_RELATIVE_PATH.trimEnd('/'),
                AUTO_RELATIVE_PATH,
                AUTO_RELATIVE_PATH.trimEnd('/')
            )
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol).orEmpty()
                    if (name.endsWith(".$PRIVATE_AUDIO_EXT", ignoreCase = true) ||
                        name.endsWith(".$PRIVATE_ARTWORK_EXT", ignoreCase = true)
                    ) {
                        total += cursor.getLong(sizeCol).coerceAtLeast(0L)
                    }
                }
            }
            total
        }.getOrDefault(0L)
    }

    fun sniffMimeType(context: Context, uriString: String): String {
        val header = runCatching {
            context.contentResolver.openInputStream(Uri.parse(uriString))?.use { input ->
                val buf = ByteArray(16)
                val read = input.read(buf)
                if (read > 0) buf.copyOf(read) else ByteArray(0)
            } ?: ByteArray(0)
        }.getOrDefault(ByteArray(0))
        return MusicPlayerController.sniffAudioMimeTypeFromBytes(header, fallbackPath = uriString)
    }

    /**
     * Persists the offline metadata catalog (`index.sdidx`) inside `Download/SDMusicVault/`
     * so track titles, artists, artwork URIs, and durations survive `Clear Data`.
     */
    fun persistIndex(context: Context, entries: List<OfflineTrack>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = context.contentResolver
        runCatching {
            val arr = JSONArray()
            for (entry in entries) {
                if (!isContentUri(entry.localPath)) continue
                arr.put(
                    JSONObject().apply {
                        put("videoId", entry.track.videoId)
                        put("title", entry.track.title)
                        put("artist", entry.track.artist)
                        put("thumbnail", entry.track.thumbnail)
                        put("durationSeconds", entry.track.durationSeconds ?: JSONObject.NULL)
                        put("localPath", entry.localPath)
                        put("sizeBytes", entry.sizeBytes)
                        put("downloadedAtMs", entry.downloadedAtMs)
                    }
                )
            }
            deleteByNameAndPath(context, INDEX_FILE_NAME, MANUAL_RELATIVE_PATH)
            if (arr.length() == 0) return@runCatching
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, INDEX_FILE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, OCTET_MIME)
                put(MediaStore.Downloads.RELATIVE_PATH, MANUAL_RELATIVE_PATH)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching
            try {
                resolver.openOutputStream(uri, "w")?.use { out ->
                    out.write(arr.toString().toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (err: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw err
            }
        }
    }

    /**
     * Reads back any accessible entries saved in `Download/SDMusicVault/index.sdidx`.
     */
    fun readIndexEntries(context: Context): List<OfflineTrack> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val uri = findUriByNameAndPath(context, INDEX_FILE_NAME, MANUAL_RELATIVE_PATH) ?: return emptyList()
        return runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: return@runCatching emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val videoId = obj.optString("videoId").trim()
                    val localPath = obj.optString("localPath").trim()
                    if (videoId.isEmpty() || !contentUriExists(context, localPath)) continue
                    val duration = if (obj.isNull("durationSeconds")) null else obj.optInt("durationSeconds")
                    add(
                        OfflineTrack(
                            track = QueueTrack(
                                videoId = videoId,
                                title = obj.optString("title", "Unknown Track"),
                                artist = obj.optString("artist", ""),
                                durationSeconds = duration,
                                thumbnail = obj.optString("thumbnail", "")
                            ),
                            localPath = localPath,
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            downloadedAtMs = obj.optLong("downloadedAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Deletes the legacy `index.sdidx` metadata file from `Download/SDMusicVault/`.
     */
    fun deleteIndex(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        return deleteByNameAndPath(context, INDEX_FILE_NAME, MANUAL_RELATIVE_PATH)
    }

    /**
     * Rescues any `.sdmedia` audio and `.sdimg` artwork files created by an earlier build inside
     * `Download/SDMusicVault/` or `Download/SDMusicVault_Auto/` back into app-private `filesDir`
     * so all downloads auto-delete on Uninstall, then removes the shared `Download/` copies.
     * Returns a map of old `content://` URI string -> new private absolute path.
     */
    fun migrateVaultToPrivateDirs(
        context: Context,
        manualTargetDir: File,
        autoTargetDir: File
    ): Map<String, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyMap()
        val migratedPaths = mutableMapOf<String, String>()
        val resolver = context.contentResolver

        val specs = listOf(
            MANUAL_RELATIVE_PATH to manualTargetDir,
            AUTO_RELATIVE_PATH to autoTargetDir
        )
        for ((relPath, targetDir) in specs) {
            val normalizedNoSlash = relPath.trimEnd('/')
            val rows = runCatching {
                val projection = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME
                )
                val selection = "${MediaStore.Downloads.RELATIVE_PATH} = ? OR ${MediaStore.Downloads.RELATIVE_PATH} = ?"
                val args = arrayOf(relPath, normalizedNoSlash)
                buildList {
                    resolver.query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        projection,
                        selection,
                        args,
                        null
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val name = cursor.getString(nameCol).orEmpty()
                            add(id to name)
                        }
                    }
                }
            }.getOrDefault(emptyList())

            for ((id, name) in rows) {
                val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                val destName = when {
                    name.endsWith(".$PRIVATE_AUDIO_EXT", ignoreCase = true) -> name
                    name.endsWith(".$PRIVATE_ARTWORK_EXT", ignoreCase = true) ->
                        "${name.substringBeforeLast('.')}.jpg"
                    name.equals(INDEX_FILE_NAME, ignoreCase = true) -> {
                        runCatching { resolver.delete(uri, null, null) }
                        continue
                    }
                    else -> continue
                }
                val destFile = File(targetDir, destName)
                val copied = runCatching {
                    if (!targetDir.exists()) targetDir.mkdirs()
                    if (destFile.exists() && destFile.length() > 0L) {
                        true
                    } else {
                        resolver.openInputStream(uri)?.use { input ->
                            destFile.outputStream().use { output ->
                                input.copyTo(output, bufferSize = 64 * 1024)
                                output.flush()
                            }
                        } != null && destFile.exists() && destFile.length() > 0L
                    }
                }.getOrDefault(false)
                if (copied) {
                    if (name.endsWith(".$PRIVATE_AUDIO_EXT", ignoreCase = true)) {
                        migratedPaths[uri.toString()] = destFile.absolutePath
                    }
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }
        deleteIndex(context)
        return migratedPaths
    }
}
