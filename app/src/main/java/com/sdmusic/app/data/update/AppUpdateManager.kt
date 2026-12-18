package com.sdmusic.app.data.update

import android.app.Activity
import android.content.Intent
import androidx.compose.runtime.Immutable
import com.sdmusic.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

@Immutable
data class AppVersionManifest(
    val versionCode: Int,
    val versionName: String,
    val updateUrl: String?,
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
    data class ReadyToRestart(val manifest: AppVersionManifest) : AppUpdateStatus
    data class Error(val message: String) : AppUpdateStatus
}

@Immutable
data class AppUpdateUiState(
    val status: AppUpdateStatus = AppUpdateStatus.Idle,
    val currentVersionName: String = cleanVersionName(BuildConfig.VERSION_NAME),
    val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    val showUpdateDialog: Boolean = false,
    val showRestartDialog: Boolean = false,
    val lastCheckedAtMs: Long? = null
)

private fun cleanVersionName(raw: String): String {
    return raw.trim().substringBefore('-').ifBlank { "1.0.0" }
}

/**
 * Checks a Cloudflare-hosted version manifest (version.json) over HTTPS,
 * validates remote metadata safely, and manages the in-app update & restart prompt lifecycle.
 */
class AppUpdateManager(
    baseHttpClient: OkHttpClient,
    private val versionFileUrl: String = BuildConfig.UPDATE_VERSION_URL,
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val currentVersionName: String = cleanVersionName(BuildConfig.VERSION_NAME)
) {
    private val httpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false)
        .build()

    private val _uiState = MutableStateFlow(
        AppUpdateUiState(
            currentVersionName = currentVersionName,
            currentVersionCode = currentVersionCode
        )
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    suspend fun checkForUpdate(isManual: Boolean = false): AppUpdateStatus {
        val currentStatus = _uiState.value.status
        if (currentStatus is AppUpdateStatus.Checking) return currentStatus
        if (!isManual && currentStatus is AppUpdateStatus.ReadyToRestart) {
            _uiState.update { it.copy(showRestartDialog = true) }
            return currentStatus
        }

        val safeEndpoint = validateSafeHttpsUrl(versionFileUrl)
        if (safeEndpoint == null) {
            val err = AppUpdateStatus.Error("Invalid update endpoint configuration.")
            if (isManual) {
                _uiState.update { it.copy(status = err, lastCheckedAtMs = System.currentTimeMillis()) }
            }
            return err
        }

        _uiState.update { it.copy(status = AppUpdateStatus.Checking) }

        return try {
            val manifest = withContext(Dispatchers.IO) {
                fetchVersionManifest(safeEndpoint)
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
                val status = AppUpdateStatus.Available(resolvedManifest)
                _uiState.update {
                    it.copy(
                        status = status,
                        showUpdateDialog = true,
                        showRestartDialog = false,
                        lastCheckedAtMs = now
                    )
                }
                status
            } else {
                val status = AppUpdateStatus.UpToDate(currentVersionName)
                _uiState.update {
                    it.copy(
                        status = status,
                        showUpdateDialog = false,
                        lastCheckedAtMs = now
                    )
                }
                status
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message?.takeIf { it.isNotBlank() } ?: "Unable to check for updates right now."
            val status = AppUpdateStatus.Error(message)
            _uiState.update {
                it.copy(
                    status = if (isManual) status else it.status.takeUnless { s -> s is AppUpdateStatus.Checking } ?: AppUpdateStatus.Idle,
                    lastCheckedAtMs = System.currentTimeMillis()
                )
            }
            status
        }
    }

    fun markUpdateApplied(manifest: AppVersionManifest) {
        _uiState.update {
            it.copy(
                status = AppUpdateStatus.ReadyToRestart(manifest),
                showUpdateDialog = false,
                showRestartDialog = true
            )
        }
    }

    fun showPendingPromptIfAny() {
        val current = _uiState.value
        when (current.status) {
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
        if (current is AppUpdateStatus.Available && current.manifest.mandatory) return
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun dismissRestartDialog() {
        val current = _uiState.value.status
        if (current is AppUpdateStatus.ReadyToRestart && current.manifest.mandatory) return
        _uiState.update { it.copy(showRestartDialog = false) }
    }

    private fun fetchVersionManifest(url: String): AppVersionManifest {
        val request = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (validateSafeHttpsUrl(response.request.url.toString()) == null) {
                throw IllegalStateException("Blocked unsafe redirect during update check.")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("Update check failed (HTTP ${response.code}).")
            }
            val body = response.body ?: throw IllegalStateException("Empty version response.")
            val source = body.source()
            if (source.request(MAX_MANIFEST_BYTES + 1L)) {
                throw IllegalStateException("Version file exceeds size limit.")
            }
            val rawJson = source.readUtf8().trim()
            if (rawJson.isEmpty()) {
                throw IllegalStateException("Version file is empty.")
            }
            return parseManifest(rawJson)
        }
    }

    private fun parseManifest(rawJson: String): AppVersionManifest {
        val json = JSONObject(rawJson)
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
            versionName = rawVersionName.ifBlank { if (versionCode > 0) "v$versionCode" else currentVersionName },
            updateUrl = safeUpdateUrl,
            releaseNotes = releaseNotes,
            mandatory = mandatory,
            minSupportedVersionCode = minSupportedCode
        )
    }

    companion object {
        private const val MAX_MANIFEST_BYTES = 64L * 1024L
        private const val MAX_VERSION_NAME_LEN = 32
        private const val MAX_RELEASE_NOTES_LEN = 600
        private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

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
                activity.startActivity(restartIntent)
            }
            activity.finishAffinity()
        }
    }
}
