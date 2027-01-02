package com.sdmusic.app.data.update

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.MainActivity
import com.sdmusic.app.R
import com.sdmusic.app.core.security.LocalDataCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class AppVersionManifest(
    val versionCode: Int,
    val versionName: String,
    val updateUrl: String?,
    val apkDownloadUrl: String? = null,
    val apkFileName: String? = null,
    val apkSizeBytes: Long? = null,
    val releaseNotes: String,
    val mandatory: Boolean,
    val minSupportedVersionCode: Int
)

@Immutable
sealed interface AppUpdateStatus {
    data object Idle : AppUpdateStatus
    data object Checking : AppUpdateStatus
    data class UpToDate(val currentVersionName: String) : AppUpdateStatus
    data class Available(val manifest: AppVersionManifest) : AppUpdateStatus
    data class Downloading(
        val manifest: AppVersionManifest,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progressPercent: Int
    ) : AppUpdateStatus
    data class ReadyToInstall(
        val manifest: AppVersionManifest,
        val apkFilePath: String,
        val fileSizeBytes: Long
    ) : AppUpdateStatus
    data class ReadyToRestart(val manifest: AppVersionManifest) : AppUpdateStatus
    data class Error(
        val message: String,
        val retryManifest: AppVersionManifest? = null
    ) : AppUpdateStatus
}

@Immutable
data class AppUpdateUiState(
    val status: AppUpdateStatus = AppUpdateStatus.Idle,
    val currentVersionName: String = cleanVersionName(BuildConfig.VERSION_NAME),
    val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    val showUpdateDialog: Boolean = false,
    val showDownloadDialog: Boolean = false,
    val showReadyToInstallDialog: Boolean = false,
    val showHomeInstallBanner: Boolean = false,
    val showRestartDialog: Boolean = false,
    val isDownloadingInBackground: Boolean = false,
    val pendingInstallAfterPermission: Boolean = false,
    val lastCheckedAtMs: Long? = null,
    val lastCheckFailedAtMs: Long? = null
)

private fun cleanVersionName(raw: String): String {
    return raw.trim()
        .removePrefix("v")
        .removePrefix("V")
        .substringBefore('-')
        .ifBlank { "1.0.0" }
}

/**
 * Checks GitHub Releases API (with fallback to manifest JSON), downloads APK assets
 * with foreground/background progress tracking, posts smart in-app or system
 * completion notifications, persists downloaded APKs across restarts, and
 * launches the Android installer + package-replaced restart flow.
 */
