package com.sdmusic.app.core.config

import android.content.Context
import android.content.SharedPreferences
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.core.security.LocalDataCipher
import com.sdmusic.app.data.network.MusicApiClient
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class RuntimeConfig(
    val minSupportedVersionCode: Int = 1,
    val latestVersionCode: Int = 0,
    val latestVersionName: String = "",
    val updateUrl: String = BuildConfig.UPDATE_VERSION_URL,
    val gaanaApiBaseUrl: String = MusicApiClient.GAANA_API_BASE_URL,
    val mandatoryUpdate: Boolean = false,
    val enforceSecurityGate: Boolean = true,
    val lastFmConfigured: Boolean = false,
    val fetchedAtMs: Long = 0L
)

/**
 * Fetches validated runtime configuration from the backend `/api/config` endpoint and caches
 * it locally encrypted via [LocalDataCipher] (Android Keystore AES-256-GCM).
 */
class RuntimeConfigManager(
    context: Context,
    private val httpClient: OkHttpClient,
    private val configEndpointUrl: String = "${BuildConfig.MUSIC_API_BASE_URL.trimEnd('/')}/api/config"
) {
    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ ->
            // Non-fatal: keep cached/default runtime config if background refresh fails.
        }
    )

    private val _config = MutableStateFlow(loadCachedOrDefault())
    val config: StateFlow<RuntimeConfig> = _config.asStateFlow()

    fun current(): RuntimeConfig = _config.value

    fun refreshAsync() {
        scope.launch {
            refresh()
        }
    }

    suspend fun refresh(): RuntimeConfig = withContext(Dispatchers.IO) {
        val safeUrl = sanitizeHttpsUrl(configEndpointUrl) ?: return@withContext _config.value
        val req = Request.Builder()
            .url(safeUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .get()
            .build()

        val fetched = runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                if (sanitizeHttpsUrl(resp.request.url.toString()) == null) return@use null
                val raw = resp.body?.string()?.takeIf { it.isNotBlank() && it.length <= MAX_CONFIG_BYTES }
                    ?: return@use null
                parseConfigJson(raw)
            }
        }.getOrNull() ?: return@withContext _config.value

        persistConfig(fetched)
        _config.value = fetched
        fetched
    }

    private fun parseConfigJson(rawJson: String): RuntimeConfig? {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val fallbackUpdate = sanitizeHttpsUrl(BuildConfig.UPDATE_VERSION_URL)
            ?: DEFAULT_UPDATE_URL
        val fallbackGaana = sanitizeHttpsUrl(MusicApiClient.GAANA_API_BASE_URL)
            ?: MusicApiClient.GAANA_API_BASE_URL

        return RuntimeConfig(
            minSupportedVersionCode = obj.optInt("minSupportedVersionCode", 1).coerceAtLeast(1),
            latestVersionCode = obj.optInt("latestVersionCode", 0).coerceAtLeast(0),
            latestVersionName = obj.optString("latestVersionName", "").trim().take(32),
            updateUrl = sanitizeHttpsUrl(obj.optString("updateUrl", "")) ?: fallbackUpdate,
            gaanaApiBaseUrl = sanitizeHttpsUrl(obj.optString("gaanaApiBaseUrl", "")) ?: fallbackGaana,
            mandatoryUpdate = obj.optBoolean("mandatoryUpdate", false),
            enforceSecurityGate = obj.optBoolean("enforceSecurityGate", true),
            lastFmConfigured = obj.optBoolean("lastFmConfigured", false),
            fetchedAtMs = System.currentTimeMillis()
        )
    }

    private fun persistConfig(cfg: RuntimeConfig) {
        runCatching {
            val payload = JSONObject().apply {
                put("minSupportedVersionCode", cfg.minSupportedVersionCode)
                put("latestVersionCode", cfg.latestVersionCode)
                put("latestVersionName", cfg.latestVersionName)
                put("updateUrl", cfg.updateUrl)
                put("gaanaApiBaseUrl", cfg.gaanaApiBaseUrl)
                put("mandatoryUpdate", cfg.mandatoryUpdate)
                put("enforceSecurityGate", cfg.enforceSecurityGate)
                put("lastFmConfigured", cfg.lastFmConfigured)
                put("fetchedAtMs", cfg.fetchedAtMs)
            }
            prefs.edit()
                .putString(KEY_CONFIG_JSON, LocalDataCipher.encrypt(payload.toString()))
                .apply()
        }
    }

    private fun loadCachedOrDefault(): RuntimeConfig {
        return runCatching {
            val stored = prefs.getString(KEY_CONFIG_JSON, null) ?: return@runCatching RuntimeConfig()
            val decrypted = LocalDataCipher.decryptOrLegacyPlaintext(stored) ?: return@runCatching RuntimeConfig()
            parseConfigJson(decrypted)?.copy(
                fetchedAtMs = runCatching { JSONObject(decrypted).optLong("fetchedAtMs", 0L) }.getOrDefault(0L)
            ) ?: RuntimeConfig()
        }.getOrDefault(RuntimeConfig())
    }

    companion object {
        const val PREFS_NAME = "sd_music_runtime_config"
        private const val KEY_CONFIG_JSON = "runtime_config_v1"
        private const val MAX_CONFIG_BYTES = 16 * 1024
        private const val DEFAULT_UPDATE_URL = "https://api.github.com/repos/Sudipff/SD-MUSIC/releases/latest"

        internal fun sanitizeHttpsUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > 2048) return null
            val parsed = trimmed.toHttpUrlOrNull() ?: return null
            if (!parsed.isHttps) return null
            if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
            val host = parsed.host.lowercase()
            if (host.isEmpty() || host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
                return null
            }
            if (host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) return null
            return parsed.toString().trimEnd('/')
        }
    }
}