class AppUpdateManager(
    baseHttpClient: OkHttpClient,
    private val versionFileUrl: String = BuildConfig.UPDATE_VERSION_URL,
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val currentVersionName: String = cleanVersionName(BuildConfig.VERSION_NAME),
    appContext: Context? = null,
    private val supportedAbis: Array<String> = Build.SUPPORTED_ABIS ?: emptyArray(),
    private val versionFileUrlProvider: (() -> String)? = null
) {
    private fun currentVersionFileUrl(): String {
        return versionFileUrlProvider?.invoke()?.takeIf { it.isNotBlank() } ?: versionFileUrl
    }

    private val appCtx: Context? = appContext?.applicationContext

    private val httpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val downloadHttpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    @Volatile
    private var isAppInForeground: Boolean = true
    @Volatile
    private var dismissedLaterVersionInSession: String? = null
    @Volatile
    private var lastNotificationProgressMs: Long = 0L
    private val notificationLock = Any()
    @Volatile
    private var downloadNotificationFinalized: Boolean = false
    @Volatile
    private var cachedRecentReleases: List<AppReleaseSummary> = emptyList()
    @Volatile
    private var cachedRecentReleasesAtMs: Long = 0L
    private val checkInFlight = AtomicBoolean(false)
    @Volatile
    private var lastManualCheckAtMs: Long = 0L
    @Volatile
    private var rateLimitedUntilMs: Long = 0L

    var onInAppDownloadCompleteNotice: ((AppVersionManifest) -> Unit)? = null
    var onDownloadFailedNotice: ((String) -> Unit)? = null

    private val _uiState = MutableStateFlow(
        AppUpdateUiState(
            currentVersionName = currentVersionName,
            currentVersionCode = currentVersionCode
        )
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    init {
        runCatching { restoreSavedUpdateIfValid() }
    }

    fun setAppForegroundState(inForeground: Boolean) {
        isAppInForeground = inForeground
        val snapshot = _uiState.value
        val status = snapshot.status
        if (!inForeground && status is AppUpdateStatus.Downloading) {
            postDownloadProgressNotification(
                manifest = status.manifest,
                progressPercent = status.progressPercent,
                indeterminate = status.totalBytes <= 0L,
                force = true
            )
        } else if (inForeground && status is AppUpdateStatus.ReadyToInstall) {
            cancelUpdateNotification()
        }
    }

    private fun restoreSavedUpdateIfValid() {
        val ctx = appCtx ?: return
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val apkPath = readEncryptedString(prefs, KEY_APK_PATH).orEmpty()
        val versionName = readEncryptedString(prefs, KEY_VERSION_NAME).orEmpty()
        val versionCode = readEncryptedInt(prefs, KEY_VERSION_CODE, 0)
        if (apkPath.isBlank() || versionName.isBlank()) return

        val apkFile = resolveConfinedApkFile(ctx, apkPath)
        val stillNewer = isNewerVersion(
            remoteCode = versionCode,
            remoteName = versionName,
            localCode = currentVersionCode,
            localName = currentVersionName
        )
        if (!stillNewer || apkFile == null || !apkFile.exists() || apkFile.length() <= 0L) {
            cleanupUpdateDirectory(ctx)
            clearSavedDownloadPrefs(ctx)
            return
        }

        val manifest = AppVersionManifest(
            versionCode = versionCode,
            versionName = cleanVersionName(versionName),
            updateUrl = readEncryptedString(prefs, KEY_UPDATE_URL),
            apkDownloadUrl = readEncryptedString(prefs, KEY_APK_DOWNLOAD_URL),
            apkFileName = apkFile.name,
            apkSizeBytes = apkFile.length(),
            releaseNotes = readEncryptedString(prefs, KEY_RELEASE_NOTES).orEmpty(),
            mandatory = readEncryptedBoolean(prefs, KEY_MANDATORY, false),
            minSupportedVersionCode = 0
        )
        _uiState.update {
            it.copy(
                status = AppUpdateStatus.ReadyToInstall(
                    manifest = manifest,
                    apkFilePath = apkFile.absolutePath,
                    fileSizeBytes = apkFile.length()
                ),
                showHomeInstallBanner = true
            )
        }
    }

    suspend fun checkForUpdate(isManual: Boolean = false): AppUpdateStatus {
        val currentState = _uiState.value
        val currentStatus = currentState.status
        if (currentStatus is AppUpdateStatus.Downloading) {
            if (isManual) {
                _uiState.update { it.copy(showDownloadDialog = true, isDownloadingInBackground = false) }
            }
            return currentStatus
        }
        if (!checkInFlight.compareAndSet(false, true)) {
            return _uiState.value.status
        }
        try {
            val nowMs = System.currentTimeMillis()
            if (isManual && nowMs < rateLimitedUntilMs) {
                val err = AppUpdateStatus.Error("Too many update checks. Please wait a minute and try again.")
                _uiState.update { it.copy(status = err, lastCheckFailedAtMs = nowMs) }
                return err
            }
            if (isManual &&
                lastManualCheckAtMs > 0L &&
                (nowMs - lastManualCheckAtMs) < MANUAL_CHECK_COOLDOWN_MS &&
                currentStatus !is AppUpdateStatus.Idle
            ) {
                return currentStatus
            }
            if (isManual) {
                lastManualCheckAtMs = nowMs
            }

            val activeEndpoint = currentVersionFileUrl()
            if (currentStatus is AppUpdateStatus.ReadyToInstall) {
                val fileExists = runCatching {
                    File(currentStatus.apkFilePath).let { it.exists() && it.length() > 0L }
                }.getOrDefault(false)
                if (fileExists) {
                    val safeEndpoint = validateSafeHttpsUrl(activeEndpoint)
                    if (safeEndpoint != null && nowMs >= rateLimitedUntilMs) {
                        val newerManifest = try {
                            withContext(Dispatchers.IO) { fetchVersionManifestWithFallback(safeEndpoint) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (e is HttpRateLimitOrServerException) {
                                rateLimitedUntilMs = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS
                            }
                            null
                        }
                        if (newerManifest != null && isNewerVersion(
                                remoteCode = newerManifest.versionCode,
                                remoteName = newerManifest.versionName,
                                localCode = currentStatus.manifest.versionCode,
                                localName = currentStatus.manifest.versionName
                            )
                        ) {
                            val effectiveMandatory = newerManifest.mandatory ||
                                (newerManifest.minSupportedVersionCode > 0 && currentVersionCode < newerManifest.minSupportedVersionCode)
                            val resolvedNewer = newerManifest.copy(mandatory = effectiveMandatory)
                            val suppressedForSession = !isManual &&
                                !resolvedNewer.mandatory &&
                                dismissedLaterVersionInSession == resolvedNewer.versionName
                            val status = AppUpdateStatus.Available(resolvedNewer)
                            _uiState.update {
                                it.copy(
                                    status = status,
                                    showUpdateDialog = !suppressedForSession,
                                    showReadyToInstallDialog = false,
                                    showHomeInstallBanner = false,
                                    showRestartDialog = false,
                                    lastCheckedAtMs = System.currentTimeMillis()
                                )
                            }
                            return status
                        }
                    }
                    if (isManual) {
                        _uiState.update { it.copy(showReadyToInstallDialog = true, showUpdateDialog = false) }
                    }
                    return currentStatus
                } else {
                    appCtx?.let { runCatching { clearSavedDownloadPrefs(it) } }
                }
            }
            if (!isManual && currentStatus is AppUpdateStatus.ReadyToRestart) {
                _uiState.update { it.copy(showRestartDialog = true) }
                return currentStatus
            }

            val safeEndpoint = validateSafeHttpsUrl(activeEndpoint)
            if (safeEndpoint == null) {
                val err = AppUpdateStatus.Error("Invalid update endpoint configuration.")
                if (isManual) {
                    _uiState.update { it.copy(status = err, lastCheckFailedAtMs = System.currentTimeMillis()) }
                }
                return err
            }

            _uiState.update { it.copy(status = AppUpdateStatus.Checking) }

            return try {
                val manifest = withContext(Dispatchers.IO) {
                    fetchVersionManifestWithFallback(safeEndpoint)
                }
                val now = System.currentTimeMillis()
                val updateAvailable = isNewerVersion(
                    remoteCode = manifest.versionCode,
                    remoteName = manifest.versionName,
                    localCode = currentVersionCode,
                    localName = currentVersionName
                )

                if (updateAvailable) {
                    val effectiveMandatory = manifest.mandatory ||
                        (manifest.minSupportedVersionCode > 0 && currentVersionCode < manifest.minSupportedVersionCode)
                    val resolvedManifest = manifest.copy(mandatory = effectiveMandatory)

                    // Check if this exact version is already downloaded cleanly on disk.
                    val preDownloaded = runCatching { findExistingDownloadedApk(resolvedManifest) }.getOrNull()
                    if (preDownloaded != null) {
                        val readyStatus = AppUpdateStatus.ReadyToInstall(
                            manifest = resolvedManifest,
                            apkFilePath = preDownloaded.absolutePath,
                            fileSizeBytes = preDownloaded.length()
                        )
                        appCtx?.let { runCatching { saveDownloadedMetadata(it, resolvedManifest, preDownloaded) } }
                        _uiState.update {
                            it.copy(
                                status = readyStatus,
                                showUpdateDialog = false,
                                showDownloadDialog = false,
                                showReadyToInstallDialog = isManual,
                                showHomeInstallBanner = true,
                                showRestartDialog = false,
                                lastCheckedAtMs = now,
                                lastCheckFailedAtMs = null
                            )
                        }
                        return readyStatus
                    }

                    val suppressedForSession = !isManual &&
                        !resolvedManifest.mandatory &&
                        dismissedLaterVersionInSession == resolvedManifest.versionName
                    val status = AppUpdateStatus.Available(resolvedManifest)
                    _uiState.update {
                        it.copy(
                            status = status,
                            showUpdateDialog = !suppressedForSession,
                            showRestartDialog = false,
                            lastCheckedAtMs = now,
                            lastCheckFailedAtMs = null
                        )
                    }
                    if (!isAppInForeground) {
                        notifyNewReleaseIfNeeded(resolvedManifest)
                    }
                    status
                } else {
                    val status = AppUpdateStatus.UpToDate(currentVersionName)
                    _uiState.update {
                        it.copy(
                            status = status,
                            showUpdateDialog = false,
                            showReadyToInstallDialog = false,
                            showHomeInstallBanner = false,
                            lastCheckedAtMs = now,
                            lastCheckFailedAtMs = null
                        )
                    }
                    status
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is HttpRateLimitOrServerException) {
                    rateLimitedUntilMs = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS
                }
                val message = e.message?.takeIf { it.isNotBlank() } ?: "Unable to check for updates right now."
                val status = AppUpdateStatus.Error(message)
                _uiState.update {
                    it.copy(
                        status = if (isManual) status else it.status.takeUnless { s -> s is AppUpdateStatus.Checking } ?: AppUpdateStatus.Idle,
                        lastCheckFailedAtMs = System.currentTimeMillis()
                    )
                }
                status
            }
        } finally {
            checkInFlight.set(false)
            _uiState.update { cur ->
                if (cur.status is AppUpdateStatus.Checking) {
                    cur.copy(status = AppUpdateStatus.Idle)
                } else {
                    cur
                }
            }
        }
    }

    /**
     * Starts downloading the release APK into app-private storage if an APK asset URL is present.
     * Returns true if in-app download started, false if the caller should open the fallback browser URL.
     */
    fun startApkDownload(manifest: AppVersionManifest): Boolean {
        val ctx = appCtx ?: return false
        val directApkUrl = manifest.apkDownloadUrl
            ?.takeIf { validateSafeHttpsUrl(it) != null }
            ?: manifest.updateUrl
                ?.takeIf { validateSafeHttpsUrl(it) != null && it.substringBefore('?').endsWith(".apk", ignoreCase = true) }
            ?: return false

        // If already downloaded on disk, jump straight to ReadyToInstall
        findExistingDownloadedApk(manifest)?.let { existingFile ->
            saveDownloadedMetadata(ctx, manifest, existingFile)
            _uiState.update {
                it.copy(
                    status = AppUpdateStatus.ReadyToInstall(
                        manifest = manifest,
                        apkFilePath = existingFile.absolutePath,
                        fileSizeBytes = existingFile.length()
                    ),
                    showUpdateDialog = false,
                    showDownloadDialog = false,
                    showReadyToInstallDialog = true,
                    showHomeInstallBanner = true,
                    isDownloadingInBackground = false
                )
            }
            return true
        }

        if (_uiState.value.status is AppUpdateStatus.Downloading && downloadJob?.isActive == true) {
            _uiState.update {
                it.copy(
                    showUpdateDialog = false,
                    showDownloadDialog = true,
                    isDownloadingInBackground = false
                )
            }
            return true
        }

        downloadJob?.cancel()
        downloadNotificationFinalized = false
        val initialTotal = manifest.apkSizeBytes ?: -1L
        _uiState.update {
            it.copy(
                status = AppUpdateStatus.Downloading(
                    manifest = manifest,
                    bytesDownloaded = 0L,
                    totalBytes = initialTotal,
                    progressPercent = 0
                ),
                showUpdateDialog = false,
                showDownloadDialog = true,
                showReadyToInstallDialog = false,
                isDownloadingInBackground = false
            )
        }

        downloadJob = managerScope.launch {
            val updatesDir = File(ctx.filesDir, UPDATES_DIR_NAME).apply { mkdirs() }
            val targetName = sanitizeApkFileName(manifest.apkFileName, manifest.versionName)
            val partFile = File(updatesDir, "$targetName.part")
            val finalFile = File(updatesDir, targetName)
            runCatching { partFile.delete() }

            try {
                downloadApkToFile(
                    url = directApkUrl,
                    manifest = manifest,
                    partFile = partFile,
                    finalFile = finalFile
                )
                saveDownloadedMetadata(ctx, manifest, finalFile)
                val snapshot = _uiState.value
                val inForegroundNow = isAppInForeground
                val watchingDialog = snapshot.showDownloadDialog && !snapshot.isDownloadingInBackground && inForegroundNow

                synchronized(notificationLock) {
                    downloadNotificationFinalized = true
                    cancelUpdateNotification()
                    if (!inForegroundNow) {
                        postReadyToInstallSystemNotification(ctx, manifest)
                    }
                    _uiState.update {
                        it.copy(
                            status = AppUpdateStatus.ReadyToInstall(
                                manifest = manifest,
                                apkFilePath = finalFile.absolutePath,
                                fileSizeBytes = finalFile.length()
                            ),
                            showDownloadDialog = false,
                            showUpdateDialog = false,
                            showReadyToInstallDialog = watchingDialog,
                            showHomeInstallBanner = true,
                            isDownloadingInBackground = false
                        )
                    }
                }

                if (inForegroundNow && !watchingDialog) {
                    withContext(Dispatchers.Main) {
                        onInAppDownloadCompleteNotice?.invoke(manifest)
                    }
                }
            } catch (e: CancellationException) {
                runCatching { partFile.delete() }
                cancelUpdateNotification()
                _uiState.update {
                    it.copy(
                        status = AppUpdateStatus.Available(manifest),
                        showDownloadDialog = false,
                        isDownloadingInBackground = false
                    )
                }
                throw e
            } catch (e: Exception) {
                runCatching { partFile.delete() }
                cancelUpdateNotification()
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Update download failed."
                _uiState.update {
                    it.copy(
                        status = AppUpdateStatus.Error(msg, retryManifest = manifest),
                        showDownloadDialog = false,
                        isDownloadingInBackground = false
                    )
                }
                withContext(Dispatchers.Main) {
                    onDownloadFailedNotice?.invoke(msg)
                }
            }
        }
        return true
    }

    private fun downloadApkToFile(
        url: String,
        manifest: AppVersionManifest,
        partFile: File,
        finalFile: File
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SD-MUSIC-Android/$currentVersionName")
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            .get()
            .build()

        downloadHttpClient.newCall(request).execute().use { response ->
            if (validateSafeHttpsUrl(response.request.url.toString()) == null) {
                throw IllegalStateException("Blocked unsafe redirect while downloading update.")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("Download failed (HTTP ${response.code}).")
            }
            val body = response.body ?: throw IllegalStateException("Empty APK response.")
            val headerLength = body.contentLength().takeIf { it > 0L }
            val totalBytes = headerLength ?: manifest.apkSizeBytes?.takeIf { it > 0L } ?: -1L

            var downloadedBytes = 0L
            var lastEmitElapsed = 0L
            var lastPct = -1

            body.byteStream().use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        if (downloadJob?.isCancelled == true) {
                            throw CancellationException("Download cancelled by user.")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read

                        val pct = if (totalBytes > 0L) {
                            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                        val nowElapsed = SystemClock.elapsedRealtime()
                        if (pct != lastPct || nowElapsed - lastEmitElapsed >= 150L) {
                            lastPct = pct
                            lastEmitElapsed = nowElapsed
                            _uiState.update { cur ->
                                cur.copy(
                                    status = AppUpdateStatus.Downloading(
                                        manifest = manifest,
                                        bytesDownloaded = downloadedBytes,
                                        totalBytes = totalBytes,
                                        progressPercent = pct
                                    )
                                )
                            }
                            if (_uiState.value.isDownloadingInBackground || !isAppInForeground) {
                                postDownloadProgressNotification(
                                    manifest = manifest,
                                    progressPercent = pct,
                                    indeterminate = totalBytes <= 0L,
                                    force = false
                                )
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (downloadedBytes <= 0L) {
                throw IllegalStateException("Downloaded APK file is empty.")
            }
            if (headerLength != null && downloadedBytes < headerLength) {
                throw IllegalStateException("Download incomplete ($downloadedBytes / $headerLength bytes).")
            }

            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
        }
    }

    fun moveDownloadToBackground() {
        val current = _uiState.value
        val downloading = current.status as? AppUpdateStatus.Downloading ?: return
        _uiState.update {
            it.copy(
                showDownloadDialog = false,
                showUpdateDialog = false,
                isDownloadingInBackground = true
            )
        }
        postDownloadProgressNotification(
            manifest = downloading.manifest,
            progressPercent = downloading.progressPercent,
            indeterminate = downloading.totalBytes <= 0L,
            force = true
        )
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        cancelUpdateNotification()
        val manifest = when (val st = _uiState.value.status) {
            is AppUpdateStatus.Downloading -> st.manifest
            is AppUpdateStatus.Error -> st.retryManifest
            else -> null
        }
        _uiState.update {
            it.copy(
                status = if (manifest != null) AppUpdateStatus.Available(manifest) else AppUpdateStatus.Idle,
                showDownloadDialog = false,
                isDownloadingInBackground = false
            )
        }
    }

    fun openDownloadProgressDialog() {
        if (_uiState.value.status is AppUpdateStatus.Downloading) {
            _uiState.update {
                it.copy(showDownloadDialog = true, isDownloadingInBackground = false)
            }
        }
    }

    fun dismissReadyToInstallDialog() {
        val current = _uiState.value.status as? AppUpdateStatus.ReadyToInstall ?: return
        if (current.manifest.mandatory) return
        _uiState.update { it.copy(showReadyToInstallDialog = false) }
    }

    fun dismissHomeInstallBanner() {
        _uiState.update { it.copy(showHomeInstallBanner = false) }
    }

    /**
     * Launches the Android package installer for the already-downloaded APK.
     * Requests the per-app "Install unknown apps" permission cleanly first if needed.
     */
    fun installDownloadedApk(context: Context): InstallLaunchOutcome {
        val ready = _uiState.value.status as? AppUpdateStatus.ReadyToInstall
            ?: return InstallLaunchOutcome.NO_READY_APK
        val apkFile = resolveConfinedApkFile(context, ready.apkFilePath)
        if (apkFile == null || !apkFile.exists() || apkFile.length() <= 0L) {
            appCtx?.let { clearSavedDownloadPrefs(it) }
            _uiState.update {
                it.copy(
                    status = AppUpdateStatus.Available(ready.manifest),
                    showReadyToInstallDialog = false,
                    showHomeInstallBanner = false,
                    showUpdateDialog = true
                )
            }
            return InstallLaunchOutcome.APK_MISSING
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            _uiState.update { it.copy(pendingInstallAfterPermission = true) }
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching {
                context.startActivity(permIntent)
                true
            }.getOrDefault(false)
            return if (started) InstallLaunchOutcome.NEEDS_INSTALL_PERMISSION else InstallLaunchOutcome.FAILED
        }

        _uiState.update {
            it.copy(
                pendingInstallAfterPermission = false,
                showReadyToInstallDialog = false
            )
        }
        cancelUpdateNotification()

        val apkUri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
        }.getOrNull() ?: return InstallLaunchOutcome.FAILED

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(installIntent)
            true
        }.getOrDefault(false)
        return if (launched) InstallLaunchOutcome.INSTALLER_LAUNCHED else InstallLaunchOutcome.FAILED
    }

    fun onAppResumed(activity: Activity): String? {
        val updatedVersion = consumeJustUpdatedVersion(activity)
        val pendingPerm = _uiState.value.pendingInstallAfterPermission
        if (pendingPerm &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls())
        ) {
            installDownloadedApk(activity)
        }
        return updatedVersion
    }

    fun onExternalInstallNotificationOpened() {
        when (_uiState.value.status) {
            is AppUpdateStatus.ReadyToInstall -> {
                _uiState.update {
                    it.copy(
                        showReadyToInstallDialog = true,
                        showHomeInstallBanner = true
                    )
                }
            }
            is AppUpdateStatus.ReadyToRestart -> {
                _uiState.update { it.copy(showRestartDialog = true) }
            }
            else -> Unit
        }
    }

    fun markUpdateApplied(manifest: AppVersionManifest) {
        _uiState.update {
            it.copy(
                status = AppUpdateStatus.ReadyToRestart(manifest),
                showUpdateDialog = false,
                showDownloadDialog = false,
                showReadyToInstallDialog = false,
                showRestartDialog = true
            )
        }
    }

    fun showPendingPromptIfAny() {
        val current = _uiState.value
        when (current.status) {
            is AppUpdateStatus.Downloading -> {
                _uiState.update { it.copy(showDownloadDialog = true, isDownloadingInBackground = false) }
            }
            is AppUpdateStatus.ReadyToInstall -> {
                _uiState.update { it.copy(showReadyToInstallDialog = true, showUpdateDialog = false) }
            }
            is AppUpdateStatus.ReadyToRestart -> {
                _uiState.update { it.copy(showRestartDialog = true, showUpdateDialog = false) }
            }
            is AppUpdateStatus.Available -> {
                _uiState.update { it.copy(showUpdateDialog = true) }
            }
            else -> Unit
        }
    }

    fun dismissUpdateDialog() {
        val current = _uiState.value.status
        if (current is AppUpdateStatus.Available) {
            if (current.manifest.mandatory) return
            dismissedLaterVersionInSession = current.manifest.versionName
        }
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun dismissRestartDialog() {
        val current = _uiState.value.status
        if (current is AppUpdateStatus.ReadyToRestart && current.manifest.mandatory) return
        _uiState.update { it.copy(showRestartDialog = false) }
    }

    private fun findExistingDownloadedApk(manifest: AppVersionManifest): File? {
        val ctx = appCtx ?: return null
        val updatesDir = File(ctx.filesDir, UPDATES_DIR_NAME)
        if (!updatesDir.exists()) return null
        val targetName = sanitizeApkFileName(manifest.apkFileName, manifest.versionName)
        val candidate = File(updatesDir, targetName)
        if (!candidate.exists() || candidate.length() <= 0L) return null
        val expectedSize = manifest.apkSizeBytes
        if (expectedSize != null && expectedSize > 0L && candidate.length() != expectedSize) {
            return null
        }
        return candidate
    }

    private fun postDownloadProgressNotification(
        manifest: AppVersionManifest,
        progressPercent: Int,
        indeterminate: Boolean,
        force: Boolean
    ) {
        val ctx = appCtx ?: return
        if (!hasNotificationPermission(ctx)) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastNotificationProgressMs < 500L) return
        lastNotificationProgressMs = now

        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        ensureUpdateNotificationChannel(ctx, nm)

        val tapIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_APP_UPDATE_INSTALL, true)
        }
        val pi = PendingIntent.getActivity(
            ctx,
            UPDATE_NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(ctx, UPDATE_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle("Downloading SD MUSIC v${manifest.versionName}")
            .setContentText(if (indeterminate) "Downloading update..." else "$progressPercent% downloaded")
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()

        synchronized(notificationLock) {
            if (downloadNotificationFinalized || _uiState.value.status !is AppUpdateStatus.Downloading) return
            runCatching { nm.notify(UPDATE_NOTIFICATION_ID, notification) }
        }
    }

    private fun postReadyToInstallSystemNotification(
        ctx: Context,
        manifest: AppVersionManifest
    ) {
        if (!hasNotificationPermission(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        ensureUpdateNotificationChannel(ctx, nm)

        val tapIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_APP_UPDATE_INSTALL, true)
        }
        val pi = PendingIntent.getActivity(
            ctx,
            UPDATE_NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(ctx, UPDATE_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle("SD MUSIC v${manifest.versionName} Ready to Install")
            .setContentText("Download complete. Tap to install and update.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        synchronized(notificationLock) {
            runCatching { nm.notify(UPDATE_NOTIFICATION_ID, notification) }
        }
    }

    /**
     * Posts a deduplicated system-level notification when a newer release version is available.
     * Returns true if the notification was posted, false if skipped (same/older version, already
     * notified, missing context, or notification permission not granted).
     */
    fun notifyNewReleaseIfNeeded(manifest: AppVersionManifest): Boolean {
        val ctx = appCtx ?: return false
        if (!hasNotificationPermission(ctx)) return false
        val cleanVer = cleanVersionName(manifest.versionName)
        if (cleanVer.isBlank()) return false
        if (!isNewerVersion(
                remoteCode = manifest.versionCode,
                remoteName = cleanVer,
                localCode = currentVersionCode,
                localName = currentVersionName
            )
        ) {
            return false
        }

        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastNotified = prefs.getString(KEY_LAST_NOTIFIED_RELEASE_VERSION, null)
        if (lastNotified == cleanVer) return false

        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        ensureUpdateNotificationChannel(ctx, nm)

        val tapIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_APP_UPDATE_PROMPT, true)
        }
        val pi = PendingIntent.getActivity(
            ctx,
            NEW_RELEASE_NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (manifest.mandatory) {
            "Important update: SD MUSIC v$cleanVer"
        } else {
            "New update: SD MUSIC v$cleanVer"
        }
        val summaryLine = manifest.releaseNotes
            .lineSequence()
            .map { it.trim().removePrefix("-").removePrefix("*").trim() }
            .firstOrNull { it.isNotBlank() }
            ?.take(140)
            ?: "Tap to download the latest version of SD MUSIC."

        val notification = NotificationCompat.Builder(ctx, UPDATE_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle(title)
            .setContentText(summaryLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summaryLine))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        val posted = runCatching {
            nm.notify(NEW_RELEASE_NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
        if (posted) {
            prefs.edit().putString(KEY_LAST_NOTIFIED_RELEASE_VERSION, cleanVer).apply()
        }
        return posted
    }

    private fun cancelUpdateNotification() {
        val ctx = appCtx ?: return
        synchronized(notificationLock) {
            runCatching {
                ctx.getSystemService(NotificationManager::class.java)?.cancel(UPDATE_NOTIFICATION_ID)
            }
        }
    }

    private fun ensureUpdateNotificationChannel(ctx: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (nm.getNotificationChannel(UPDATE_NOTIFICATION_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        UPDATE_NOTIFICATION_CHANNEL_ID,
                        ctx.getString(R.string.update_notification_channel_name),
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = ctx.getString(R.string.update_notification_channel_description)
                    }
                )
            }
        }
    }

    private fun hasNotificationPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun fetchVersionManifestWithFallback(url: String): AppVersionManifest {
        return try {
            fetchVersionManifest(url)
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            if (err is HttpNotFoundException && url.endsWith("/releases/latest", ignoreCase = true)) {
                val listUrl = url.removeSuffix("/latest") + "?per_page=10"
                try {
                    return fetchVersionManifest(listUrl)
                } catch (listErr: Exception) {
                    if (listErr is CancellationException) throw listErr
                    return fetchLatestVersionFromGitHubWebFallback(url) ?: throw listErr
                }
            }
            if (err is HttpRateLimitOrServerException || err is HttpNotFoundException) {
                fetchLatestVersionFromGitHubWebFallback(url)?.let { return it }
            }
            throw err
        }
    }

    private fun fetchLatestVersionFromGitHubWebFallback(apiUrl: String): AppVersionManifest? {
        val repoPath = extractGitHubRepoPath(apiUrl) ?: return null
        val webLatestUrl = "https://github.com/$repoPath/releases/latest"
        val request = Request.Builder()
            .url(webLatestUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "SD-MUSIC-Android/$currentVersionName")
            .head()
            .build()
        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                val finalUrl = response.request.url.toString()
                if (validateSafeHttpsUrl(finalUrl) == null) return@use null
                if (!response.isSuccessful && response.code != 302 && response.code != 301) return@use null
                val rawLocation = response.header("Location").orEmpty().ifBlank { finalUrl }
                val tag = rawLocation.substringAfter("/releases/tag/", missingDelimiterValue = "")
                    .substringBefore('?')
                    .substringBefore('#')
                    .trim()
                if (tag.isBlank() || tag.equals("latest", ignoreCase = true)) return@use null
                val cleanVer = cleanVersionName(tag)
                val safeTagUrl = validateSafeHttpsUrl("https://github.com/$repoPath/releases/tag/$tag")
                AppVersionManifest(
                    versionCode = 0,
                    versionName = cleanVer,
                    updateUrl = safeTagUrl,
                    apkDownloadUrl = null,
                    apkFileName = null,
                    apkSizeBytes = null,
                    releaseNotes = "New version v$cleanVer is available on GitHub.",
                    mandatory = false,
                    minSupportedVersionCode = 0
                )
            }
        }.getOrNull()
    }

    private fun fetchVersionManifest(url: String): AppVersionManifest {
        val isGitHubApi = isGitHubApiUrl(url)
        val requestBuilder = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "SD-MUSIC-Android/$currentVersionName")
            .get()
        if (isGitHubApi) {
            requestBuilder
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
        } else {
            requestBuilder.header("Accept", "application/json")
        }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (validateSafeHttpsUrl(response.request.url.toString()) == null) {
                throw IllegalStateException("Blocked unsafe redirect during update check.")
            }
            if (response.code == 404) {
                throw HttpNotFoundException("No release found on GitHub yet (HTTP 404).")
            }
            if (response.code == 403 || response.code == 429 || response.code >= 500) {
                throw HttpRateLimitOrServerException("Update check failed (HTTP ${response.code}).")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("Update check failed (HTTP ${response.code}).")
            }
            val body = response.body ?: throw IllegalStateException("Empty version response.")
            val source = body.source()
            if (source.request(MAX_MANIFEST_BYTES + 1L)) {
                throw IllegalStateException("Version response exceeds size limit.")
            }
            val rawJson = source.readUtf8().trim()
            if (rawJson.isEmpty()) {
                throw IllegalStateException("Version response is empty.")
            }
            return parseManifest(rawJson)
        }
    }

    internal fun parseManifest(rawJson: String): AppVersionManifest {
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            var bestStable: AppVersionManifest? = null
            var bestAny: AppVersionManifest? = null
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false)) continue
                val candidate = parseGitHubReleaseObject(obj)
                if (bestAny == null || isNewerVersion(
                        remoteCode = candidate.versionCode,
                        remoteName = candidate.versionName,
                        localCode = bestAny.versionCode,
                        localName = bestAny.versionName
                    )
                ) {
                    bestAny = candidate
                }
                if (!obj.optBoolean("prerelease", false)) {
                    if (bestStable == null || isNewerVersion(
                            remoteCode = candidate.versionCode,
                            remoteName = candidate.versionName,
                            localCode = bestStable.versionCode,
                            localName = bestStable.versionName
                        )
                    ) {
                        bestStable = candidate
                    }
                }
            }
            return bestStable ?: bestAny
                ?: throw IllegalStateException("No published GitHub release available.")
        }

        val json = JSONObject(trimmed)
        if (json.has("tag_name") || json.has("assets")) {
            return parseGitHubReleaseObject(json)
        }

        val versionCode = when {
            json.has("versionCode") -> json.optInt("versionCode", 0)
            json.has("version_code") -> json.optInt("version_code", 0)
            json.has("latestVersionCode") -> json.optInt("latestVersionCode", 0)
            else -> 0
        }.coerceAtLeast(0)

        val rawVersionName = listOf(
            json.optString("versionName", ""),
            json.optString("version_name", ""),
            json.optString("latestVersion", ""),
            json.optString("version", "")
        ).firstOrNull { it.isNotBlank() }?.trim().orEmpty().take(MAX_VERSION_NAME_LEN)

        val rawUpdateUrl = listOf(
            json.optString("updateUrl", ""),
            json.optString("update_url", ""),
            json.optString("downloadUrl", ""),
            json.optString("download_url", ""),
            json.optString("url", "")
        ).firstOrNull { it.isNotBlank() }?.trim()

        val safeUpdateUrl = rawUpdateUrl?.let { validateSafeHttpsUrl(it) }
        val directApk = safeUpdateUrl?.takeIf { it.substringBefore('?').endsWith(".apk", ignoreCase = true) }

        val releaseNotes = listOf(
            json.optString("releaseNotes", ""),
            json.optString("release_notes", ""),
            json.optString("changelog", ""),
            json.optString("notes", "")
        ).firstOrNull { it.isNotBlank() }?.trim().orEmpty().take(MAX_RELEASE_NOTES_LEN)

        val mandatory = json.optBoolean("mandatory", false) ||
            json.optBoolean("forceUpdate", false) ||
            json.optBoolean("force", false)

        val minSupportedCode = when {
            json.has("minSupportedVersionCode") -> json.optInt("minSupportedVersionCode", 0)
            json.has("min_supported_version_code") -> json.optInt("min_supported_version_code", 0)
            else -> 0
        }.coerceAtLeast(0)

        return AppVersionManifest(
            versionCode = versionCode,
            versionName = rawVersionName.ifBlank { if (versionCode > 0) "v$versionCode" else currentVersionName }
                .let(::cleanVersionName),
            updateUrl = safeUpdateUrl,
            apkDownloadUrl = directApk,
            apkFileName = directApk?.substringAfterLast('/')?.substringBefore('?'),
            apkSizeBytes = json.optLong("size", 0L).takeIf { it > 0L },
            releaseNotes = releaseNotes,
            mandatory = mandatory,
            minSupportedVersionCode = minSupportedCode
        )
    }

    private fun parseGitHubReleaseObject(json: JSONObject): AppVersionManifest {
        val rawTag = listOf(
            json.optString("tag_name", ""),
            json.optString("name", "")
        ).firstOrNull { it.isNotBlank() }?.trim().orEmpty().take(MAX_VERSION_NAME_LEN)
        val cleanedVersion = cleanVersionName(rawTag)

        val htmlUrl = json.optString("html_url", "").trim().let { validateSafeHttpsUrl(it) }
        val bodyText = json.optString("body", "").trim()
        val parsedCode = VERSION_CODE_BODY_REGEX.find(bodyText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        val bestApkAsset = selectBestApkAsset(json.optJSONArray("assets"), supportedAbis)
        val safeApkUrl = bestApkAsset?.downloadUrl?.let { validateSafeHttpsUrl(it) }

        val cleanNotes = bodyText
            .lineSequence()
            .filterNot { line ->
                val trimmedLine = line.trim()
                VERSION_CODE_LINE_REGEX.matches(trimmedLine) ||
                    RELEASE_HEADER_LINE_REGEX.matches(trimmedLine)
            }
            .joinToString("\n")
            .replace(Regex("^#+\\s*", RegexOption.MULTILINE), "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
            .take(MAX_RELEASE_NOTES_LEN)

        return AppVersionManifest(
            versionCode = parsedCode,
            versionName = cleanedVersion,
            updateUrl = safeApkUrl ?: htmlUrl,
            apkDownloadUrl = safeApkUrl,
            apkFileName = bestApkAsset?.name,
            apkSizeBytes = bestApkAsset?.sizeBytes?.takeIf { it > 0L },
            releaseNotes = cleanNotes,
            mandatory = false,
            minSupportedVersionCode = 0
        )
    }

    suspend fun fetchRecentReleases(limit: Int = 10, forceRefresh: Boolean = false): List<AppReleaseSummary> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedRecentReleases.isNotEmpty() && (now - cachedRecentReleasesAtMs) < 10L * 60L * 1000L) {
            return cachedRecentReleases.take(limit)
        }
        val safeEndpoint = validateSafeHttpsUrl(currentVersionFileUrl()) ?: return emptyList()
        val listUrl = when {
            safeEndpoint.endsWith("/releases/latest", ignoreCase = true) ->
                safeEndpoint.removeSuffix("/latest") + "?per_page=${limit.coerceIn(1, 20)}"
            safeEndpoint.contains("/releases", ignoreCase = true) -> safeEndpoint
            else -> return emptyList()
        }
        return withContext(Dispatchers.IO) {
            val apiResult = runCatching {
                val request = Request.Builder()
                    .url(listUrl)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "SD-MUSIC-Android/$currentVersionName")
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    if (validateSafeHttpsUrl(response.request.url.toString()) == null) return@use emptyList()
                    val body = response.body ?: return@use emptyList()
                    val source = body.source()
                    if (source.request(MAX_MANIFEST_BYTES + 1L)) return@use emptyList()
                    val rawJson = source.readUtf8().trim()
                    if (rawJson.isEmpty()) return@use emptyList()
                    parseGitHubReleaseSummaries(rawJson)
                }
            }.getOrDefault(emptyList())

            val resolved = if (apiResult.isNotEmpty()) {
                apiResult
            } else {
                fetchRecentReleasesFromAtomFallback(safeEndpoint, limit)
            }
            if (resolved.isNotEmpty()) {
                cachedRecentReleases = resolved
                cachedRecentReleasesAtMs = System.currentTimeMillis()
            }
            resolved
        }
    }

    private fun fetchRecentReleasesFromAtomFallback(apiUrl: String, limit: Int): List<AppReleaseSummary> {
        val repoPath = extractGitHubRepoPath(apiUrl) ?: return emptyList()
        val atomUrl = "https://github.com/$repoPath/releases.atom"
        val request = Request.Builder()
            .url(atomUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("User-Agent", "SD-MUSIC-Android/$currentVersionName")
            .header("Accept", "application/atom+xml, application/xml, text/xml")
            .get()
            .build()
        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val rawXml = response.body?.string()?.takeIf { it.isNotBlank() && it.length <= MAX_MANIFEST_BYTES }
                    ?: return@use emptyList()
                parseGitHubReleasesAtom(rawXml).take(limit)
            }
        }.getOrDefault(emptyList())
    }

    internal fun parseGitHubReleasesAtom(xml: String): List<AppReleaseSummary> {
        val entryRegex = Regex("<entry>(.*?)</entry>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val titleRegex = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val updatedRegex = Regex("<updated>(.*?)</updated>", RegexOption.IGNORE_CASE)
        val linkRegex = Regex("<link[^>]+href=\"([^\"]+)\"[^>]*>", RegexOption.IGNORE_CASE)
        val contentRegex = Regex("<content[^>]*>(.*?)</content>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return entryRegex.findAll(xml).mapNotNull { match ->
            val entry = match.groupValues[1]
            val link = linkRegex.find(entry)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val safeLink = validateSafeHttpsUrl(link)
            val tag = link.substringAfter("/releases/tag/", missingDelimiterValue = "")
                .substringBefore('?')
                .substringBefore('#')
                .trim()
            val rawTitle = titleRegex.find(entry)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val verSource = tag.ifBlank { rawTitle }
            val cleanVer = cleanVersionName(verSource)
            if (cleanVer.isBlank()) return@mapNotNull null
            val updatedRaw = updatedRegex.find(entry)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val publishedMs = parseIsoTimestampMs(updatedRaw) ?: System.currentTimeMillis()
            val rawContent = contentRegex.find(entry)?.groupValues?.getOrNull(1).orEmpty()
                .replace(Regex("<[^>]+>"), " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(MAX_RELEASE_NOTES_LEN)
            AppReleaseSummary(
                versionName = cleanVer,
                title = rawTitle.ifBlank { "New update: SD MUSIC v$cleanVer" },
                releaseNotes = rawContent.ifBlank { "New version v$cleanVer is available." },
                publishedAtMs = publishedMs,
                releaseUrl = safeLink
            )
        }.toList()
    }

    internal fun parseGitHubReleaseSummaries(rawJson: String): List<AppReleaseSummary> {
        val trimmed = rawJson.trim()
        val objects = if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } else {
            listOf(JSONObject(trimmed))
        }
        return objects.mapNotNull { obj ->
            if (obj.optBoolean("draft", false)) return@mapNotNull null
            val manifest = parseGitHubReleaseObject(obj)
            val publishedRaw = obj.optString("published_at", "").ifBlank {
                obj.optString("created_at", "")
            }
            val publishedAtMs = parseIsoTimestampMs(publishedRaw) ?: return@mapNotNull null
            val rawName = obj.optString("name", "").trim()
            val title = if (rawName.isNotBlank()) rawName else "New update: SD MUSIC v${manifest.versionName}"
            AppReleaseSummary(
                versionName = manifest.versionName,
                title = title,
                releaseNotes = manifest.releaseNotes,
                publishedAtMs = publishedAtMs,
                releaseUrl = obj.optString("html_url", "").trim().let { validateSafeHttpsUrl(it) }
                    ?: manifest.updateUrl
            )
        }
    }

    private fun parseIsoTimestampMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.parse(trimmed)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return null
    }

    enum class InstallLaunchOutcome {
        INSTALLER_LAUNCHED,
        NEEDS_INSTALL_PERMISSION,
        APK_MISSING,
        NO_READY_APK,
        FAILED
    }

    private data class GitHubApkAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long
    )

    private class HttpNotFoundException(message: String) : IllegalStateException(message)
    private class HttpRateLimitOrServerException(message: String) : IllegalStateException(message)

    companion object {
        const val GITHUB_LATEST_RELEASE_URL =
            "https://api.github.com/repos/Sudipff/SD-MUSIC/releases/latest"
        const val UPDATE_NOTIFICATION_CHANNEL_ID = "sd_music_app_updates"
        const val UPDATE_NOTIFICATION_ID = 1002
        const val NEW_RELEASE_NOTIFICATION_ID = 1004
        const val EXTRA_OPEN_APP_UPDATE_INSTALL = "com.sdmusic.app.EXTRA_OPEN_APP_UPDATE_INSTALL"
        const val EXTRA_OPEN_APP_UPDATE_PROMPT = "com.sdmusic.app.EXTRA_OPEN_APP_UPDATE_PROMPT"
        const val EXTRA_JUST_UPDATED = "com.sdmusic.app.EXTRA_JUST_UPDATED"

        private const val PREFS_NAME = "sd_music_app_update"
        private const val UPDATES_DIR_NAME = "updates"
        private const val KEY_APK_PATH = "apk_path"
        private const val KEY_VERSION_CODE = "version_code"
        private const val KEY_VERSION_NAME = "version_name"
        private const val KEY_RELEASE_NOTES = "release_notes"
        private const val KEY_UPDATE_URL = "update_url"
        private const val KEY_APK_DOWNLOAD_URL = "apk_download_url"
        private const val KEY_MANDATORY = "mandatory"
        private const val KEY_JUST_UPDATED_VERSION = "just_updated_version"
        private const val KEY_LAST_NOTIFIED_RELEASE_VERSION = "last_notified_release_version"

        private const val MAX_MANIFEST_BYTES = 256L * 1024L
        private const val MAX_VERSION_NAME_LEN = 32
        private const val MAX_RELEASE_NOTES_LEN = 1_200
        private const val MANUAL_CHECK_COOLDOWN_MS = 5_000L
        private const val RATE_LIMIT_BACKOFF_MS = 60_000L
        private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val VERSION_CODE_BODY_REGEX = Regex("(?:versionCode|version_code)\\s*[:=]\\s*(\\d+)", RegexOption.IGNORE_CASE)
        private val VERSION_CODE_LINE_REGEX = Regex("^(?:\\*{1,2})?(?:versionCode|version_code)(?:\\*{1,2})?\\s*[:=]\\s*\\d+(?:\\*{1,2})?$", RegexOption.IGNORE_CASE)
        private val RELEASE_HEADER_LINE_REGEX = Regex("^Release\\s+v?\\d+(?:\\.\\d+)+(?:[-+][A-Za-z0-9._-]+)?$", RegexOption.IGNORE_CASE)

        internal fun isGitHubApiUrl(url: String): Boolean {
            val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
            return host == "api.github.com" || host.endsWith(".github.com")
        }

        private val GITHUB_REPO_PATH_REGEX = Regex("^/repos/([A-Za-z0-9._-]+/[A-Za-z0-9._-]+)(?:/|$)")
        internal fun extractGitHubRepoPath(url: String): String? {
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            val host = uri.host?.lowercase() ?: return null
            if (host != "api.github.com") return null
            return GITHUB_REPO_PATH_REGEX.find(uri.path.orEmpty())?.groupValues?.getOrNull(1)
        }

        internal fun sanitizeApkFileName(rawName: String?, versionName: String): String {
            val safeVer = cleanVersionName(versionName).replace(Regex("[^A-Za-z0-9._-]"), "_")
            val base = rawName?.trim()
                ?.substringAfterLast('/')
                ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
                ?.takeIf { it.endsWith(".apk", ignoreCase = true) && it.length >= 5 }
            return base ?: "SD-MUSIC-v$safeVer.apk"
        }

        private fun selectBestApkAsset(
            assets: JSONArray?,
            supportedAbis: Array<String>
        ): GitHubApkAsset? {
            if (assets == null || assets.length() == 0) return null
            val candidates = mutableListOf<GitHubApkAsset>()
            for (i in 0 until assets.length()) {
                val obj = assets.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                val downloadUrl = obj.optString("browser_download_url", "").trim()
                val size = obj.optLong("size", 0L)
                if (name.endsWith(".apk", ignoreCase = true) && downloadUrl.isNotEmpty()) {
                    candidates += GitHubApkAsset(name = name, downloadUrl = downloadUrl, sizeBytes = size)
                }
            }
            if (candidates.isEmpty()) return null
            if (candidates.size == 1) return candidates.first()

            return candidates.maxByOrNull { asset ->
                val lower = asset.name.lowercase()
                var score = 0
                if (!lower.contains("debug")) score += 50
                if (lower.contains("release")) score += 20
                if (lower.contains("universal")) score += 30
                val abiMatchIdx = supportedAbis.indexOfFirst { abi ->
                    lower.contains(abi.lowercase())
                }
                if (abiMatchIdx >= 0) {
                    score += (100 - abiMatchIdx * 10)
                }
                score
            }
        }

        private fun readEncryptedString(prefs: android.content.SharedPreferences, key: String): String? {
            val raw = prefs.all[key] as? String ?: return null
            return LocalDataCipher.decryptOrLegacyPlaintext(raw)
        }

        private fun readEncryptedInt(prefs: android.content.SharedPreferences, key: String, default: Int): Int {
            return when (val raw = prefs.all[key]) {
                is Int -> raw
                is Long -> raw.toInt()
                is String -> LocalDataCipher.decryptOrLegacyPlaintext(raw)?.toIntOrNull() ?: default
                else -> default
            }
        }

        private fun readEncryptedBoolean(
            prefs: android.content.SharedPreferences,
            key: String,
            default: Boolean
        ): Boolean {
            return when (val raw = prefs.all[key]) {
                is Boolean -> raw
                is String -> LocalDataCipher.decryptOrLegacyPlaintext(raw)?.toBooleanStrictOrNull() ?: default
                else -> default
            }
        }

        private fun saveDownloadedMetadata(
            context: Context,
            manifest: AppVersionManifest,
            apkFile: File
        ) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_APK_PATH, LocalDataCipher.encrypt(apkFile.absolutePath))
                .putString(KEY_VERSION_CODE, LocalDataCipher.encrypt(manifest.versionCode.toString()))
                .putString(KEY_VERSION_NAME, LocalDataCipher.encrypt(manifest.versionName))
                .putString(KEY_RELEASE_NOTES, LocalDataCipher.encrypt(manifest.releaseNotes))
                .apply {
                    val u = manifest.updateUrl
                    if (u != null) putString(KEY_UPDATE_URL, LocalDataCipher.encrypt(u)) else remove(KEY_UPDATE_URL)
                    val d = manifest.apkDownloadUrl
                    if (d != null) putString(KEY_APK_DOWNLOAD_URL, LocalDataCipher.encrypt(d)) else remove(KEY_APK_DOWNLOAD_URL)
                }
                .putString(KEY_MANDATORY, LocalDataCipher.encrypt(manifest.mandatory.toString()))
                .apply()
        }

        private fun clearSavedDownloadPrefs(context: Context) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_APK_PATH)
                .remove(KEY_VERSION_CODE)
                .remove(KEY_VERSION_NAME)
                .remove(KEY_RELEASE_NOTES)
                .remove(KEY_UPDATE_URL)
                .remove(KEY_APK_DOWNLOAD_URL)
                .remove(KEY_MANDATORY)
                .apply()
        }

        private fun resolveConfinedApkFile(context: Context, rawPath: String): File? {
            if (rawPath.isBlank()) return null
            val updatesDir = File(context.applicationContext.filesDir, UPDATES_DIR_NAME)
            val baseCanonical = runCatching { updatesDir.canonicalPath }.getOrNull() ?: return null
            val candidate = File(rawPath)
            val fileCanonical = runCatching { candidate.canonicalPath }.getOrNull() ?: return null
            if (!fileCanonical.startsWith(baseCanonical + File.separator)) return null
            if (!fileCanonical.endsWith(".apk", ignoreCase = true)) return null
            return candidate
        }

        private fun cleanupUpdateDirectory(context: Context) {
            val dir = File(context.filesDir, UPDATES_DIR_NAME)
            if (dir.exists()) {
                dir.listFiles()?.forEach { runCatching { it.delete() } }
            }
        }

        fun onPackageReplaced(context: Context) {
            val appCtx = context.applicationContext
            cleanupUpdateDirectory(appCtx)
            clearSavedDownloadPrefs(appCtx)
            val pkgVersion = runCatching {
                val pInfo = appCtx.packageManager.getPackageInfo(appCtx.packageName, 0)
                cleanVersionName(pInfo.versionName ?: BuildConfig.VERSION_NAME)
            }.getOrDefault(cleanVersionName(BuildConfig.VERSION_NAME))
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_JUST_UPDATED_VERSION, LocalDataCipher.encrypt(pkgVersion))
                .apply()
        }

        fun consumeJustUpdatedVersion(context: Context): String? {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val v = readEncryptedString(prefs, KEY_JUST_UPDATED_VERSION)
            if (prefs.contains(KEY_JUST_UPDATED_VERSION)) {
                prefs.edit().remove(KEY_JUST_UPDATED_VERSION).apply()
            }
            return v
        }

        fun validateSafeHttpsUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > 2048) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (!uri.userInfo.isNullOrEmpty()) return null
            val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
            if (host.isEmpty() || !host.contains('.')) return null
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return null
            if (host.contains(':') || IPV4_REGEX.matches(host)) return null
            return uri.toASCIIString()
        }

        internal fun isNewerVersion(
            remoteCode: Int,
            remoteName: String,
            localCode: Int,
            localName: String
        ): Boolean {
            if (remoteCode > 0 && remoteCode != localCode) {
                return remoteCode > localCode
            }
            return compareSemVer(remoteName, localName) > 0
        }

        internal fun compareSemVer(remote: String, local: String): Int {
            val remoteParts = parseSemVerParts(remote)
            val localParts = parseSemVerParts(local)
            val maxLen = maxOf(remoteParts.size, localParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val l = localParts.getOrElse(i) { 0 }
                if (r != l) return r.compareTo(l)
            }
            return 0
        }

        private fun parseSemVerParts(version: String): List<Int> {
            val cleaned = version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            if (cleaned.isBlank()) return emptyList()
            return cleaned.split('.').map { token ->
                token.takeWhile(Char::isDigit).toIntOrNull() ?: 0
            }
        }

        fun restartApp(activity: Activity) {
            val launchIntent = activity.packageManager.getLaunchIntentForPackage(activity.packageName)
            if (launchIntent?.component != null) {
                val restartIntent = Intent.makeRestartActivityTask(launchIntent.component).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                runCatching { activity.startActivity(restartIntent) }
            }
            activity.finishAffinity()
        }
    }
}
